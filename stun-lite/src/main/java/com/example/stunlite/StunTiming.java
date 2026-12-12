package com.example.stunlite;

final class StunTiming {
    // The target can be 50 ms. Allow one more nominal client tick for a safe
    // input phase, with expiry always measured from the original axe hit.
    static final long MAX_FOLLOW_UP_NANOS = 100_000_000L;

    enum Decision {
        WAIT, READY, SKIP
    }

    private StunTiming() {
    }

    static boolean canFollowUp(boolean tickEnded, boolean followUpAllowed,
            long firstHitNanos, long nowNanos) {
        return canFollowUp(tickEnded, followUpAllowed, firstHitNanos, nowNanos, 0);
    }

    static boolean canFollowUp(boolean tickEnded, boolean followUpAllowed,
            long firstHitNanos, long nowNanos, int targetDelayMillis) {
        return tickEnded && decide(followUpAllowed, firstHitNanos, nowNanos, targetDelayMillis) == Decision.READY;
    }

    static Decision decide(boolean followUpAllowed, long firstHitNanos, long nowNanos,
                           int targetDelayMillis) {
        long elapsedNanos = nowNanos - firstHitNanos;
        if (!followUpAllowed || elapsedNanos < 0L || elapsedNanos > MAX_FOLLOW_UP_NANOS) {
            return Decision.SKIP;
        }
        long targetNanos = Math.clamp(targetDelayMillis, 0, StunLiteConfig.MAX_SECOND_HIT_DELAY_MILLIS)
                * 1_000_000L;
        return elapsedNanos < targetNanos ? Decision.WAIT : Decision.READY;
    }
}
