package com.example.stunlite;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static com.example.stunlite.StunSwapBackTiming.Boundary.FINISH;
import static com.example.stunlite.StunSwapBackTiming.Boundary.INTERRUPTED;
import static com.example.stunlite.StunSwapBackTiming.Boundary.WAIT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A deterministic model of the relevant ordinary 26.1 packet-order rules, not a
 * running Grim server or proof that every server will accept an action. Sources:
 * https://github.com/GrimAnticheat/Grim/blob/2.0/common/src/main/java/ac/grim/grimac/checks/impl/misc/Post.java
 * https://github.com/GrimAnticheat/Grim/blob/2.0/common/src/main/java/ac/grim/grimac/checks/GrimProcessor.java
 *
 * Only normal movement, CLIENT_TICK_END, held-item changes, attacks, PONG, and
 * reliable prediction are modeled. Teleport/duplicate movement, other actions,
 * protocol translation, and transaction scheduling are deliberately out of scope.
 * Controller bytecode tests separately tie the production dispatch to inputs.
 */
class StunPostWindowRegressionTest {
    @Test
    void oldAfterTickEndRestoreQueuesHeldItemChangeForMovingAndStationaryTicks() {
        for (boolean moving : List.of(false, true)) {
            PostWindow window = new PostWindow();
            window.action(Action.HELD_ITEM_CHANGE);
            window.action(Action.ATTACK);
            endClientTick(window, moving);

            // The removed zero-delay/late-cancellation path emitted here.
            window.action(Action.HELD_ITEM_CHANGE);
            window.pong(true);
            assertEquals(List.of(Action.HELD_ITEM_CHANGE), window.queuedFlags,
                    "CLIENT_TICK_END must not be modeled as closing Post's window; moving=" + moving);
            window.prediction(true);
            assertEquals(List.of(Action.HELD_ITEM_CHANGE), window.reportedFlags);
        }
    }

    @Test
    void movingTickEndDoesNotEraseAnActionAlreadySentAfterMovement() {
        PostWindow window = new PostWindow();
        window.movement();
        window.action(Action.HELD_ITEM_CHANGE);
        window.tickEnd(true);
        window.pong(true);
        assertEquals(List.of(Action.HELD_ITEM_CHANGE), window.queuedFlags);
    }

    @Test
    void stationaryTickEndStartsTheSamePostWindowAsMovement() {
        PostWindow window = new PostWindow();
        window.tickEnd(false);
        window.action(Action.HELD_ITEM_CHANGE);
        window.pong(true);
        assertEquals(List.of(Action.HELD_ITEM_CHANGE), window.queuedFlags);
    }

    @Test
    void onlyValidPongQueuesAndOnlyReliablePredictionReportsTheModeledFlag() {
        PostWindow window = new PostWindow();
        window.movement();
        window.action(Action.HELD_ITEM_CHANGE);
        window.pong(false);
        assertTrue(window.queuedFlags.isEmpty());
        window.pong(true);
        assertEquals(List.of(Action.HELD_ITEM_CHANGE), window.queuedFlags);
        window.prediction(false);
        assertTrue(window.reportedFlags.isEmpty());
        assertTrue(window.queuedFlags.isEmpty());
    }

    @Test
    void everyDelayRestoresBeforeTheFollowingTickMarkerNotAfterTheObservedEnd() {
        for (int delay = 0; delay <= 4; delay++) {
            for (boolean moving : List.of(false, true)) {
                for (boolean pongBetweenTicks : List.of(false, true)) {
                    PostWindow window = new PostWindow();
                    StunSwapBackTiming timing = new StunSwapBackTiming(delay);
                    window.action(Action.HELD_ITEM_CHANGE);
                    window.action(Action.ATTACK);
                    endClientTick(window, moving);
                    assertEquals(WAIT, timing.onTickEnd());

                    for (int tick = 1; tick <= Math.max(1, delay); tick++) {
                        if (pongBetweenTicks) {
                            window.pong(true);
                        }
                        var boundary = timing.onTickStart();
                        if (tick < Math.max(1, delay)) {
                            assertEquals(WAIT, boundary);
                        } else {
                            assertEquals(FINISH, boundary);
                            assertTrue(timing.isDueAfterInputs());
                            // Normal queued inputs have now completed; physics has not.
                            window.action(Action.HELD_ITEM_CHANGE);
                            // Including an optional permitted hit makes this ordering
                            // test stricter; production still checks the follow-up deadline.
                            window.action(Action.ATTACK);
                        }
                        endClientTick(window, moving);
                        if (boundary != FINISH) {
                            assertEquals(WAIT, timing.onTickEnd());
                        }
                    }

                    window.pong(true);
                    window.prediction(true);
                    assertTrue(window.reportedFlags.isEmpty(),
                            "delay=" + delay + ", moving=" + moving + ", between-tick PONG=" + pongBetweenTicks);
                }
            }
        }
    }

    @Test
    void missingDueInputsDefersRestoreOnlyUntilTheNextPrePhysicsBoundary() {
        for (int delay = 0; delay <= 4; delay++) {
            for (boolean moving : List.of(false, true)) {
                PostWindow window = new PostWindow();
                StunSwapBackTiming timing = new StunSwapBackTiming(delay);
                window.action(Action.HELD_ITEM_CHANGE);
                window.action(Action.ATTACK);
                endClientTick(window, moving);
                assertEquals(WAIT, timing.onTickEnd());
                for (int tick = 1; tick < Math.max(1, delay); tick++) {
                    assertEquals(WAIT, timing.onTickStart());
                    endClientTick(window, moving);
                    assertEquals(WAIT, timing.onTickEnd());
                }

                assertEquals(FINISH, timing.onTickStart());
                // A screen or overlay prevented handleKeybinds from running.
                endClientTick(window, moving);
                assertEquals(INTERRUPTED, timing.onTickEnd());
                window.pong(true);
                assertTrue(window.queuedFlags.isEmpty(), "No restore may be emitted by END cleanup.");

                assertEquals(INTERRUPTED, timing.onTickStart());
                window.action(Action.HELD_ITEM_CHANGE); // Restore-only at tick HEAD.
                endClientTick(window, moving);
                window.pong(true);
                window.prediction(true);
                assertTrue(window.reportedFlags.isEmpty());
            }
        }
    }

    private static void endClientTick(PostWindow window, boolean moving) {
        if (moving) {
            window.movement();
        }
        window.tickEnd(moving);
    }

    private enum Action {
        HELD_ITEM_CHANGE, ATTACK
    }

    private static final class PostWindow {
        private boolean afterTickMarker;
        private final List<Action> actionsAfterMarker = new ArrayList<>();
        private final List<Action> queuedFlags = new ArrayList<>();
        private final List<Action> reportedFlags = new ArrayList<>();

        void movement() {
            actionsAfterMarker.clear();
            afterTickMarker = true;
        }

        void tickEnd(boolean movementSentBeforeEnd) {
            if (!movementSentBeforeEnd) {
                movement();
            }
        }

        void action(Action action) {
            if (afterTickMarker) {
                actionsAfterMarker.add(action);
            }
        }

        void pong(boolean valid) {
            if (!valid) {
                return;
            }
            if (afterTickMarker && !actionsAfterMarker.isEmpty()) {
                queuedFlags.add(actionsAfterMarker.getFirst());
            }
            actionsAfterMarker.clear();
            afterTickMarker = false;
        }

        void prediction(boolean tickingReliably) {
            if (tickingReliably) {
                reportedFlags.addAll(queuedFlags);
            }
            queuedFlags.clear();
        }
    }
}
