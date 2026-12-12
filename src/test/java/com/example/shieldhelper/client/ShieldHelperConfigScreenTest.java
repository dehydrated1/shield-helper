package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ShieldHelperConfigScreenTest {
    @Test
    void manualHitPriorityIsAvailableOnControlsPageWithoutModeRestrictions() throws IOException {
        String code = configScreenSource();
        String controls = method(code, "private void addControlControls(int x, int y)",
                "private void addDelayControls(int x, int y)");

        assertTrue(controls.contains("prioritizeManualHitsButton = addRenderableWidget"));
        assertTrue(controls.contains("config.prioritizeManualHits = !config.prioritizeManualHits;"));
        assertTrue(controls.contains("shield-helper.config.prioritize_manual_hits.tooltip"));
        assertFalse(code.contains("prioritizeManualHitsButton.active ="));
        assertTrue(code.contains("prioritizeManualHitsButton = null;"));
        assertTrue(code.contains("prioritizeManualHitsButton.setMessage(prioritizeManualHitsText());"));
    }

    @Test
    void allNineGeneralRowsFitBetweenTitleAndDoneAtMinimumGuiHeight() {
        int tabY = ShieldHelperConfigScreen.tabYForHeight(240);
        int titleY = tabY - 20;
        int lastControlBottom = tabY + 18 + 4 + 9 * 18;

        assertTrue(titleY >= 0);
        assertTrue(titleY + 9 < tabY);
        assertTrue(lastControlBottom <= 240 - 28 - 4);
        assertEquals(40, ShieldHelperConfigScreen.tabYForHeight(300));
    }

    @Test
    void stunningButtonAvailabilityFollowsSuperBlatantMode() {
        assertFalse(ShieldHelperConfigScreen.stunningButtonActive(true));
        assertTrue(ShieldHelperConfigScreen.stunningButtonActive(false));
    }

    @Test
    void focusIsDetachedOnlyWhenItsWidgetWasRemoved() {
        Object retained = new Object();
        Object removed = new Object();

        assertFalse(ShieldHelperConfigScreen.detachedFocus(List.of(retained), retained));
        assertTrue(ShieldHelperConfigScreen.detachedFocus(List.of(retained), removed));
        assertFalse(ShieldHelperConfigScreen.detachedFocus(List.of(retained), null));
    }

    @Test
    void rebuildCleanupRunsAfterMouseDispatchCanRefocusTheRemovedButton() throws IOException {
        String code = configScreenSource();
        String mouseClicked = method(code,
                "public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick)",
                "private void clearDetachedFocus()");

        int dispatch = mouseClicked.indexOf("super.mouseClicked(event, doubleClick)");
        int cleanup = mouseClicked.indexOf("clearDetachedFocus()");
        assertTrue(dispatch >= 0 && cleanup > dispatch);

        String buildWidgets = method(code, "private void buildWidgets()", "private void clearWidgetReferences()");
        int clearFocus = buildWidgets.indexOf("clearFocus()");
        int stopDragging = buildWidgets.indexOf("setDragging(false)");
        int clearWidgets = buildWidgets.indexOf("clearWidgets()");
        assertTrue(clearFocus >= 0 && clearFocus < clearWidgets);
        assertTrue(stopDragging >= 0 && stopDragging < clearWidgets);
    }

    @Test
    void screenRemovalPersistsSliderEditsWithoutSavingEachDragStep() throws IOException {
        String code = configScreenSource();
        String onClose = method(code, "public void onClose()", "public void removed()");
        String removed = method(code, "public void removed()", "public boolean mouseClicked");
        String delayApply = method(code, "private static final class DelaySliderButton",
                "private static final class BoundedIntSliderButton");
        String boundedApply = method(code, "private static final class BoundedIntSliderButton",
                "private static final class WebReserveSliderButton");
        String reserveApply = code.substring(code.indexOf("private static final class WebReserveSliderButton"));

        assertFalse(onClose.contains("ShieldHelperConfig.save();"));
        assertTrue(removed.contains("ShieldHelperConfig.save();"));
        assertFalse(delayApply.contains("ShieldHelperConfig.save();"));
        assertFalse(boundedApply.contains("ShieldHelperConfig.save();"));
        assertFalse(reserveApply.contains("ShieldHelperConfig.save();"));
    }

    private static String configScreenSource() throws IOException {
        return Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldHelperConfigScreen.java"
        ));
    }

    private static String method(String code, String startNeedle, String endNeedle) {
        int start = code.indexOf(startNeedle);
        int end = code.indexOf(endNeedle, start);
        assertTrue(start >= 0 && end > start);
        return code.substring(start, end);
    }
}
