package com.example.stunlite;

import java.io.IOException;
import java.lang.classfile.constantpool.Utf8Entry;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunDebugHudTest {
    @Test
    void unknownStatusIsExplicitAndDoesNotPretendToConfirmDamage() {
        List<String> lines = StunDebugHud.lines(new StunDebugStatus.State().snapshot(), true, true, true);

        assertEquals(List.of(
                "SL D5 | Lite ON | available ON | ready ON",
                "Hooks H/R: 0/0",
                "Inputs: 0 | none",
                "Start 0: none",
                "Follow-up 0: none",
                "Delay: -- | charge: --",
                "Log INFO: ? | errors: 0/none",
                "Client call only; server damage unknown"), lines);
    }

    @Test
    void genuineZeroDelayAndChargeAreNotDisplayedAsUnknown() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.followUp("sent", 0, 0.0F);

        List<String> lines = StunDebugHud.lines(state.snapshot(), true, true, true);
        assertEquals("Delay: 0.00 ms | charge: 0.000", lines.get(5));
        assertEquals("Follow-up 1: sent", lines.get(4));
        assertEquals("Client call only; server damage unknown", lines.getLast());
    }

    @Test
    void measuredDelayAndChargeUseDocumentedPrecision() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.followUp("sent", 12_345_678, 0.12345F);

        assertEquals("Delay: 12.35 ms | charge: 0.123",
                StunDebugHud.lines(state.snapshot(), true, true, true).get(5));
    }

    @Test
    @ResourceLock("java.util.Locale.default")
    void formattingKeepsDecimalPointsUnderCommaDecimalLocale() {
        Locale previous = Locale.getDefault();
        Locale previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
        Locale previousFormat = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.FRANCE);
            StunDebugStatus.State state = new StunDebugStatus.State();
            state.followUp("sent", 1_250_000, 0.25F);

            assertEquals("Delay: 1.25 ms | charge: 0.250",
                    StunDebugHud.lines(state.snapshot(), true, true, true).get(5));
        } finally {
            Locale.setDefault(previous);
            Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
            Locale.setDefault(Locale.Category.FORMAT, previousFormat);
        }
    }

    @Test
    void nonFiniteChargeIsUnknownWithoutHidingTheMeasuredDelay() {
        for (float charge : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            StunDebugStatus.State state = new StunDebugStatus.State();
            state.followUp("target_lost", 3_500_000, charge);

            assertEquals("Delay: 3.50 ms | charge: --",
                    StunDebugHud.lines(state.snapshot(), true, true, true).get(5));
        }
    }

    @Test
    void absentFollowUpFlagOverridesUnmeasuredNumericFields() {
        StunDebugStatus.Snapshot snapshot = new StunDebugStatus.Snapshot(
                0, 0, 0, 0, 0, "none", "none", "none", false,
                20_000_000, 0.75F, -1, 0, "none");

        assertEquals("Delay: -- | charge: --", StunDebugHud.lines(snapshot, true, true, true).get(5));
    }

    @Test
    void disabledUnavailableAndUnreadyStatesStillProduceAnHonestPanel() {
        StunDebugStatus.Snapshot snapshot = new StunDebugStatus.State().snapshot();
        for (boolean available : new boolean[]{false, true}) {
            for (boolean enabled : new boolean[]{false, true}) {
                for (boolean ready : new boolean[]{false, true}) {
                    List<String> lines = StunDebugHud.lines(snapshot, available, enabled, ready);
                    assertEquals(8, lines.size(), "The observer must remain visible when attack hooks are unavailable.");
                    assertEquals("SL D5 | Lite " + (enabled ? "ON" : "OFF")
                                    + " | available " + (available ? "ON" : "OFF")
                                    + " | ready " + (ready ? "ON" : "OFF"),
                            lines.getFirst());
                    assertEquals("Client call only; server damage unknown", lines.getLast());
                }
            }
        }
    }

    @Test
    void followUpEvidenceRemainsVisibleAfterLaterInputsAndStarts() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.followUp("deadline", 100_000_001, 0.125F);
        state.input("entity");
        state.start("not_blocking");
        state.input("miss");
        state.start("no_target");

        List<String> lines = StunDebugHud.lines(state.snapshot(), true, true, true);
        assertEquals("Inputs: 2 | miss", lines.get(2));
        assertEquals("Start 2: no_target", lines.get(3));
        assertEquals("Follow-up 1: deadline", lines.get(4));
        assertEquals("Delay: 100.00 ms | charge: 0.125", lines.get(5));
    }

    @Test
    void loggerTriStateAndFailuresStayIndependentFromAttackReadiness() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        assertEquals("Log INFO: ? | errors: 0/none",
                StunDebugHud.lines(state.snapshot(), true, true, true).get(6));
        state.loggerInfo(false);
        state.failure("tick_head");
        assertEquals("Log INFO: OFF | errors: 1/tick_head",
                StunDebugHud.lines(state.snapshot(), true, true, true).get(6));
        state.loggerInfo(true);
        state.failure("tick_return");
        assertEquals("Log INFO: ON | errors: 2/tick_return",
                StunDebugHud.lines(state.snapshot(), false, false, false).get(6));
    }

    @Test
    void footerHasBuildMarkerAndIndependentlyReportsEveryHookCounter() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        for (int i = 0; i < 7; i++) {
            state.tickHead();
        }
        for (int i = 0; i < 5; i++) {
            state.tickReturn();
        }
        for (int i = 0; i < 4; i++) {
            state.input("entity");
        }
        for (int i = 0; i < 3; i++) {
            state.start("started");
        }
        for (int i = 0; i < 2; i++) {
            state.followUp("sent", 0, 0.0F);
        }

        List<String> footer = StunDebugHud.footer(state.snapshot());
        assertEquals("SL D5", StunDebugHud.BUILD_MARKER);
        assertEquals(List.of("SL D5 | Tick H/R: 7/5", "Inputs 4 | Starts 3 | Follow-ups 2"), footer);
        assertFalse(footer.stream().anyMatch(line -> line.contains("damage")),
                "The compact footer is hook evidence, not a damage acknowledgement.");
    }

    @Test
    void renderedTextIsAnImmutableSnapshot() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        List<String> lines = StunDebugHud.lines(state.snapshot(), true, true, true);
        List<String> footer = StunDebugHud.footer(state.snapshot());
        state.tickHead();
        state.followUp("sent", 0, 0.0F);

        assertEquals("Hooks H/R: 0/0", lines.get(1));
        assertEquals("Follow-up 0: none", lines.get(4));
        assertEquals("SL D5 | Tick H/R: 0/0", footer.getFirst());
        assertThrows(UnsupportedOperationException.class, () -> lines.add("changed"));
        assertThrows(UnsupportedOperationException.class, () -> footer.add("changed"));
    }

    @Test
    void statusModelBytecodeHasNoGameLoggerIoOrThreadDependencies() throws IOException {
        List<String> forbidden = List.of("net/minecraft/", "org/slf4j/", "org/apache/logging/",
                "java/util/logging/", "java/io/", "java/nio/", "java/net/",
                "java/lang/Thread", "java/util/concurrent/");
        for (String name : List.of("StunDebugStatus", "StunDebugStatus$State", "StunDebugStatus$Snapshot")) {
            for (var entry : VanillaHookCompatibilityTest.readClass("com/example/stunlite/" + name).constantPool()) {
                if (entry instanceof Utf8Entry text) {
                    String value = text.stringValue();
                    assertTrue(forbidden.stream().noneMatch(value::contains),
                            () -> name + " must remain independent of runtime hooks and logging: " + value);
                }
            }
        }
    }
}
