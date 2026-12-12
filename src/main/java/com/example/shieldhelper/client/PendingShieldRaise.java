package com.example.shieldhelper.client;

/** A bounded wait for one clicked shield use to become capable of blocking. */
final class PendingShieldRaise {
    static final long MAX_WAIT_NANOS = 350_000_000L;
    static final long MAX_WAIT_MOVEMENTS = 7L;

    private final long startNanos;
    private final long startMovementTick;
    private long lastObservedNanos;
    private long lastObservedMovementTick;
    private int lastObservedUseTicks;
    private boolean valid;

    PendingShieldRaise(long startNanos, long startMovementTick, int initialUseTicks) {
        this.startNanos = startNanos;
        this.startMovementTick = startMovementTick;
        this.lastObservedNanos = startNanos;
        this.lastObservedMovementTick = startMovementTick;
        this.lastObservedUseTicks = initialUseTicks;
        this.valid = startMovementTick >= 0L && initialUseTicks >= 0;
    }

    /**
     * False permanently expires this wait. The caller separately checks the
     * clicked target, shield stack, context and actual blocking eligibility.
     */
    boolean canContinue(long nowNanos, long movementTick, int useTicks) {
        long elapsedNanos = nowNanos - this.startNanos;
        long elapsedMovements = movementTick - this.startMovementTick;
        if (!this.valid
                || elapsedNanos < 0L || elapsedNanos >= MAX_WAIT_NANOS
                || elapsedMovements < 0L || elapsedMovements >= MAX_WAIT_MOVEMENTS
                || nowNanos - this.lastObservedNanos < 0L
                || movementTick < this.lastObservedMovementTick
                || useTicks < this.lastObservedUseTicks) {
            this.valid = false;
            return false;
        }

        this.lastObservedNanos = nowNanos;
        this.lastObservedMovementTick = movementTick;
        this.lastObservedUseTicks = useTicks;
        return true;
    }
}
