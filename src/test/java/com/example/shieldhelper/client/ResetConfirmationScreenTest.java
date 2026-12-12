package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ResetConfirmationScreenTest {
    @Test
    void resetButtonOpensConfirmationWithoutResettingSettings() throws IOException {
        String buildWidgets = block(source("ShieldHelperConfigScreen.java"), "private void buildWidgets()");

        assertTrue(buildWidgets.contains("Component.translatable(\"shield-helper.config.reset\")"));
        assertTrue(buildWidgets.contains("openResetConfirmation()"));
        assertFalse(buildWidgets.contains(".reset()"));
        assertFalse(buildWidgets.contains("ShieldHelperConfig.save()"));
        assertFalse(buildWidgets.contains("applyToggleKeyFromConfig("));
    }

    @Test
    void onlyExplicitConfirmationResetsPersistsAndAppliesTheToggleKey() throws IOException {
        String confirmation = block(source("ShieldHelperConfigScreen.java"), "private void openResetConfirmation()");
        String confirmedBranch = block(confirmation, "if (confirmed)");

        for (String mutation : new String[] {
                "this.config.reset();",
                "ShieldHelperConfig.save();",
                "ShieldHelperRuntime.applyToggleKeyFromConfig(this.minecraft);"
        }) {
            assertTrue(confirmedBranch.contains(mutation), mutation + " must require confirmation");
            assertEquals(1, occurrences(confirmation, mutation), mutation + " must not run on cancellation");
        }
        assertTrue(confirmedBranch.indexOf("this.config.reset();")
                < confirmedBranch.indexOf("ShieldHelperConfig.save();"));
        assertTrue(confirmedBranch.indexOf("ShieldHelperConfig.save();")
                < confirmedBranch.indexOf("ShieldHelperRuntime.applyToggleKeyFromConfig(this.minecraft);"));
    }

    @Test
    void confirmAndCancelBothReturnToTheSameSettingsPageAndRefreshItsWidgets() throws IOException {
        String confirmation = block(source("ShieldHelperConfigScreen.java"), "private void openResetConfirmation()");
        String callback = block(confirmation, "new ResetConfirmationScreen(confirmed ->");
        String confirmedBranch = block(callback, "if (confirmed)");
        String afterDecision = callback.substring(callback.indexOf(confirmedBranch) + confirmedBranch.length());

        assertFalse(afterDecision.contains("else"));
        assertTrue(afterDecision.contains("this.minecraft.setScreen(this);"));
        assertTrue(afterDecision.indexOf("this.minecraft.setScreen(this);") < afterDecision.indexOf("buildWidgets();"));
        assertFalse(callback.contains("page ="), "Opening confirmation must preserve the selected settings page");
        assertFalse(callback.contains("new ShieldHelperConfigScreen"));
    }

    @Test
    void initializationArmsTheOneSecondDelayAfterButtonsExist() throws IOException {
        String code = source("ResetConfirmationScreen.java");
        String init = block(code, "protected void init()");

        assertTrue(compact(code).contains("CONFIRM_DELAY_TICKS=20;"));
        assertTrue(compact(init).contains("remainingDelayTicks=CONFIRM_DELAY_TICKS;"));
        assertTrue(compact(init).contains("yesButton.active=false;"));
        assertTrue(init.indexOf("super.init();") >= 0);
        assertTrue(init.indexOf("super.init();") < init.indexOf("remainingDelayTicks"));
        assertTrue(init.indexOf("super.init();") < init.indexOf("yesButton.active"));
    }

    @Test
    void onlyTheDestructiveButtonUnlocksAtTheEndOfTheDelay() throws IOException {
        String code = source("ResetConfirmationScreen.java");
        String tick = block(code, "public void tick()");
        String condition = "if (this.remainingDelayTicks > 0 && --this.remainingDelayTicks == 0)";
        String normalizedTick = tick.replace("this.", "");
        String unlockBranch = block(normalizedTick, condition.replace("this.", ""));

        assertTrue(tick.contains("super.tick();"));
        assertTrue(compact(unlockBranch).contains("yesButton.active=true;"));
        assertEquals(1, occurrences(compact(code), "yesButton.active=true;"));
        assertFalse(compact(code).contains("noButton.active=false;"));
        assertFalse(code.contains("setDelay("), "Vanilla setDelay would also block Cancel and Escape");
    }

    @Test
    void cancelHasDefaultFocusAndEscapeRetainsImmediateVanillaCancellation() throws IOException {
        String code = source("ResetConfirmationScreen.java");
        String focus = block(code, "protected void setInitialFocus()");

        assertTrue(code.contains("extends ConfirmScreen"));
        assertTrue(compact(focus).contains("setInitialFocus(noButton);"));
        assertFalse(code.contains("keyPressed("));
        assertFalse(code.contains("shouldCloseOnEsc("));
        assertFalse(code.contains("setDelay("));
        assertTrue(code.contains("Component.translatable(\"gui.cancel\")"));
    }

    @Test
    void confirmationTitleWarningAndDestructiveLabelAreLocalized() throws IOException {
        String code = source("ResetConfirmationScreen.java");
        String language = Files.readString(Path.of(
                "src", "main", "resources", "assets", "shield-helper", "lang", "en_us.json"));
        Matcher translations = Pattern.compile("Component\\.translatable\\(\"([^\"]+)\"\\)").matcher(code);
        Set<String> customKeys = new HashSet<>();

        while (translations.find()) {
            String key = translations.group(1);
            if (key.startsWith("shield-helper.")) {
                customKeys.add(key);
                assertTrue(Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"[^\"]+\"")
                        .matcher(language).find(), "Missing nonempty localization for " + key);
            }
        }
        assertEquals(3, customKeys.size(), "Title, reset warning, and explicit reset label need translations");
        assertFalse(code.contains("Component.literal("));
    }

    private static String source(String fileName) throws IOException {
        String code = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client", fileName));
        return code.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//[^\\r\\n]*", "");
    }

    private static String block(String code, String marker) {
        int markerStart = code.indexOf(marker);
        assertTrue(markerStart >= 0, "Missing source marker: " + marker);
        int start = code.indexOf('{', markerStart);
        assertTrue(start >= 0, "Missing block after: " + marker);
        int depth = 0;
        for (int index = start; index < code.length(); index++) {
            char character = code.charAt(index);
            if (character == '{') {
                depth++;
            } else if (character == '}' && --depth == 0) {
                return code.substring(start, index + 1);
            }
        }
        throw new AssertionError("Unclosed block after: " + marker);
    }

    private static String compact(String code) {
        return code.replace("this.", "").replaceAll("\\s+", "");
    }

    private static int occurrences(String code, String needle) {
        return (code.length() - code.replace(needle, "").length()) / needle.length();
    }
}
