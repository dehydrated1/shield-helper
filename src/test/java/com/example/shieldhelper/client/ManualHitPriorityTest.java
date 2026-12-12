package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ManualHitPriorityTest {
    @Test
    void regularModeNeedsBothDelayRangesToBeZero() {
        assertTrue(ManualHitPriority.canDisableImmediately(false, false, 0, 0));
        assertFalse(ManualHitPriority.canDisableImmediately(false, false, 1, 0));
        assertFalse(ManualHitPriority.canDisableImmediately(false, false, 0, 1));
        assertFalse(ManualHitPriority.canDisableImmediately(false, false, 100, 100));
    }

    @Test
    void superBlatantModeIgnoresConfiguredDelayRanges() {
        assertTrue(ManualHitPriority.canDisableImmediately(false, true, 0, 0));
        assertTrue(ManualHitPriority.canDisableImmediately(false, true, 100, 0));
        assertTrue(ManualHitPriority.canDisableImmediately(false, true, 0, 100));
        assertTrue(ManualHitPriority.canDisableImmediately(false, true, 100, 100));
    }

    @Test
    void activeItemUseMustNeverBecomeAnAutomaticReleaseAndDelayedAttack() {
        assertFalse(ManualHitPriority.canDisableImmediately(true, false, 0, 0));
        assertFalse(ManualHitPriority.canDisableImmediately(true, true, 0, 0));
        assertFalse(ManualHitPriority.canDisableImmediately(true, true, 100, 100));
    }

    @Test
    void preemptionRequiresThePreviousAttackAndMovementPhaseToBeFinished() {
        assertTrue(ManualHitPriority.atSafeBoundary(false, false, 9L, 10L));
        assertFalse(ManualHitPriority.atSafeBoundary(true, false, 9L, 10L));
        assertFalse(ManualHitPriority.atSafeBoundary(false, true, 9L, 10L));
        assertFalse(ManualHitPriority.atSafeBoundary(true, true, 9L, 10L));
    }

    @Test
    void aUsePacketInTheCurrentMovementTickCannotBePreempted() {
        assertFalse(ManualHitPriority.atSafeBoundary(false, false, 10L, 10L));
        assertFalse(ManualHitPriority.atSafeBoundary(false, false, 11L, 10L));
        assertTrue(ManualHitPriority.atSafeBoundary(false, false, 10L, 11L));
        assertTrue(ManualHitPriority.atSafeBoundary(false, false, Long.MIN_VALUE, 0L));
    }

    @Test
    void automatedFollowUpsHaveShortBoundedWindows() {
        assertEquals(50, ManualHitPriority.STUN_WINDOW_MILLIS,
                "the double-click must remain within the user's fifty-millisecond cap");
        assertEquals(250, ManualHitPriority.WEB_RETRY_MILLIS,
                "a failed placement must not retain the user's attack for seconds");
    }

    @Test
    void missedStunAllowsLessThanOneTickOfWebGraceButNeverRevivesStalledIntent() {
        long deadline = 1_000_000_000L;

        assertFalse(ManualHitPriority.canPreserveWebAfterMissedStun(deadline - 1L, deadline));
        assertTrue(ManualHitPriority.canPreserveWebAfterMissedStun(deadline, deadline));
        assertTrue(ManualHitPriority.canPreserveWebAfterMissedStun(
                deadline + 49_999_999L, deadline));
        assertFalse(ManualHitPriority.canPreserveWebAfterMissedStun(
                deadline + 50_000_000L, deadline));
        assertFalse(ManualHitPriority.canPreserveWebAfterMissedStun(
                deadline + 3_000_000_000L, deadline));
    }
}
