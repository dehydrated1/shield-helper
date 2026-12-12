package com.example.stunlite;

import org.junit.jupiter.api.Test;

import static com.example.stunlite.StunSwapBackTiming.Boundary.FINISH;
import static com.example.stunlite.StunSwapBackTiming.Boundary.INTERRUPTED;
import static com.example.stunlite.StunSwapBackTiming.Boundary.WAIT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunSwapBackTimingTest {
    @Test
    void earlyInputPhaseCanDeferTheTargetWithoutDispatchingAtTickEnd() {
        StunSwapBackTiming timing = dueTiming(0);
        assertEquals(StunTiming.Decision.WAIT, StunTiming.decide(true, 0L, 10_000_000L, 25));
        assertTrue(timing.deferUntilNextInputPhase());
        assertFalse(timing.isDueAfterInputs());
        assertEquals(WAIT, timing.onTickEnd());
        assertFalse(timing.isDueAfterInputs());
        assertEquals(FINISH, timing.onTickStart());
        assertTrue(timing.isDueAfterInputs());
        assertTrue(StunTiming.canFollowUp(timing.hasTickEnded(), true, 0L, 35_000_000L, 25));
    }

    @Test
    void deferredTargetStillExpiresRelativeToTheOriginalHit() {
        StunSwapBackTiming timing = dueTiming(0);
        assertEquals(StunTiming.Decision.WAIT, StunTiming.decide(true, 0L, 10_000_000L, 25));
        assertTrue(timing.deferUntilNextInputPhase());
        assertEquals(WAIT, timing.onTickEnd());
        assertEquals(FINISH, timing.onTickStart());
        assertEquals(StunTiming.Decision.SKIP, StunTiming.decide(true, 0L, 100_000_001L, 25));
        assertFalse(StunTiming.canFollowUp(timing.hasTickEnded(), true, 0L, 100_000_001L, 25));
    }

    @Test
    void onlyADueInputPhaseCanDeferAndSkippedDeferredInputsCannotReplay() {
        StunSwapBackTiming timing = new StunSwapBackTiming(0);
        assertFalse(timing.deferUntilNextInputPhase());
        assertEquals(WAIT, timing.onTickEnd());
        assertFalse(timing.deferUntilNextInputPhase());
        assertEquals(FINISH, timing.onTickStart());
        assertTrue(timing.deferUntilNextInputPhase());
        assertFalse(timing.deferUntilNextInputPhase());
        assertEquals(WAIT, timing.onTickEnd());
        assertEquals(FINISH, timing.onTickStart());
        assertEquals(INTERRUPTED, timing.onTickEnd());
        assertEquals(INTERRUPTED, timing.onTickStart());
    }

    @Test
    void defaultWaitsForTheFollowingTicksCompletedManualInputs() {
        StunSwapBackTiming timing = new StunSwapBackTiming(0);
        assertFalse(timing.hasTickEnded());
        assertFalse(timing.isDueAfterInputs());
        assertEquals(WAIT, timing.onTickEnd());
        assertTrue(timing.hasTickEnded());
        assertFalse(timing.isDueAfterInputs(), "Tick END observes completion but cannot dispatch a restore.");
        assertEquals(FINISH, timing.onTickStart());
        assertTrue(timing.isDueAfterInputs(), "Default zero uses the first following pre-physics input phase.");
    }

    @Test
    void oneTickDelayBecomesDueForTheFollowingTicksCompletedManualInputs() {
        StunSwapBackTiming timing = new StunSwapBackTiming(1);
        assertEquals(WAIT, timing.onTickEnd());
        assertFalse(timing.isDueAfterInputs());
        assertEquals(FINISH, timing.onTickStart());
        assertTrue(timing.isDueAfterInputs());
    }

    @Test
    void zeroAndOneBothUseTheFirstFollowingSafeInputPhase() {
        StunSwapBackTiming fastest = new StunSwapBackTiming(0);
        StunSwapBackTiming oneTick = new StunSwapBackTiming(1);
        assertEquals(oneTick.onTickEnd(), fastest.onTickEnd());
        assertEquals(oneTick.onTickStart(), fastest.onTickStart());
        assertTrue(fastest.isDueAfterInputs());
        assertTrue(oneTick.isDueAfterInputs());
    }

    @Test
    void everyPositiveDelayCountsExactlyItsConfiguredFollowingTickHeads() {
        for (int delay = 1; delay <= 4; delay++) {
            StunSwapBackTiming timing = new StunSwapBackTiming(delay);
            assertEquals(WAIT, timing.onTickEnd());
            assertTrue(timing.hasTickEnded());
            assertFalse(timing.isDueAfterInputs());
            for (int boundary = 1; boundary < delay; boundary++) {
                assertEquals(WAIT, timing.onTickStart(), "Delay " + delay + ", tick HEAD " + boundary);
                assertFalse(timing.isDueAfterInputs());
                assertEquals(WAIT, timing.onTickEnd(), "Delay " + delay + ", tick END " + boundary);
            }
            assertEquals(FINISH, timing.onTickStart());
            assertTrue(timing.isDueAfterInputs(), "Delay " + delay + " must finish after this tick's input.");
        }
    }

    @Test
    void repeatedTickEndsDoNotShortenTheHold() {
        StunSwapBackTiming timing = new StunSwapBackTiming(2);
        assertEquals(WAIT, timing.onTickEnd());
        assertEquals(WAIT, timing.onTickEnd());
        assertFalse(timing.isDueAfterInputs());
        assertEquals(WAIT, timing.onTickStart());
        assertFalse(timing.isDueAfterInputs());
        assertEquals(FINISH, timing.onTickStart());
        assertTrue(timing.isDueAfterInputs());
    }

    @Test
    void missingFirstTickEndMeansRestoreOnlyForEveryDelay() {
        for (int delay = 0; delay <= 4; delay++) {
            StunSwapBackTiming timing = new StunSwapBackTiming(delay);
            assertEquals(INTERRUPTED, timing.onTickStart());
            assertFalse(timing.hasTickEnded());
            assertFalse(timing.isDueAfterInputs());
            assertFalse(StunTiming.canFollowUp(timing.hasTickEnded(), true, 100L, 101L));
        }
    }

    @Test
    void skippedManualInputPhaseAtDueTickEndRequiresRestoreOnly() {
        for (int delay = 0; delay <= 4; delay++) {
            StunSwapBackTiming timing = dueTiming(delay);
            assertEquals(INTERRUPTED, timing.onTickEnd(),
                    "A due operation surviving input is invalidated, not dispatched at tick END.");
            assertEquals(INTERRUPTED, timing.onTickStart(),
                    "The next safe tick HEAD must cancel rather than replay missed input work.");
        }
    }

    @Test
    void skippedManualInputPhaseAndTickEndCannotReplayOnTheNextTickHead() {
        for (int delay = 0; delay <= 4; delay++) {
            StunSwapBackTiming timing = dueTiming(delay);
            assertEquals(INTERRUPTED, timing.onTickStart(),
                    "Missing the due input phase must not migrate a follow-up to the next tick.");
        }
    }

    @Test
    void explicitCancellationCannotBecomeAFollowUpWhenManualInputsHaveRun() {
        for (int delay = 0; delay <= 4; delay++) {
            StunSwapBackTiming timing = dueTiming(delay);
            assertFalse(StunTiming.canFollowUp(timing.hasTickEnded(), false, 100L, 101L));
        }
    }

    @Test
    void holdCompletionDoesNotExtendTheOneHundredMillisecondAttackDeadline() {
        for (int delay = 0; delay <= 4; delay++) {
            StunSwapBackTiming timing = dueTiming(delay);
            assertTrue(StunTiming.canFollowUp(timing.hasTickEnded(), true, 100L, 100_000_100L));
            assertFalse(StunTiming.canFollowUp(timing.hasTickEnded(), true, 100L, 100_000_101L),
                    "Delay " + delay + " must not relax the deadline by even one nanosecond.");
            assertFalse(StunTiming.canFollowUp(timing.hasTickEnded(), true, 100L, 200_000_100L));
            assertFalse(StunTiming.canFollowUp(timing.hasTickEnded(), true, 100L, 3_000_000_100L));
        }
    }

    @Test
    void clampsOutOfRangeCapturedSettings() {
        StunSwapBackTiming belowMinimum = new StunSwapBackTiming(-1);
        assertEquals(WAIT, belowMinimum.onTickEnd());
        assertEquals(FINISH, belowMinimum.onTickStart());
        assertTrue(belowMinimum.isDueAfterInputs());
        StunSwapBackTiming timing = new StunSwapBackTiming(Integer.MAX_VALUE);
        assertEquals(WAIT, timing.onTickEnd());
        for (int boundary = 1; boundary < 4; boundary++) {
            assertEquals(WAIT, timing.onTickStart());
        }
        assertEquals(FINISH, timing.onTickStart());
        assertTrue(timing.isDueAfterInputs());
    }

    private static StunSwapBackTiming dueTiming(int delay) {
        StunSwapBackTiming timing = new StunSwapBackTiming(delay);
        assertEquals(WAIT, timing.onTickEnd());
        for (int boundary = 1; boundary < delay; boundary++) {
            assertEquals(WAIT, timing.onTickStart());
            assertEquals(WAIT, timing.onTickEnd());
        }
        assertEquals(FINISH, timing.onTickStart());
        assertTrue(timing.isDueAfterInputs());
        return timing;
    }
}
