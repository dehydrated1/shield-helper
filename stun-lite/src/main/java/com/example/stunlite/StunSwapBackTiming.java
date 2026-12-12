package com.example.stunlite;

/** Counts only tick HEADs after the attack's first real tick-end boundary. */
final class StunSwapBackTiming {
    enum Boundary {
        WAIT, FINISH, INTERRUPTED
    }

    private int remainingTicks;
    private boolean tickEnded;
    private boolean dueAfterInputs;

    StunSwapBackTiming(int delayTicks) {
        // Legacy zero means fastest, not an action after the current tick END.
        // Both zero and one become due in the next tick, before its movement.
        remainingTicks = Math.clamp(delayTicks, 1, StunLiteConfig.MAX_SWAP_BACK_DELAY_TICKS);
    }

    boolean hasTickEnded() {
        return tickEnded;
    }

    boolean isDueAfterInputs() {
        // A quiet-input early follow-up may consume the owning Pending first.
        // Otherwise it remains due for the ordinary after-input fallback.
        return dueAfterInputs;
    }

    boolean deferUntilNextInputPhase() {
        if (!dueAfterInputs) {
            return false;
        }
        // Only a completed input callback may defer a still-too-early target.
        // Tick END cannot re-arm this, and deferral preserves the original deadline.
        dueAfterInputs = false;
        remainingTicks = 1;
        return true;
    }

    Boundary onTickEnd() {
        if (dueAfterInputs) {
            // Input dispatch did not complete this tick. Never replay it later.
            return Boundary.INTERRUPTED;
        }
        tickEnded = true;
        return Boundary.WAIT;
    }

    Boundary onTickStart() {
        if (!tickEnded || dueAfterInputs) {
            return Boundary.INTERRUPTED;
        }
        if (remainingTicks > 0) {
            remainingTicks--;
        }
        dueAfterInputs = remainingTicks == 0;
        return dueAfterInputs ? Boundary.FINISH : Boundary.WAIT;
    }
}
