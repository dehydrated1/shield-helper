package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class InteractionDeadlineTest {
    private static final EnumSet<ShieldSequenceController.State> EXPIRING_STATES = EnumSet.of(
            ShieldSequenceController.State.WAITING_FOR_ATTACK_INPUT,
            ShieldSequenceController.State.WAITING_FOR_WEB_INPUT,
            ShieldSequenceController.State.WAITING_FOR_POST_WEB_BLOCK_INPUT,
            ShieldSequenceController.State.WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT,
            ShieldSequenceController.State.WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT,
            ShieldSequenceController.State.WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT
    );

    @Test
    void pendingInteractionsRemainLiveBeforeTheirDeadline() {
        for (ShieldSequenceController.State state : EXPIRING_STATES) {
            assertFalse(InteractionDeadline.expired(state, 99L, 100L), state.name());
        }
    }

    @Test
    void pendingInteractionsExpireAtTheExactDeadline() {
        for (ShieldSequenceController.State state : EXPIRING_STATES) {
            assertTrue(InteractionDeadline.expired(state, 100L, 100L), state.name());
        }
    }

    @Test
    void overdueInteractionsCannotFireAfterAClientStall() {
        for (ShieldSequenceController.State state : EXPIRING_STATES) {
            assertTrue(InteractionDeadline.expired(state, 3_000_000_000L, 100L), state.name());
        }
    }

    @Test
    void ordinaryTransitionTimesNeverExpireTheSequence() {
        for (ShieldSequenceController.State state : ShieldSequenceController.State.values()) {
            if (!EXPIRING_STATES.contains(state)) {
                assertFalse(InteractionDeadline.expired(state, 99L, 100L), state.name());
                assertFalse(InteractionDeadline.expired(state, 100L, 100L), state.name());
                assertFalse(InteractionDeadline.expired(state, 101L, 100L), state.name());
            }
        }
    }

    @Test
    void nullStateHasNoPendingInteractionDeadline() {
        assertFalse(InteractionDeadline.expired(null, 99L, 100L));
        assertFalse(InteractionDeadline.expired(null, 100L, 100L));
        assertFalse(InteractionDeadline.expired(null, 101L, 100L));
    }

    @Test
    void monotonicDeadlinesNeedNotBePositive() {
        for (ShieldSequenceController.State state : EXPIRING_STATES) {
            assertFalse(InteractionDeadline.expired(state, -101L, -100L), state.name());
            assertTrue(InteractionDeadline.expired(state, -100L, -100L), state.name());
            assertTrue(InteractionDeadline.expired(state, -99L, -100L), state.name());
            assertTrue(InteractionDeadline.expired(state, 0L, 0L), state.name());
        }
    }
}
