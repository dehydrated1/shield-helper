package com.example.stunlite;

import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Read-only display, deliberately independent of the tick and logging hooks. */
public final class StunDebugHud {
    static final String BUILD_MARKER = "SL D5";
    private static StunDebugStatus.Snapshot displayedStatus;
    private static int displayedControls = -1;
    private static List<String> displayedLines = List.of();

    private StunDebugHud() {
    }

    public static void extract(GuiGraphicsExtractor extractor) {
        try {
            Minecraft client = Minecraft.getInstance();
            if (!StunLiteConfig.get().debugSecondHit || client.player == null || client.level == null
                    || client.screen != null || client.options.hideGui) {
                return;
            }
            var lines = currentLines(StunDebugStatus.snapshot(), StunLiteControls.isAvailable(),
                    StunLiteControls.isEnabled(), StunLiteControls.canAttack());
            int width = Math.min(310, extractor.guiWidth() - 12);
            int lineHeight = client.font.lineHeight + 1;
            int count = Math.min(lines.size(), (extractor.guiHeight() - 12) / lineHeight);
            if (width <= 0 || count <= 0) {
                return;
            }
            extractor.nextStratum();
            extractor.fill(3, 3, width + 9, 9 + count * lineHeight, 0xB0000000);
            for (int i = 0; i < count; i++) {
                extractor.text(client.font, client.font.plainSubstrByWidth(lines.get(i), width),
                        6, 6 + i * lineHeight, 0xFFFFFFFF, false);
            }
        } catch (RuntimeException ignored) {
            // A diagnostic overlay must not interrupt game rendering.
            StunDebugStatus.failure("hud");
        }
    }

    private static List<String> currentLines(StunDebugStatus.Snapshot status, boolean available,
                                            boolean enabled, boolean ready) {
        int controls = (available ? 1 : 0) | (enabled ? 2 : 0) | (ready ? 4 : 0);
        // Avoid repeated number formatting when rendering faster than client ticks.
        if (!status.equals(displayedStatus) || controls != displayedControls) {
            displayedLines = lines(status, available, enabled, ready);
            displayedStatus = status;
            displayedControls = controls;
        }
        return displayedLines;
    }

    static List<String> lines(StunDebugStatus.Snapshot status, boolean available,
                              boolean enabled, boolean ready) {
        String delay = status.hasFollowUp()
                ? String.format(Locale.ROOT, "%.2f ms", status.elapsedNanos() / 1_000_000.0D) : "--";
        String charge = status.hasFollowUp() && Float.isFinite(status.charge())
                ? String.format(Locale.ROOT, "%.3f", status.charge()) : "--";
        String log = switch (status.logInfoEnabled()) {
            case 0 -> "OFF";
            case 1 -> "ON";
            default -> "?";
        };
        return List.of(
                BUILD_MARKER + " | Lite " + onOff(enabled) + " | available " + onOff(available)
                        + " | ready " + onOff(ready),
                "Hooks H/R: " + status.tickHeads() + "/" + status.tickReturns(),
                "Inputs: " + status.inputs() + " | " + status.lastInput(),
                "Start " + status.starts() + ": " + status.lastStart(),
                "Follow-up " + status.followUps() + ": " + status.lastFollowUp(),
                "Delay: " + delay + " | charge: " + charge,
                "Log INFO: " + log + " | errors: " + status.failures() + "/" + status.lastFailure(),
                "Client call only; server damage unknown");
    }

    static List<String> footer(StunDebugStatus.Snapshot status) {
        return List.of(BUILD_MARKER + " | Tick H/R: " + status.tickHeads() + "/" + status.tickReturns(),
                "Inputs " + status.inputs() + " | Starts " + status.starts()
                        + " | Follow-ups " + status.followUps());
    }

    private static String onOff(boolean value) {
        return value ? "ON" : "OFF";
    }
}
