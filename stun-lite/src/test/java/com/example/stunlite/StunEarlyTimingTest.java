package com.example.stunlite;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic hook-order model using the production countdown and deadline decisions.
 * This is not a Minecraft/controller execution or server-acceptance test; bytecode tests
 * separately verify the actual controller wiring. Early target readiness is an explicit input;
 * the model does not raycast or prove Minecraft eligibility or server damage.
 */
class StunEarlyTimingTest {
    @Test
    void nextTickAt55MillisecondsCompletesOneFollowUpWithTheDefaultTarget() {
        HookModel model = new HookModel(true, true, 0, 4);
        model.tickEnd();

        model.tickHead(55_000_000, true);
        assertEquals(1, model.headAttacks);
        assertFalse(model.pending);
        model.afterInputs(56_000_000);
        model.tickEnd();
        model.tickHead(105_000_000, true);
        model.afterInputs(106_000_000);

        assertEquals(1, model.attacks);
        assertEquals(1, model.restores);
        assertEquals(0, model.inputReturnAttacks);
    }

    @Test
    void headBeforeTargetLeavesTheSameDueInputPhaseAvailable() {
        HookModel model = new HookModel(true, true, 25, 4);
        model.tickEnd();

        model.tickHead(24_000_000, true);
        assertTrue(model.pending);
        assertTrue(model.countdown.isDueAfterInputs(),
                "Declining early completion must not push the due input phase into another tick.");
        assertEquals(0, model.attacks);
        model.afterInputs(26_000_000);

        assertEquals(1, model.attacks);
        assertEquals(0, model.headAttacks);
        assertEquals(1, model.inputReturnAttacks);
        assertEquals(1, model.restores);
    }

    @Test
    void maximumTargetCanDeferToAnotherTickAndStillDispatchOnlyOnce() {
        HookModel model = new HookModel(true, true, 50, 0);
        model.tickEnd();
        model.tickHead(46_000_000, true);
        model.afterInputs(48_000_000);
        assertTrue(model.pending);
        assertEquals(0, model.restores);

        model.tickEnd();
        model.tickHead(96_000_000, true);
        model.afterInputs(99_000_000);
        assertFalse(model.pending);
        assertEquals(1, model.headAttacks);
        assertEquals(0, model.inputReturnAttacks);
        assertEquals(1, model.attacks);
        assertEquals(1, model.restores);
    }

    @Test
    void queuedManualIntentDeclinesEarlyAndThePhysicalInputWins() {
        HookModel model = new HookModel(true, true, 0, 0);
        model.tickEnd();

        model.tickHead(55_000_000, false);
        assertTrue(model.pending);
        assertEquals(0, model.attacks);
        model.manualInput();
        model.afterInputs(57_000_000);

        assertEquals(1, model.manualInputs);
        assertEquals(1, model.cancellations);
        assertEquals(0, model.attacks);
        assertEquals(1, model.restores);
    }

    @Test
    void uncertainEarlyInputStateCanFallBackWithoutInventingAnExtraTick() {
        HookModel model = new HookModel(true, true, 0, 0);
        model.tickEnd();

        model.tickHead(40_000_000, false);
        assertTrue(model.countdown.isDueAfterInputs());
        model.afterInputs(49_000_000);

        assertEquals(0, model.headAttacks);
        assertEquals(1, model.inputReturnAttacks);
        assertEquals(1, model.attacks);
    }

    @Test
    void unavailableEarlyTargetLeavesTheSameTickInputFallbackBeforeTheDeadline() {
        HookModel model = new HookModel(true, true, 0, 0);
        model.tickEnd();

        model.tickHead(40_000_000, true, false);
        assertTrue(model.pending);
        assertTrue(model.countdown.isDueAfterInputs());
        assertEquals(0, model.restores,
                "A speculative HEAD probe must not swap back or consume the pending action.");
        assertEquals(0, model.attacks);
        model.afterInputs(49_000_000);

        assertFalse(model.pending);
        assertEquals(0, model.headAttacks);
        assertEquals(1, model.inputReturnAttacks);
        assertEquals(1, model.attacks);
        assertEquals(1, model.restores);
    }

    @Test
    void rejectedEarlyReadinessNeverRescuesAnAlreadyLateFallback() {
        HookModel model = new HookModel(true, true, 0, 0);
        model.tickEnd();

        model.tickHead(99_000_000, true, false);
        assertTrue(model.pending);
        assertEquals(0, model.restores);
        model.afterInputs(100_000_001);

        assertFalse(model.pending);
        assertEquals(0, model.attacks);
        assertEquals(1, model.restores);
    }

    @Test
    void manualInputStillCancelsAfterEarlyTargetReadinessDeclines() {
        HookModel model = new HookModel(true, true, 0, 0);
        model.tickEnd();

        model.tickHead(40_000_000, true, false);
        assertTrue(model.pending);
        model.manualInput();
        model.afterInputs(49_000_000);

        assertEquals(1, model.manualInputs);
        assertEquals(1, model.cancellations);
        assertEquals(1, model.restores);
        assertEquals(0, model.attacks);
        assertFalse(model.pending);
    }

    @Test
    void readyEarlyTargetConsumesOnlyOneDispatchAcrossBothHooks() {
        HookModel model = new HookModel(true, true, 0, 0);
        model.tickEnd();

        model.tickHead(40_000_000, true, true);
        assertFalse(model.pending);
        model.afterInputs(49_000_000);

        assertEquals(1, model.headAttacks);
        assertEquals(0, model.inputReturnAttacks);
        assertEquals(1, model.attacks);
        assertEquals(1, model.restores);
    }

    @Test
    void crossingTheDeadlineCannotProduceAnEarlyOrFallbackAttack() {
        HookModel model = new HookModel(true, true, 0, 0);
        model.tickEnd();

        model.tickHead(100_000_001, true);
        assertEquals(0, model.attacks);
        model.afterInputs(101_000_000);
        model.tickEnd();
        model.tickHead(151_000_000, true);
        model.afterInputs(152_000_000);

        assertEquals(0, model.attacks);
        assertFalse(model.pending);
        assertEquals(1, model.restores);
    }

    @Test
    void fixedDeadlineIncludesExactlyOneHundredMilliseconds() {
        HookModel onTime = new HookModel(true, true, 50, 0);
        onTime.tickEnd();
        onTime.tickHead(100_000_000, true);
        assertEquals(1, onTime.headAttacks);

        HookModel late = new HookModel(true, true, 50, 0);
        late.tickEnd();
        late.tickHead(100_000_001, true);
        late.afterInputs(100_000_002);
        assertEquals(0, late.attacks);
    }

    @Test
    void missingPriorTickEndPreventsEarlyAndFallbackCompletion() {
        HookModel model = new HookModel(true, true, 0, 0);

        model.tickHead(20_000_000, true);
        model.afterInputs(21_000_000);

        assertEquals(0, model.attacks);
        assertEquals(1, model.interruptions);
        assertFalse(model.pending);
        assertFalse(model.countdown.hasTickEnded());
    }

    @Test
    void interruptedDueInputPhaseCannotReplayAsAnEarlyAttack() {
        HookModel model = new HookModel(true, true, 25, 0);
        model.tickEnd();
        model.tickHead(24_000_000, true);
        assertTrue(model.countdown.isDueAfterInputs());

        // The due input RETURN never ran. A second HEAD must not adopt that stale work.
        model.tickHead(26_000_000, true);
        model.afterInputs(27_000_000);

        assertEquals(0, model.attacks);
        assertEquals(1, model.interruptions);
        assertFalse(model.pending);
    }

    @Test
    void capturedDoubleClickOffPreservesTheConfiguredAxeHoldDespiteLaterEnable() {
        HookModel model = new HookModel(false, true, 0, 3);
        for (int tick = 1; tick < 3; tick++) {
            model.tickEnd();
            model.tickHead(tick * 10_000_000L, true);
            model.afterInputs(tick * 10_000_000L + 1);
            assertTrue(model.pending, "The original swap-back-only hold must remain in force.");
            assertEquals(0, model.restores);
        }
        model.tickEnd();
        model.tickHead(30_000_000, true);
        assertTrue(model.pending, "Swap-back-only mode must not finish through the early attack branch.");
        model.afterInputs(31_000_000);

        assertEquals(0, model.attacks);
        assertEquals(1, model.restores);
        assertFalse(model.pending);
    }

    @Test
    void currentDoubleClickOffPreventsEarlyAttackAndUsesNormalRestore() {
        HookModel model = new HookModel(true, false, 0, 4);
        model.tickEnd();

        model.tickHead(40_000_000, true);
        assertTrue(model.pending);
        assertEquals(0, model.restores);
        model.afterInputs(41_000_000);

        assertEquals(0, model.attacks);
        assertEquals(1, model.restores);
        assertFalse(model.pending);
    }

    @Test
    void maximumTargetCanBeReachedAtTheAfterInputFallback() {
        HookModel model = new HookModel(true, true, 50, 0);
        model.tickEnd();

        model.tickHead(49_000_000, true);
        assertTrue(model.pending);
        model.afterInputs(50_000_001);

        assertEquals(1, model.inputReturnAttacks);
        assertEquals(1, model.restores);
        assertFalse(model.pending);
    }

    private static final class HookModel {
        private static final long FIRST_HIT_NANOS = 1_000_000_000L;
        final StunSwapBackTiming countdown;
        final boolean capturedDoubleClick;
        final boolean currentDoubleClick;
        final int targetMillis;
        boolean pending = true;
        int attacks;
        int headAttacks;
        int inputReturnAttacks;
        int restores;
        int manualInputs;
        int cancellations;
        int interruptions;

        HookModel(boolean capturedDoubleClick, boolean currentDoubleClick, int targetMillis, int holdTicks) {
            this.capturedDoubleClick = capturedDoubleClick;
            this.currentDoubleClick = currentDoubleClick;
            this.targetMillis = targetMillis;
            countdown = new StunSwapBackTiming(capturedDoubleClick ? 0 : holdTicks);
        }

        void tickEnd() {
            if (pending) {
                countdown.onTickEnd();
            }
        }

        void tickHead(long elapsedNanos, boolean quietManualInput) {
            tickHead(elapsedNanos, quietManualInput, true);
        }

        void tickHead(long elapsedNanos, boolean quietManualInput, boolean earlyTargetReady) {
            if (!pending) {
                return;
            }
            StunSwapBackTiming.Boundary boundary = countdown.onTickStart();
            if (boundary == StunSwapBackTiming.Boundary.INTERRUPTED) {
                interruptions++;
                restoreOnly();
                return;
            }
            if (boundary == StunSwapBackTiming.Boundary.FINISH
                    && capturedDoubleClick && currentDoubleClick && quietManualInput
                    && StunTiming.canFollowUp(countdown.hasTickEnded(), true,
                    FIRST_HIT_NANOS, FIRST_HIT_NANOS + elapsedNanos, targetMillis)
                    && earlyTargetReady) {
                dispatch(true);
            }
        }

        void manualInput() {
            manualInputs++;
            if (pending) {
                cancellations++;
                restoreOnly();
            }
        }

        void afterInputs(long elapsedNanos) {
            if (!pending || !countdown.isDueAfterInputs()) {
                return;
            }
            if (capturedDoubleClick && currentDoubleClick) {
                StunTiming.Decision decision = StunTiming.decide(true, FIRST_HIT_NANOS,
                        FIRST_HIT_NANOS + elapsedNanos, targetMillis);
                if (decision == StunTiming.Decision.WAIT) {
                    assertTrue(countdown.deferUntilNextInputPhase());
                    return;
                }
                if (decision == StunTiming.Decision.READY) {
                    dispatch(false);
                    return;
                }
            }
            restoreOnly();
        }

        private void dispatch(boolean atHead) {
            pending = false;
            restores++;
            attacks++;
            if (atHead) {
                headAttacks++;
            } else {
                inputReturnAttacks++;
            }
        }

        private void restoreOnly() {
            pending = false;
            restores++;
        }
    }
}
