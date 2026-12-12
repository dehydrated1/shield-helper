package com.example.stunlite;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Optional, bounded client-dispatch diagnostics. Never holds game objects. */
final class StunDiagnostics {
    private static final Logger LOGGER = LoggerFactory.getLogger("stun-lite");
    private static final Buffer BUFFER = new Buffer();
    private static final StateTracker STATE = new StateTracker();

    enum InputHit {
        ENTITY, BLOCK, MISS, NONE
    }

    enum StartOutcome {
        STARTED, CONTROL_NOT_READY, PREVIOUS_SEQUENCE_PENDING, ATTACKER_NOT_LOCAL,
        TARGET_NOT_PLAYER, INPUT_OR_PLAYER_UNUSABLE, GAME_MODE_CHANGED,
        STARTING_WITH_AXE, STARTING_WEAPON_UNSUPPORTED, NO_AXE, NO_AXE_CAN_DISABLE,
        RAY_OR_REACH_FAILED, VALIDATION_THREW
    }

    enum Outcome {
        ATTACK_CALL_RETURNED, ATTACK_CALL_THREW, ATTACK_RETURNED_SWING_THREW,
        FIRST_ATTACK_THREW, MANUAL_INPUT, CONTEXT_CHANGED, STATE_CHANGED,
        INTERRUPTED_TICK, DISABLED, DEADLINE, RESTORE_FAILED, MINIMUM_CHARGE,
        TARGET_INVALID, CROSSHAIR_CHANGED, RAY_OR_REACH_FAILED, VALIDATION_THREW,
        CANCELLED
    }

    private StunDiagnostics() {
    }

    static void input(boolean enabled, InputHit hit) {
        if (enabled) {
            BUFFER.add(new InputEntry(hit));
        }
    }

    static void start(boolean enabled, StartOutcome outcome) {
        if (enabled) {
            BUFFER.add(new StartEntry(outcome));
        }
    }

    static void observeState(boolean debug, boolean available, boolean enabled,
                             boolean ready, boolean doubleClick, int targetMillis) {
        StateEntry change = STATE.observe(debug, available, enabled, ready, doubleClick, targetMillis);
        if (change != null) {
            BUFFER.add(change);
        }
    }

    static Trace begin(boolean enabled, int targetMillis) {
        return enabled ? new Trace(targetMillis) : null;
    }

    static void complete(Trace trace, Outcome outcome, long elapsedNanos) {
        if (trace != null && trace.finish(outcome, elapsedNanos)) {
            StunDebugStatus.followUp(trace.outcome.name(), trace.elapsedNanos, trace.attackCharge);
            BUFFER.add(trace);
        }
    }

    static void flush() {
        // Called only at tick RETURN with no pending follow-up, never in its
        // deadline window. Even a broken logging backend cannot break input.
        StunDebugStatus.loggerInfo(LOGGER.isInfoEnabled());
        BUFFER.flush(message -> LOGGER.info(message));
    }

    interface Entry {
        String message();
    }

    record InputEntry(InputHit hit) implements Entry {
        @Override
        public String message() {
            return "[Stun Lite input] start_attack_head=true hit=" + hit;
        }
    }

    record StartEntry(StartOutcome outcome) implements Entry {
        @Override
        public String message() {
            return "[Stun Lite start] outcome=" + outcome;
        }
    }

    record StateEntry(boolean debug, boolean available, boolean enabled, boolean ready,
                      boolean doubleClick, int targetMillis) implements Entry {
        @Override
        public String message() {
            return "[Stun Lite debug] active=" + debug + " available=" + available
                    + " lite_enabled=" + enabled + " attack_ready=" + ready
                    + " double_click=" + doubleClick + " target_ms=" + targetMillis;
        }
    }

    static final class StateTracker {
        private int previous = -1;

        StateEntry observe(boolean debug, boolean available, boolean enabled, boolean ready,
                           boolean doubleClick, int targetMillis) {
            int target = Math.clamp(targetMillis, 0, StunLiteConfig.MAX_SECOND_HIT_DELAY_MILLIS);
            int state = (debug ? 1 : 0) | (available ? 2 : 0) | (enabled ? 4 : 0)
                    | (ready ? 8 : 0) | (doubleClick ? 16 : 0) | (target << 5);
            if (state == previous) {
                return null;
            }
            boolean wasDebugging = previous >= 0 && (previous & 1) != 0;
            previous = state;
            return debug || wasDebugging
                    ? new StateEntry(debug, available, enabled, ready, doubleClick, target) : null;
        }
    }

    static final class Trace implements Entry {
        final int targetMillis;
        float attackCharge = Float.NaN;
        int deferredInputs;
        private Outcome cancellation = Outcome.CANCELLED;
        private Outcome outcome;
        private long elapsedNanos;

        Trace(int targetMillis) {
            this.targetMillis = targetMillis;
        }

        void noteCancellation(Outcome reason) {
            if (cancellation == Outcome.CANCELLED) {
                cancellation = reason;
            }
        }

        boolean finish(Outcome result, long elapsed) {
            if (outcome != null) {
                return false;
            }
            outcome = result == Outcome.CANCELLED ? cancellation : result;
            elapsedNanos = elapsed;
            return true;
        }

        @Override
        public String message() {
            String charge = Float.isFinite(attackCharge)
                    ? String.format(Locale.ROOT, "%.3f", attackCharge) : "unavailable";
            return String.format(Locale.ROOT,
                    "[Stun Lite follow-up] outcome=%s elapsed_ms=%.3f target_ms=%d "
                            + "client_charge=%s deferred_inputs=%d server_damage=unknown",
                    outcome, elapsedNanos / 1_000_000.0D, targetMillis, charge, deferredInputs);
        }
    }

    static final class Buffer {
        static final int CAPACITY = 16;
        static final int PER_FLUSH = 4;
        private final ArrayDeque<Entry> samples = new ArrayDeque<>(CAPACITY);
        private int dropped;

        void add(Entry trace) {
            if (samples.size() == CAPACITY) {
                samples.removeFirst();
                dropped = Math.min(Integer.MAX_VALUE - 1, dropped) + 1;
            }
            samples.addLast(trace);
        }

        void flush(Consumer<String> sink) {
            if (dropped > 0) {
                int count = dropped;
                dropped = 0;
                emit(sink, "[Stun Lite follow-up] dropped_samples=" + count);
            }
            for (int count = 0; count < PER_FLUSH && !samples.isEmpty(); count++) {
                Entry sample = samples.removeFirst();
                // Formatting and output are both outside the critical path.
                try {
                    emit(sink, sample.message());
                } catch (RuntimeException ignored) {
                    // Diagnostics must never alter combat or be retried forever.
                    StunDebugStatus.failure("log-format");
                }
            }
        }

        private static void emit(Consumer<String> sink, String message) {
            try {
                sink.accept(message);
            } catch (RuntimeException ignored) {
                // No repeated failing output and no impact on vanilla input.
                StunDebugStatus.failure("log-sink");
            }
        }
    }
}
