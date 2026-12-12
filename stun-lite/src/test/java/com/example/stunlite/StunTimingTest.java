package com.example.stunlite;

import org.junit.jupiter.api.Test;

import static com.example.stunlite.StunTiming.Decision.READY;
import static com.example.stunlite.StunTiming.Decision.SKIP;
import static com.example.stunlite.StunTiming.Decision.WAIT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunTimingTest {
    @Test
    void everyTargetIsAMinimumDelayAndNeverExtendsTheHardDeadline() {
        long start = 123_456_789L;
        for (int target = 0; target <= 50; target++) {
            long targetNanos = target * 1_000_000L;
            if (target > 0) {
                assertEquals(WAIT, StunTiming.decide(true, start, start + targetNanos - 1L, target));
                assertFalse(StunTiming.canFollowUp(true, true, start, start + targetNanos - 1L, target));
            }
            assertEquals(READY, StunTiming.decide(true, start, start + targetNanos, target));
            assertTrue(StunTiming.canFollowUp(true, true, start, start + targetNanos, target));
            assertTrue(StunTiming.canFollowUp(true, true, start, start + 100_000_000L, target));
            assertEquals(SKIP, StunTiming.decide(true, start, start + 100_000_001L, target));
            assertFalse(StunTiming.canFollowUp(true, true, start, start + 100_000_001L, target));
        }
    }

    @Test
    void targetCannotBypassTheNaturalTickBoundaryOrCancellation() {
        for (int target = 0; target <= 50; target++) {
            assertFalse(StunTiming.canFollowUp(false, true, 0L, 50_000_000L, target));
            assertFalse(StunTiming.canFollowUp(true, false, 0L, 50_000_000L, target));
            assertEquals(SKIP, StunTiming.decide(false, 0L, 0L, target));
            assertEquals(SKIP, StunTiming.decide(true, 0L, -1L, target));
        }
    }

    @Test
    void fiftyMillisecondTargetAcceptsTheFirstCheckAfterTheRequestedDelay() {
        assertEquals(WAIT, StunTiming.decide(true, 0L, 49_999_999L, 50));
        assertEquals(READY, StunTiming.decide(true, 0L, 50_000_000L, 50));
        assertEquals(READY, StunTiming.decide(true, 0L, 50_000_001L, 50));
    }

    @Test
    void clampsInvalidTargetValuesWithoutChangingTheDeadline() {
        assertEquals(READY, StunTiming.decide(true, 0L, 0L, Integer.MIN_VALUE));
        assertEquals(WAIT, StunTiming.decide(true, 0L, 49_999_999L, Integer.MAX_VALUE));
        assertEquals(READY, StunTiming.decide(true, 0L, 50_000_000L, Integer.MAX_VALUE));
        assertEquals(SKIP, StunTiming.decide(true, 0L, 100_000_001L, Integer.MAX_VALUE));
    }

    @Test
    void targetAndDeadlineWorkAcrossNanoTimeWrap() {
        long start = Long.MAX_VALUE - 5_000_000L;
        assertEquals(WAIT, StunTiming.decide(true, start, start + 24_999_999L, 25));
        assertEquals(READY, StunTiming.decide(true, start, start + 25_000_000L, 25));
        assertEquals(READY, StunTiming.decide(true, start, start + 100_000_000L, 25));
        assertEquals(SKIP, StunTiming.decide(true, start, start + 100_000_001L, 25));
    }

    @Test
    void permitsFollowUpAtFirstHitTimeOnceTickHasEnded() {
        assertTrue(StunTiming.canFollowUp(true, true, 100L, 100L));
    }

    @Test
    void rejectsTimeBeforeFirstHit() {
        assertFalse(StunTiming.canFollowUp(true, true, 100L, 99L));
    }

    @Test
    void permitsTimeImmediatelyAfterFirstHit() {
        assertTrue(StunTiming.canFollowUp(true, true, 100L, 101L));
    }

    @Test
    void permitsExactlyOneHundredMilliseconds() {
        assertTrue(StunTiming.canFollowUp(true, true, 100L, 100_000_100L));
    }

    @Test
    void rejectsOneNanosecondPastOneHundredMilliseconds() {
        assertFalse(StunTiming.canFollowUp(true, true, 100L, 100_000_101L));
    }

    @Test
    void rejectsFollowUpAfterThreeSecondStall() {
        assertFalse(StunTiming.canFollowUp(true, true, 100L, 3_000_000_100L));
    }

    @Test
    void waitsUntilTheTickEnds() {
        assertFalse(StunTiming.canFollowUp(false, true, 100L, 101L));
    }

    @Test
    void rejectsExplicitlyCancelledFollowUp() {
        assertFalse(StunTiming.canFollowUp(true, false, 100L, 101L));
    }

    @Test
    void handlesNegativeNanoTimeOrigin() {
        assertTrue(StunTiming.canFollowUp(true, true, -150_000_000L, -50_000_000L));
        assertFalse(StunTiming.canFollowUp(true, true, -150_000_000L, -49_999_999L));
    }

    @Test
    void handlesSmallElapsedTimeAcrossNanoTimeWrap() {
        assertTrue(StunTiming.canFollowUp(true, true, Long.MAX_VALUE - 9L, Long.MIN_VALUE + 10L));
        assertFalse(StunTiming.canFollowUp(true, true, Long.MIN_VALUE + 10L, Long.MAX_VALUE - 9L));
    }
}
