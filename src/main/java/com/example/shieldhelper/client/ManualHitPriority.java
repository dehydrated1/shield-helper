package com.example.shieldhelper.client;

/** Timing and ownership rules for a click that must not become a delayed attack. */
final class ManualHitPriority {
    static final int WEB_RETRY_MILLIS = 250;
    static final int STUN_WINDOW_MILLIS = 50;

    private ManualHitPriority() {
    }

    static boolean canDisableImmediately(boolean usingItem, boolean ignoresConfiguredDelays,
                                          int maximumSwapDelay, int maximumAttackDelay) {
        return !usingItem && (ignoresConfiguredDelays
                || maximumSwapDelay == 0 && maximumAttackDelay == 0);
    }

    static boolean atSafeBoundary(boolean attackAwaitingMovement,
                                   boolean afterMovementPacketPhase,
                                   long lastUseMovementTick, long movementTick) {
        return !attackAwaitingMovement && !afterMovementPacketPhase
                && lastUseMovementTick < movementTick;
    }

    static boolean canPreserveWebAfterMissedStun(long now, long stunDeadline) {
        // One ordinary tick of grace for preparing a web, not for sending a
        // late extra attack. A stalled client must not revive old web intent.
        long lateBy = now - stunDeadline;
        return lateBy >= 0L && lateBy < STUN_WINDOW_MILLIS * 1_000_000L;
    }
}
