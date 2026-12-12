package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PendingShieldRaiseTest {
    private static final long START_NANOS = 1_000_000_000L;
    private static final long START_MOVEMENT = 42L;

    @Test
    void acceptsImmediateAndNormalFiveTickShieldRaise() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 0);

        assertTrue(pending.canContinue(START_NANOS, START_MOVEMENT, 0));
        for (int tick = 1; tick <= 5; tick++) {
            assertTrue(pending.canContinue(
                    START_NANOS + tick * 50_000_000L, START_MOVEMENT + tick, tick));
        }
    }

    @Test
    void acceptsTheLastInstantBeforeBothBounds() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 2);

        assertTrue(pending.canContinue(
                START_NANOS + 349_999_999L, START_MOVEMENT + 6, 8));
    }

    @Test
    void expiresAtExactly350MillisecondsEvenWithoutMovement() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 0);

        assertFalse(pending.canContinue(START_NANOS + 350_000_000L, START_MOVEMENT, 0));
        assertFalse(pending.canContinue(START_NANOS + 350_000_001L, START_MOVEMENT, 5));
    }

    @Test
    void expiresAtExactlySevenMovementsEvenIfTheyRunQuickly() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 0);

        assertFalse(pending.canContinue(START_NANOS + 10L, START_MOVEMENT + 7, 7));
        assertFalse(pending.canContinue(START_NANOS + 11L, START_MOVEMENT + 8, 8));
    }

    @Test
    void repeatedPollingNeverExtendsTheTimeDeadline() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 1);

        for (int millisecond = 0; millisecond < 350; millisecond++) {
            assertTrue(pending.canContinue(
                    START_NANOS + millisecond * 1_000_000L, START_MOVEMENT, 1));
        }
        assertFalse(pending.canContinue(START_NANOS + 350_000_000L, START_MOVEMENT, 1));
    }

    @Test
    void repeatedPollingNeverExtendsTheMovementDeadline() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 0);

        for (int tick = 0; tick < 7; tick++) {
            assertTrue(pending.canContinue(START_NANOS + tick, START_MOVEMENT + tick, tick));
        }
        assertFalse(pending.canContinue(START_NANOS + 7L, START_MOVEMENT + 7L, 7));
    }

    @Test
    void restartedUseCannotResumeTheOriginalClick() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 2);

        assertTrue(pending.canContinue(START_NANOS + 50_000_000L, START_MOVEMENT + 1L, 3));
        assertFalse(pending.canContinue(START_NANOS + 100_000_000L, START_MOVEMENT + 2L, 0));
        assertFalse(pending.canContinue(START_NANOS + 150_000_000L, START_MOVEMENT + 3L, 5));
    }

    @Test
    void rejectsAUseCounterRewindThatIsStillAboveItsInitialValue() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 1);

        assertTrue(pending.canContinue(START_NANOS + 1L, START_MOVEMENT + 1L, 4));
        assertFalse(pending.canContinue(START_NANOS + 2L, START_MOVEMENT + 2L, 3));
    }

    @Test
    void rejectsClockRewindFromTheLastSuccessfulPoll() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 0);

        assertTrue(pending.canContinue(START_NANOS + 20L, START_MOVEMENT + 1L, 1));
        assertFalse(pending.canContinue(START_NANOS + 10L, START_MOVEMENT + 1L, 1));
        assertFalse(pending.canContinue(START_NANOS + 30L, START_MOVEMENT + 2L, 2));
    }

    @Test
    void rejectsMovementRewindFromTheLastSuccessfulPoll() {
        PendingShieldRaise pending = new PendingShieldRaise(START_NANOS, START_MOVEMENT, 0);

        assertTrue(pending.canContinue(START_NANOS + 10L, START_MOVEMENT + 2L, 2));
        assertFalse(pending.canContinue(START_NANOS + 20L, START_MOVEMENT + 1L, 2));
        assertFalse(pending.canContinue(START_NANOS + 30L, START_MOVEMENT + 3L, 3));
    }

    @Test
    void rejectsObservationsBeforeTheStartingClocks() {
        assertFalse(new PendingShieldRaise(START_NANOS, START_MOVEMENT, 0)
                .canContinue(START_NANOS - 1L, START_MOVEMENT, 0));
        assertFalse(new PendingShieldRaise(START_NANOS, START_MOVEMENT, 0)
                .canContinue(START_NANOS, START_MOVEMENT - 1L, 0));
    }

    @Test
    void acceptsNegativeNanoTimeOriginsAndClockWraparound() {
        assertTrue(new PendingShieldRaise(-100_000_000L, START_MOVEMENT, 0)
                .canContinue(150_000_000L, START_MOVEMENT + 5L, 5));
        assertTrue(new PendingShieldRaise(Long.MAX_VALUE - 5L, START_MOVEMENT, 0)
                .canContinue(Long.MIN_VALUE + 4L, START_MOVEMENT, 0));
    }

    @Test
    void invalidStartingCountersCannotCreateAReusableWait() {
        assertFalse(new PendingShieldRaise(START_NANOS, -1L, 0)
                .canContinue(START_NANOS, 0L, 0));
        assertFalse(new PendingShieldRaise(START_NANOS, START_MOVEMENT, -1)
                .canContinue(START_NANOS, START_MOVEMENT, 0));
    }
}
