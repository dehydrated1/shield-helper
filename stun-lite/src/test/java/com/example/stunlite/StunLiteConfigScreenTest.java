package com.example.stunlite;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.lang.classfile.ClassModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.MethodHandleEntry;
import java.lang.classfile.constantpool.StringEntry;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.Style;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunLiteConfigScreenTest {
    private static final String SCREEN = "com/example/stunlite/StunLiteConfigScreen";
    private static final String SLIDER = SCREEN + "$TimingSlider";
    private static final String CONFIG = "com/example/stunlite/StunLiteConfig";
    private static final String CONTROLS = "com/example/stunlite/StunLiteControls";

    @Test
    void everyWholeTickRoundTripsWithoutChangingItsValue() {
        for (int ticks = 0; ticks <= StunLiteConfig.MAX_SWAP_BACK_DELAY_TICKS; ticks++) {
            double slider = StunLiteConfigScreen.swapBackSliderFromTicks(ticks);
            assertEquals(ticks / 4.0D, slider);
            assertEquals(ticks, StunLiteConfigScreen.swapBackTicksFromSlider(slider));
        }
    }

    @Test
    void sliderRoundsToTheClosestWholeTickAtEachBoundary() {
        assertEquals(0, StunLiteConfigScreen.swapBackTicksFromSlider(0.124999D));
        assertEquals(1, StunLiteConfigScreen.swapBackTicksFromSlider(0.125D));
        assertEquals(1, StunLiteConfigScreen.swapBackTicksFromSlider(0.374999D));
        assertEquals(2, StunLiteConfigScreen.swapBackTicksFromSlider(0.375D));
        assertEquals(2, StunLiteConfigScreen.swapBackTicksFromSlider(0.624999D));
        assertEquals(3, StunLiteConfigScreen.swapBackTicksFromSlider(0.625D));
        assertEquals(3, StunLiteConfigScreen.swapBackTicksFromSlider(0.874999D));
        assertEquals(4, StunLiteConfigScreen.swapBackTicksFromSlider(0.875D));
    }

    @Test
    void sliderClampsFiniteExtremesAndRejectsNonFiniteInput() {
        assertEquals(0, StunLiteConfigScreen.swapBackTicksFromSlider(-Double.MAX_VALUE));
        assertEquals(4, StunLiteConfigScreen.swapBackTicksFromSlider(Double.MAX_VALUE));
        assertEquals(0, StunLiteConfigScreen.swapBackTicksFromSlider(Double.NaN));
        assertEquals(0, StunLiteConfigScreen.swapBackTicksFromSlider(Double.NEGATIVE_INFINITY));
        assertEquals(0, StunLiteConfigScreen.swapBackTicksFromSlider(Double.POSITIVE_INFINITY));
        assertEquals(0.0D, StunLiteConfigScreen.swapBackSliderFromTicks(Integer.MIN_VALUE));
        assertEquals(1.0D, StunLiteConfigScreen.swapBackSliderFromTicks(Integer.MAX_VALUE));
    }

    @Test
    void everyTargetMillisecondRoundTripsWithoutChangingItsValue() {
        for (int millis = 0; millis <= StunLiteConfig.MAX_SECOND_HIT_DELAY_MILLIS; millis++) {
            double slider = StunLiteConfigScreen.secondHitSliderFromMillis(millis);
            assertEquals(millis / 50.0D, slider);
            assertEquals(millis, StunLiteConfigScreen.secondHitMillisFromSlider(slider));
        }
    }

    @Test
    void targetSliderRoundsToTheClosestMillisecondAtEveryBoundary() {
        for (int millis = 0; millis < StunLiteConfig.MAX_SECOND_HIT_DELAY_MILLIS; millis++) {
            double boundary = (millis + 0.5D) / 50.0D;
            assertEquals(millis, StunLiteConfigScreen.secondHitMillisFromSlider(boundary - 0.000001D));
            assertEquals(millis + 1, StunLiteConfigScreen.secondHitMillisFromSlider(boundary + 0.000001D));
        }
    }

    @Test
    void targetSliderClampsFiniteExtremesAndRejectsNonFiniteInput() {
        assertEquals(0, StunLiteConfigScreen.secondHitMillisFromSlider(-Double.MAX_VALUE));
        assertEquals(50, StunLiteConfigScreen.secondHitMillisFromSlider(Double.MAX_VALUE));
        assertEquals(0, StunLiteConfigScreen.secondHitMillisFromSlider(Double.NaN));
        assertEquals(0, StunLiteConfigScreen.secondHitMillisFromSlider(Double.NEGATIVE_INFINITY));
        assertEquals(0, StunLiteConfigScreen.secondHitMillisFromSlider(Double.POSITIVE_INFINITY));
        assertEquals(0.0D, StunLiteConfigScreen.secondHitSliderFromMillis(Integer.MIN_VALUE));
        assertEquals(1.0D, StunLiteConfigScreen.secondHitSliderFromMillis(Integer.MAX_VALUE));
    }

    @Test
    void allFiveRowsAndBothFooterLinesFitAtTheVanillaMinimumHeight() {
        for (int height : new int[]{240, 300, 360, 480, 1080}) {
            int top = StunLiteConfigScreen.controlsTopForHeight(height);
            int titleTop = top - 46;
            int statusTop = top - 28;
            assertTrue(titleTop >= 0);
            assertTrue(titleTop + 9 < statusTop);
            assertTrue(statusTop + 3 * 9 < top, "Three status lines must not touch Enabled");
            for (int row = 0; row < 4; row++) {
                assertTrue(top + row * 24 + 20 < top + (row + 1) * 24);
            }
            int lastButtonBottom = top + 4 * 24 + 20;
            int timingTop = top + 5 * 24 + 2;
            int keyTop = top + 5 * 24 + 14;
            assertTrue(lastButtonBottom < timingTop);
            assertTrue(timingTop + 9 < keyTop);
            assertTrue(keyTop + 9 < height - 28, "Footer must not overlap Done at " + height);
            assertTrue(height - 28 + 20 <= height);
        }
    }

    @Test
    void englishFooterFits320WideAndLongCompatibilityStatusDoesNotReachEnabled() throws IOException {
        JsonObject lang = language();
        // Six pixels conservatively bounds ordinary unbolded ASCII glyph
        // advances in vanilla's default font; non-ASCII gets a wider allowance.
        StringSplitter splitter = new StringSplitter((codePoint, style) ->
                codePoint == '@' || codePoint == '~' ? 7.0F : codePoint < 128 ? 6.0F : 9.0F);
        for (String key : List.of("stun-lite.config.timing", "stun-lite.config.swap_back_timing",
                "stun-lite.config.save_failed")) {
            assertTrue(splitter.stringWidth(lang.get(key).getAsString()) <= 320 - 24, key);
        }
        for (var entry : lang.entrySet()) {
            if (entry.getKey().startsWith("stun-lite.message.")) {
                int lines = splitter.splitLines(entry.getValue().getAsString(), 320 - 24, Style.EMPTY).size();
                assertTrue(lines <= 3, "Status would overlap Enabled: " + entry.getKey());
                assertTrue(-28 + lines * 9 < 0, entry.getKey());
            }
        }
        for (int ticks = 1; ticks <= StunLiteConfig.MAX_SWAP_BACK_DELAY_TICKS; ticks++) {
            String key = ticks == 1 ? "stun-lite.config.swap_back_delay.one_tick"
                    : "stun-lite.config.swap_back_delay";
            String label = lang.get(key).getAsString().formatted(ticks, ticks * 50);
            assertTrue(splitter.stringWidth(label) <= 240 - 16,
                    "Swap-back label must fit inside its slider: " + label);
        }
        String fastest = lang.get("stun-lite.config.swap_back_delay.fastest").getAsString();
        assertTrue(fastest.contains("next tick"), "Zero must not promise a same-tick restoration.");
        assertTrue(splitter.stringWidth(fastest) <= 240 - 16);
        for (int millis = 0; millis <= StunLiteConfig.MAX_SECOND_HIT_DELAY_MILLIS; millis++) {
            String label = lang.get("stun-lite.config.second_hit_delay").getAsString().formatted(millis);
            assertTrue(splitter.stringWidth(label) <= 240 - 16,
                    "Second-hit target label must fit inside its slider: " + label);
        }
    }

    @Test
    void targetTranslationExplainsTheBestEffortFloorAndHardDeadline() throws IOException {
        JsonObject lang = language();
        assertEquals("2nd Hit Target: %s ms", lang.get("stun-lite.config.second_hit_delay").getAsString());
        String tooltip = lang.get("stun-lite.config.second_hit_delay.tooltip").getAsString();
        assertTrue(tooltip.contains("Minimum wait"));
        assertTrue(tooltip.contains("0–50 ms"));
        assertTrue(tooltip.contains("start of the next tick"));
        assertTrue(tooltip.contains("Queued manual actions take priority"));
        assertTrue(tooltip.contains("50 through 100 ms"));
        assertTrue(tooltip.contains("swap-back timing"));
        assertEquals("Follow-up expires after 100 ms.", lang.get("stun-lite.config.timing").getAsString());
        assertEquals("Swap-back only; no second hit.", lang.get("stun-lite.config.swap_back_timing").getAsString());
    }

    @Test
    void messagesAndHitDebugLabelsFitTheSharedRowAtMinimumWidth() throws IOException {
        JsonObject lang = language();
        StringSplitter splitter = new StringSplitter((codePoint, style) -> 6.0F);
        // At vanilla's minimum 320-pixel GUI width, the 240-pixel row has two
        // 118-pixel buttons separated by four pixels, without adding a sixth row.
        int controlWidth = Math.min(240, Math.max(120, 320 - 32));
        int leftWidth = (controlWidth - 4) / 2;
        int rightWidth = controlWidth - leftWidth - 4;
        assertEquals(118, leftWidth);
        assertEquals(118, rightWidth);
        assertEquals(controlWidth, leftWidth + 4 + rightWidth);
        assertEquals("Messages: %s", lang.get("stun-lite.config.notifications").getAsString());
        assertEquals("Hit Debug: %s", lang.get("stun-lite.config.debug_second_hit").getAsString());
        for (String key : List.of("stun-lite.config.notifications", "stun-lite.config.debug_second_hit")) {
            for (String state : List.of("ON", "OFF")) {
                String label = lang.get(key).getAsString().formatted(state);
                assertTrue(splitter.stringWidth(label) <= Math.min(leftWidth, rightWidth) - 16, label);
            }
        }
    }

    @Test
    void debugTooltipExplainsLocalOnlyTemporaryDiagnosticsWithoutPromisingDamage() throws IOException {
        String tooltip = language().get("stun-lite.config.debug_second_hit.tooltip").getAsString();
        assertTrue(tooltip.contains("top-left debug panel"));
        assertTrue(tooltip.contains("latest.log"));
        assertTrue(tooltip.contains("attack/skip reason"));
        assertTrue(tooltip.contains("elapsed ms"));
        assertTrue(tooltip.contains("client charge"));
        assertTrue(tooltip.contains("cannot confirm server damage"));
        assertTrue(tooltip.contains("No timing changes or extra attacks"));
        assertTrue(tooltip.contains("Turn off after testing"));
        assertTrue(tooltip.contains("Close menus"));
        assertTrue(tooltip.contains("F1"));
        assertTrue(tooltip.contains("Settings also show tick counters"));
        assertTrue(readsField(instructions(method(SCREEN, "updateLabels")), CONFIG, "debugSecondHit"));
    }

    @Test
    void everyCompiledGuiAndControlsTranslationHasAnEnglishEntry() throws IOException {
        JsonObject lang = language();
        Set<String> referenced = new HashSet<>();
        for (String owner : List.of(SCREEN, SLIDER, CONTROLS)) {
            for (var entry : model(owner).constantPool()) {
                if (entry instanceof StringEntry text
                        && (text.stringValue().startsWith("stun-lite.config.")
                        || text.stringValue().startsWith("stun-lite.message.")
                        || text.stringValue().startsWith("key.stun-lite."))) {
                    referenced.add(text.stringValue());
                    assertTrue(lang.has(text.stringValue()), "Missing translation: " + text.stringValue());
                    assertFalse(lang.get(text.stringValue()).getAsString().isBlank());
                }
            }
        }
        assertTrue(referenced.contains("stun-lite.config.swap_back_delay.tooltip"));
        assertTrue(referenced.contains("stun-lite.config.second_hit_delay.tooltip"));
        assertTrue(referenced.contains("stun-lite.config.debug_second_hit.tooltip"));
        assertTrue(referenced.contains("key.stun-lite.settings"));
    }

    @Test
    void guiOnlyQueuesEnableChangesAndPersistsItsFivePlainSettings() throws IOException {
        Set<String> writtenFields = new HashSet<>();
        boolean requestedEnabled = false;
        boolean sliderSaveCallback = false;
        for (String owner : List.of(SCREEN, SLIDER)) {
            for (MethodModel method : model(owner).methods()) {
                List<Instruction> code = instructions(method);
                requestedEnabled |= invokes(code, CONTROLS, "requestEnabled");
                boolean writesSetting = false;
                for (Instruction instruction : code) {
                    if (instruction instanceof FieldInstruction field && field.opcode() == Opcode.PUTFIELD
                            && field.owner().asInternalName().equals(CONFIG)) {
                        writtenFields.add(field.name().stringValue());
                        writesSetting = true;
                    }
                }
                if (writesSetting) {
                    assertTrue(invokes(code, CONFIG, "save") || invokes(code, "java/lang/Runnable", "run"),
                            "Edited settings must persist: " + method.methodName());
                }
                sliderSaveCallback |= method.methodType().equalsString("()V") && invokes(code, CONFIG, "save");
                assertFalse(invokes(code, CONTROLS, "tick"));
                assertFalse(invokes(code, "com/example/stunlite/StunLiteOwnership", "setEnabled"));
                assertFalse(invokes(code, "java/util/function/Predicate", "test"));
            }
        }
        assertEquals(Set.of("doubleClick", "statusNotifications", "debugSecondHit",
                "swapBackDelayTicks", "secondHitDelayMillis"), writtenFields);
        assertTrue(requestedEnabled, "Enabled must use the queued dispatcher API");
        assertTrue(sliderSaveCallback, "The slider's Runnable must persist settings");
    }

    @Test
    void oneTimingSliderRefreshesItsModeAndTooltipWithoutRebuildingOrSaving() throws IOException {
        List<Instruction> init = instructions(method(SCREEN, "init"));
        assertEquals(1L, init.stream().filter(instruction -> instruction instanceof NewObjectInstruction creation
                && creation.className().asInternalName().equals(SLIDER)).count());
        List<Instruction> labels = instructions(method(SCREEN, "updateLabels"));
        assertTrue(invokes(labels, SLIDER, "refreshMode"));
        assertFalse(invokes(labels, SCREEN, "init"), "Toggling modes must retain widget focus.");
        assertFalse(labels.stream().anyMatch(NewObjectInstruction.class::isInstance));

        List<Instruction> refresh = instructions(method(SLIDER, "refreshMode"));
        assertTrue(readsField(refresh, CONFIG, "doubleClick"));
        assertTrue(readsField(refresh, CONFIG, "secondHitDelayMillis"));
        assertTrue(readsField(refresh, CONFIG, "swapBackDelayTicks"));
        assertTrue(readsField(refresh, SLIDER, "doubleClickMode"));
        assertTrue(invokes(refresh, SCREEN, "secondHitSliderFromMillis"));
        assertTrue(invokes(refresh, SCREEN, "swapBackSliderFromTicks"));
        assertTrue(refresh.stream().anyMatch(instruction -> instruction instanceof InvokeInstruction call
                && call.name().equalsString("setTooltip")), "Changing modes must refresh the tooltip.");
        assertTrue(invokes(refresh, SLIDER, "updateMessage"));
        assertFalse(invokes(refresh, CONFIG, "save"));
        assertFalse(invokes(refresh, "java/lang/Runnable", "run"));
        assertFalse(refresh.stream().anyMatch(instruction -> instruction instanceof FieldInstruction field
                && field.opcode() == Opcode.PUTFIELD && field.owner().asInternalName().equals(CONFIG)),
                "Refreshing a mode must preserve both independently saved choices.");
    }

    @Test
    void timingValueAndKeyboardBindingsUseTheModeSnapshotAndOneUnitSteps() throws IOException {
        for (String name : List.of("updateMessage", "applyValue", "keyPressed", "setDelay")) {
            List<Instruction> code = instructions(method(SLIDER, name));
            assertTrue(readsField(code, SLIDER, "doubleClickMode"), name);
            assertFalse(readsField(code, CONFIG, "doubleClick"), "Use the mode displayed by the widget: " + name);
        }
        List<Instruction> apply = instructions(method(SLIDER, "applyValue"));
        assertTrue(invokes(apply, SCREEN, "secondHitMillisFromSlider"));
        assertTrue(invokes(apply, SCREEN, "swapBackTicksFromSlider"));
        assertTrue(invokes(apply, SLIDER, "setDelay"));

        List<Instruction> keys = instructions(method(SLIDER, "keyPressed"));
        assertTrue(readsField(keys, CONFIG, "secondHitDelayMillis"));
        assertTrue(readsField(keys, CONFIG, "swapBackDelayTicks"));
        assertTrue(keys.stream().anyMatch(instruction -> instruction.opcode() == Opcode.ICONST_M1));
        assertTrue(keys.stream().anyMatch(instruction -> instruction.opcode() == Opcode.ICONST_1));
        assertTrue(keys.stream().anyMatch(instruction -> instruction.opcode() == Opcode.IADD));
        assertFalse(keys.stream().anyMatch(instruction -> instruction.opcode() == Opcode.IMUL));

        List<Instruction> set = instructions(method(SLIDER, "setDelay"));
        assertTrue(readsField(set, CONFIG, "secondHitDelayMillis"));
        assertTrue(readsField(set, CONFIG, "swapBackDelayTicks"));
        assertTrue(invokes(set, SCREEN, "secondHitSliderFromMillis"));
        assertTrue(invokes(set, SCREEN, "swapBackSliderFromTicks"));
    }

    @Test
    void footerDescribesTheSelectedModeInsteadOfTheInactiveSavedTickHold() throws IOException {
        List<Instruction> render = instructions(method(SCREEN, "extractRenderState"));
        assertTrue(readsField(render, CONFIG, "doubleClick"));
        assertFalse(readsField(render, CONFIG, "swapBackDelayTicks"));
    }

    @Test
    void debugFooterReadsIndependentStatusWithoutDependingOnTheHudHookOrLogger() throws IOException {
        List<Instruction> render = instructions(method(SCREEN, "extractRenderState"));
        assertTrue(readsField(render, CONFIG, "debugSecondHit"));
        assertTrue(readsField(render, SCREEN, "saveFailed"), "Save failures must still be visible");
        assertTrue(invokes(render, "com/example/stunlite/StunDebugStatus", "snapshot"));
        assertTrue(invokes(render, "com/example/stunlite/StunDebugHud", "footer"));
        assertFalse(invokes(render, "com/example/stunlite/StunDebugHud", "extract"));
        assertFalse(invokes(render, "com/example/stunlite/StunDiagnostics", "flush"));
        assertTrue(invokes(render, "net/minecraft/client/gui/Font", "plainSubstrByWidth"));
    }

    @Test
    void screenPollsGlobalSaveFailuresAndKeepsSinglePlayerTicksRunning() throws IOException {
        assertTrue(invokes(instructions(method(SCREEN, "tick")), CONFIG, "lastSaveSucceeded"));
        List<Instruction> pause = instructions(method(SCREEN, "isPauseScreen"));
        assertEquals(List.of(Opcode.ICONST_0, Opcode.IRETURN), pause.stream().map(Instruction::opcode).toList());
        List<Instruction> close = instructions(method(SCREEN, "onClose"));
        assertTrue(invokes(close, "net/minecraft/client/Minecraft", "setScreen"));
        assertTrue(close.stream().anyMatch(instruction -> instruction instanceof FieldInstruction field
                && field.owner().asInternalName().equals(SCREEN) && field.name().equalsString("parent")));
    }

    @Test
    void keybindButtonOpensVanillaControlsAndThereIsNoResetAction() throws IOException {
        ClassModel screen = model(SCREEN);
        assertTrue(screen.methods().stream().flatMap(method -> instructions(method).stream())
                .anyMatch(instruction -> instruction instanceof NewObjectInstruction creation
                        && creation.className().asInternalName()
                        .equals("net/minecraft/client/gui/screens/options/controls/ControlsScreen")));
        for (var entry : screen.constantPool()) {
            if (entry instanceof StringEntry text) {
                assertFalse(text.stringValue().contains(".reset"), "No accidental reset control belongs in Lite");
            }
        }
        assertTrue(invokes(instructions(method(SLIDER, "keyPressed")),
                "net/minecraft/client/input/KeyEvent", "isLeft"));
        assertTrue(invokes(instructions(method(SLIDER, "keyPressed")),
                "net/minecraft/client/input/KeyEvent", "isRight"));
        assertTrue(invokes(instructions(method(SLIDER, "keyPressed")), SLIDER, "setDelay"));
    }

    @Test
    void optionalModMenuAdapterCreatesThisScreenWithoutLeakingItsDependency() throws IOException {
        ClassModel adapter = model("com/example/stunlite/StunLiteModMenu");
        assertTrue(adapter.interfaces().stream()
                .anyMatch(type -> type.asInternalName().equals("com/terraformersmc/modmenu/api/ModMenuApi")));
        boolean screenConstructor = false;
        for (var entry : adapter.constantPool()) {
            if (entry instanceof MethodHandleEntry handle) {
                screenConstructor |= handle.reference().owner().asInternalName().equals(SCREEN)
                        && handle.reference().name().equalsString("<init>");
            }
        }
        assertTrue(screenConstructor, "Mod Menu's factory must create the Lite settings screen");
        for (String owner : List.of(SCREEN, SLIDER, CONTROLS)) {
            for (var entry : model(owner).constantPool()) {
                if (entry instanceof ClassEntry type) {
                    assertFalse(type.asInternalName().startsWith("com/terraformersmc/"),
                            "Standalone settings must work without Mod Menu");
                }
            }
        }
    }

    private static ClassModel model(String owner) throws IOException {
        return VanillaHookCompatibilityTest.readClass(owner);
    }

    private static MethodModel method(String owner, String name) throws IOException {
        return model(owner).methods().stream().filter(method -> method.methodName().equalsString(name))
                .findFirst().orElseThrow(() -> new AssertionError("Missing method: " + owner + "." + name));
    }

    private static List<Instruction> instructions(MethodModel method) {
        return method.code().stream().flatMap(code -> code.elementStream())
                .filter(Instruction.class::isInstance).map(Instruction.class::cast).toList();
    }

    private static boolean invokes(List<Instruction> code, String owner, String name) {
        return code.stream().anyMatch(instruction -> instruction instanceof InvokeInstruction call
                && call.owner().asInternalName().equals(owner) && call.name().equalsString(name));
    }

    private static boolean readsField(List<Instruction> code, String owner, String name) {
        return code.stream().anyMatch(instruction -> instruction instanceof FieldInstruction field
                && field.opcode() == Opcode.GETFIELD && field.owner().asInternalName().equals(owner)
                && field.name().equalsString(name));
    }

    private static JsonObject language() throws IOException {
        try (var input = StunLiteConfigScreenTest.class.getResourceAsStream("/assets/stun-lite/lang/en_us.json")) {
            assertNotNull(input);
            return JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
