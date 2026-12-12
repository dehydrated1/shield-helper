package com.example.stunlite;

/** Small, client-thread-only diagnostic state, independent of the logger and game objects. */
public final class StunDebugStatus {
    private static final State STATE = new State();

    private StunDebugStatus() {
    }

    public static void tickHead() {
        STATE.tickHead();
    }

    public static void tickReturn() {
        STATE.tickReturn();
    }

    public static void input(String hit) {
        STATE.input(hit);
    }

    public static void start(String outcome) {
        STATE.start(outcome);
    }

    public static void followUp(String outcome, long elapsedNanos, float charge) {
        STATE.followUp(outcome, elapsedNanos, charge);
    }

    public static void loggerInfo(boolean enabled) {
        STATE.loggerInfo(enabled);
    }

    public static void failure(String site) {
        STATE.failure(site);
    }

    public static Snapshot snapshot() {
        return STATE.snapshot();
    }

    public record Snapshot(
            long tickHeads,
            long tickReturns,
            long inputs,
            long starts,
            long followUps,
            String lastInput,
            String lastStart,
            String lastFollowUp,
            boolean hasFollowUp,
            long elapsedNanos,
            float charge,
            int logInfoEnabled,
            long failures,
            String lastFailure) {
    }

    /** An isolated instance is useful for tests without resetting live diagnostic state. */
    static final class State {
        private long tickHeads;
        private long tickReturns;
        private long inputs;
        private long starts;
        private long followUps;
        private String lastInput = "none";
        private String lastStart = "none";
        private String lastFollowUp = "none";
        private boolean hasFollowUp;
        private long elapsedNanos;
        private float charge = Float.NaN;
        private int logInfoEnabled = -1;
        private long failures;
        private String lastFailure = "none";

        void tickHead() {
            tickHeads = increment(tickHeads);
        }

        void tickReturn() {
            tickReturns = increment(tickReturns);
        }

        void input(String hit) {
            inputs = increment(inputs);
            lastInput = tag(hit);
        }

        void start(String outcome) {
            starts = increment(starts);
            lastStart = tag(outcome);
        }

        void followUp(String outcome, long elapsedNanos, float charge) {
            followUps = increment(followUps);
            lastFollowUp = tag(outcome);
            hasFollowUp = true;
            this.elapsedNanos = elapsedNanos;
            this.charge = charge;
        }

        void loggerInfo(boolean enabled) {
            logInfoEnabled = enabled ? 1 : 0;
        }

        void failure(String site) {
            failures = increment(failures);
            lastFailure = tag(site);
        }

        Snapshot snapshot() {
            return new Snapshot(tickHeads, tickReturns, inputs, starts, followUps,
                    lastInput, lastStart, lastFollowUp, hasFollowUp, elapsedNanos, charge,
                    logInfoEnabled, failures, lastFailure);
        }

        private static long increment(long value) {
            return value == Long.MAX_VALUE ? Long.MAX_VALUE : value + 1;
        }

        private static String tag(String value) {
            return value == null ? "none" : value;
        }
    }
}
