package com.example.stunlite;

import java.io.IOException;
import java.lang.classfile.constantpool.ClassEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static com.example.stunlite.StunDiagnostics.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

class StunDiagnosticsTest {
    @Test
    void completedFollowUpReachesHudOnceWithoutAnyLogFlush() {
        long before = StunDebugStatus.snapshot().followUps();
        var trace = StunDiagnostics.begin(true, 0);
        trace.noteCancellation(MANUAL_INPUT);
        trace.attackCharge = 0.25F;
        StunDiagnostics.complete(trace, CANCELLED, 12_000_000L);
        var completed = StunDebugStatus.snapshot();
        assertEquals(before + 1, completed.followUps());
        assertEquals("MANUAL_INPUT", completed.lastFollowUp());
        assertEquals(12_000_000L, completed.elapsedNanos());
        assertEquals(0.25F, completed.charge());
        StunDiagnostics.complete(trace, ATTACK_CALL_RETURNED, 13_000_000L);
        StunDiagnostics.complete(null, DEADLINE, 60_000_000L);
        assertEquals(completed, StunDebugStatus.snapshot());
    }

    @Test
    void disabledDiagnosticsAllocateNoTraceAndNullCompletionDoesNothing() {
        assertNull(StunDiagnostics.begin(false, 0));
        assertDoesNotThrow(() -> StunDiagnostics.complete(null, DEADLINE, 60_000_000L));
        assertNotNull(StunDiagnostics.begin(true, 0));
    }

    @Test
    void completedDispatchReportsPreAttackChargeAndNeverClaimsServerDamage() {
        StunDiagnostics.Trace trace = StunDiagnostics.begin(true, 25);
        trace.attackCharge = 0.12F;
        trace.deferredInputs = 1;
        assertTrue(trace.finish(ATTACK_CALL_RETURNED, 35_125_000L));
        assertEquals("[Stun Lite follow-up] outcome=ATTACK_CALL_RETURNED elapsed_ms=35.125 target_ms=25 "
                + "client_charge=0.120 deferred_inputs=1 server_damage=unknown", trace.message());
    }

    @Test
    void cancellationKeepsItsFirstCauseAndCompletionIsOneShot() {
        StunDiagnostics.Trace trace = StunDiagnostics.begin(true, 0);
        trace.noteCancellation(MANUAL_INPUT);
        trace.noteCancellation(STATE_CHANGED);
        assertTrue(trace.finish(CANCELLED, 42_000_000L));
        assertFalse(trace.finish(ATTACK_CALL_RETURNED, 43_000_000L));
        assertTrue(trace.message().contains("outcome=MANUAL_INPUT"));
        assertTrue(trace.message().contains("elapsed_ms=42.000"));
        assertTrue(trace.message().contains("client_charge=unavailable"));
    }

    @Test
    void everyTerminalReasonIsVisibleAndChargeMayBeUnavailable() {
        for (var outcome : StunDiagnostics.Outcome.values()) {
            StunDiagnostics.Trace trace = StunDiagnostics.begin(true, 0);
            assertTrue(trace.finish(outcome, 50_000_001L));
            assertTrue(trace.message().contains("outcome=" + outcome));
            assertTrue(trace.message().contains("server_damage=unknown"));
        }
    }

    @Test
    void formattingIsStableUnderNonEnglishLocales() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            var trace = StunDiagnostics.begin(true, 0);
            trace.attackCharge = 0.5F;
            trace.finish(ATTACK_CALL_RETURNED, 1_250_000L);
            assertTrue(trace.message().contains("elapsed_ms=1.250"));
            assertTrue(trace.message().contains("client_charge=0.500"));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void recordingDoesNotEmitUntilExplicitlyFlushedAndEachSampleEmitsOnce() {
        var buffer = new StunDiagnostics.Buffer();
        var lines = new ArrayList<String>();
        buffer.add(sample(1));
        assertTrue(lines.isEmpty());
        buffer.flush(lines::add);
        assertEquals(1, lines.size());
        buffer.flush(lines::add);
        assertEquals(1, lines.size());
    }

    @Test
    void bufferDropsOldestOnOverflowAndLimitsEachFlush() {
        var buffer = new StunDiagnostics.Buffer();
        var lines = new ArrayList<String>();
        for (int index = 0; index < StunDiagnostics.Buffer.CAPACITY + 3; index++) {
            buffer.add(sample(index));
        }
        buffer.flush(lines::add);
        assertEquals(1 + StunDiagnostics.Buffer.PER_FLUSH, lines.size());
        assertEquals("[Stun Lite follow-up] dropped_samples=3", lines.getFirst());
        assertTrue(lines.get(1).contains("elapsed_ms=3.000"));
        for (int count = 0; count < StunDiagnostics.Buffer.CAPACITY; count++) {
            buffer.flush(lines::add);
        }
        assertEquals(1 + StunDiagnostics.Buffer.CAPACITY, lines.size());
        assertTrue(lines.getLast().contains("elapsed_ms=18.000"));
    }

    @Test
    void failingLogSinkCannotBreakTheTickOrRetrySamplesForever() {
        var buffer = new StunDiagnostics.Buffer();
        AtomicInteger calls = new AtomicInteger();
        for (int index = 0; index < StunDiagnostics.Buffer.CAPACITY + 1; index++) {
            buffer.add(sample(index));
        }
        assertDoesNotThrow(() -> buffer.flush(message -> {
            calls.incrementAndGet();
            throw new IllegalStateException("logging failure");
        }));
        assertEquals(1 + StunDiagnostics.Buffer.PER_FLUSH, calls.get());
        var surviving = new ArrayList<String>();
        for (int count = 0; count < StunDiagnostics.Buffer.CAPACITY; count++) {
            buffer.flush(surviving::add);
        }
        assertEquals(StunDiagnostics.Buffer.CAPACITY - StunDiagnostics.Buffer.PER_FLUSH, surviving.size());
        assertTrue(surviving.getFirst().contains("elapsed_ms=5.000"));
    }

    @Test
    void diagnosticsCannotRetainGameObjectsOrAccessPacketsFilesOrScheduling() throws IOException {
        for (String nested : List.of("", "$Trace", "$Buffer", "$Outcome", "$InputHit", "$StartOutcome",
                "$Entry", "$InputEntry", "$StartEntry", "$StateEntry", "$StateTracker")) {
            var model = VanillaHookCompatibilityTest.readClass("com/example/stunlite/StunDiagnostics" + nested);
            for (var entry : model.constantPool()) {
                if (entry instanceof ClassEntry type) {
                    String name = type.asInternalName();
                    assertFalse(name.startsWith("net/minecraft/"), name);
                    assertFalse(name.startsWith("java/nio/file/") || name.startsWith("java/net/"), name);
                    assertFalse(name.startsWith("java/util/concurrent/") || name.equals("java/lang/Thread"), name);
                }
            }
        }
    }

    @Test
    void debugAlreadyOnAtStartupProducesAStateMarkerWithoutAnyAttack() {
        var tracker = new StunDiagnostics.StateTracker();
        var state = tracker.observe(true, true, true, true, true, 0);
        assertNotNull(state);
        assertEquals("[Stun Lite debug] active=true available=true lite_enabled=true attack_ready=true "
                + "double_click=true target_ms=0", state.message());
        for (int tick = 0; tick < 100; tick++) {
            assertNull(tracker.observe(true, true, true, true, true, 0), "Stable state must not spam every tick.");
        }
    }

    @Test
    void debugOffIsSilentUntilEnabledAndDisablingProducesJustOneMarker() {
        var tracker = new StunDiagnostics.StateTracker();
        assertNull(tracker.observe(false, false, false, false, true, 0));
        assertNull(tracker.observe(false, true, true, true, true, 25));
        assertNotNull(tracker.observe(true, true, true, true, true, 25));
        var off = tracker.observe(false, true, true, true, true, 25);
        assertNotNull(off);
        assertTrue(off.message().contains("active=false"));
        assertNull(tracker.observe(false, true, true, true, true, 25));
        assertNull(tracker.observe(false, true, false, false, false, 0));
    }

    @Test
    void stateMarkerDistinguishesDebugFromEnabledOwnershipAndReadiness() {
        var tracker = new StunDiagnostics.StateTracker();
        var unavailable = tracker.observe(true, false, false, false, true, 0);
        assertFalse(unavailable.available());
        assertFalse(unavailable.enabled());
        var waiting = tracker.observe(true, true, true, false, true, 0);
        assertTrue(waiting.enabled());
        assertFalse(waiting.ready());
        assertTrue(tracker.observe(true, true, true, true, true, 0).ready());
        assertFalse(tracker.observe(true, true, true, true, false, 0).doubleClick());
        assertEquals(50, tracker.observe(true, true, true, true, false, 50).targetMillis());
        assertNull(tracker.observe(true, true, true, true, false, 50));
    }

    @Test
    void rawInputWithoutAnEntityRedirectStillProducesAnObservableEntry() {
        for (var hit : StunDiagnostics.InputHit.values()) {
            var buffer = new StunDiagnostics.Buffer();
            buffer.add(new StunDiagnostics.InputEntry(hit));
            var lines = new ArrayList<String>();
            buffer.flush(lines::add);
            assertEquals(List.of("[Stun Lite input] start_attack_head=true hit=" + hit), lines);
        }
    }

    @Test
    void rejectedStartsNeedNoPendingFollowUpToBeLogged() {
        for (var outcome : StunDiagnostics.StartOutcome.values()) {
            var buffer = new StunDiagnostics.Buffer();
            buffer.add(new StunDiagnostics.StartEntry(outcome));
            var lines = new ArrayList<String>();
            buffer.flush(lines::add);
            assertEquals(List.of("[Stun Lite start] outcome=" + outcome), lines);
        }
    }

    @Test
    void mixedDiagnosticEntriesRemainFifoWithinTheSameFlushBudget() {
        var buffer = new StunDiagnostics.Buffer();
        buffer.add(new StunDiagnostics.StateEntry(true, true, true, true, true, 0));
        buffer.add(new StunDiagnostics.InputEntry(StunDiagnostics.InputHit.ENTITY));
        buffer.add(new StunDiagnostics.StartEntry(StunDiagnostics.StartOutcome.STARTED));
        buffer.add(sample(35));
        buffer.add(new StunDiagnostics.InputEntry(StunDiagnostics.InputHit.MISS));
        var lines = new ArrayList<String>();
        buffer.flush(lines::add);
        assertEquals(4, lines.size());
        assertTrue(lines.get(0).startsWith("[Stun Lite debug]"));
        assertTrue(lines.get(1).startsWith("[Stun Lite input]"));
        assertTrue(lines.get(2).startsWith("[Stun Lite start]"));
        assertTrue(lines.get(3).startsWith("[Stun Lite follow-up]"));
        buffer.flush(lines::add);
        assertEquals(5, lines.size());
        assertTrue(lines.getLast().endsWith("hit=MISS"));
    }

    @Test
    void formattingFailureInAnEntryDoesNotDropTheRestOfTheFlush() {
        var buffer = new StunDiagnostics.Buffer();
        buffer.add(() -> { throw new IllegalStateException("format failed"); });
        buffer.add(new StunDiagnostics.InputEntry(StunDiagnostics.InputHit.ENTITY));
        var lines = new ArrayList<String>();
        assertDoesNotThrow(() -> buffer.flush(lines::add));
        assertEquals(1, lines.size());
        assertTrue(lines.getFirst().endsWith("hit=ENTITY"));
    }

    private static StunDiagnostics.Trace sample(int elapsedMillis) {
        var trace = StunDiagnostics.begin(true, 0);
        trace.finish(ATTACK_CALL_RETURNED, elapsedMillis * 1_000_000L);
        return trace;
    }
}
