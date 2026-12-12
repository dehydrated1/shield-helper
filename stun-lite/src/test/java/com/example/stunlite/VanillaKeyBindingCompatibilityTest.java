package com.example.stunlite;

import com.example.stunlite.mixin.OptionsKeyMixin;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.CodeElement;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.constant.ConstantDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VanillaKeyBindingCompatibilityTest {
    private static final String OPTIONS = "net/minecraft/client/Options";
    private static final String KEY_MAPPING = "net/minecraft/client/KeyMapping";

    @Test
    void vanillaConstructsTheKeyArrayBeforeItsSingleInitialLoad() throws IOException {
        List<Instruction> constructor = instructions(method(OPTIONS, "<init>", "(Lnet/minecraft/client/Minecraft;Ljava/io/File;)V"));
        assertEquals(1, calls(constructor, OPTIONS, "load", "()V"));
        int keysReady = -1;
        int load = -1;
        for (int index = 0; index < constructor.size(); index++) {
            if (constructor.get(index) instanceof FieldInstruction field && field.opcode() == Opcode.PUTFIELD
                    && field.owner().asInternalName().equals(OPTIONS) && field.name().equalsString("keyMappings")) {
                keysReady = index;
            }
            if (constructor.get(index) instanceof InvokeInstruction call && isCall(call, OPTIONS, "load", "()V")) {
                load = index;
            }
        }
        assertTrue(keysReady >= 0 && keysReady < load,
                "A mod key must be appended after vanilla keys exist but before persisted bindings load.");
    }

    @Test
    void optionsMixinRegistersAtLoadHeadBeforeSavedKeysAreRead() throws IOException {
        var mixin = VanillaHookCompatibilityTest.readClass("com/example/stunlite/mixin/OptionsKeyMixin");
        int registrationHooks = 0;
        for (MethodModel method : mixin.methods()) {
            for (var attribute : method.attributes()) {
                if (!(attribute instanceof RuntimeVisibleAnnotationsAttribute annotations)) {
                    continue;
                }
                for (Annotation annotation : annotations.annotations()) {
                    if (!annotation.className().equalsString("Lorg/spongepowered/asm/mixin/injection/Inject;")) {
                        continue;
                    }
                    var methods = assertInstanceOf(AnnotationValue.OfArray.class, value(annotation, "method"));
                    assertTrue(methods.values().stream().anyMatch(entry -> entry instanceof AnnotationValue.OfString text
                            && (text.stringValue().equals("load") || text.stringValue().equals("load()V"))));
                    var ats = assertInstanceOf(AnnotationValue.OfArray.class, value(annotation, "at"));
                    for (var entry : ats.values()) {
                        Annotation at = assertInstanceOf(AnnotationValue.OfAnnotation.class, entry).annotation();
                        assertEquals("HEAD", assertInstanceOf(AnnotationValue.OfString.class, value(at, "value")).stringValue());
                        for (var option : at.elements()) {
                            if (option.name().equalsString("shift")) {
                                String shift = assertInstanceOf(AnnotationValue.OfEnum.class, option.value()).constantName().stringValue();
                                assertEquals("NONE", shift,
                                        "Registering after load would lose the saved rebind.");
                            }
                        }
                        registrationHooks++;
                    }
                }
            }
        }
        assertEquals(1, registrationHooks);
    }

    @Test
    void loadingAndSavingBothProcessTheCurrentKeyMappings() throws IOException {
        String descriptor = "(Lnet/minecraft/client/Options$FieldAccess;)V";
        assertEquals(1, calls(instructions(method(OPTIONS, "load", "()V")), OPTIONS, "processOptions", descriptor));
        assertEquals(1, calls(instructions(method(OPTIONS, "save", "()V")), OPTIONS, "processOptions", descriptor));
        List<Instruction> persistence = instructions(method(OPTIONS, "processOptions", descriptor));
        assertTrue(persistence.stream().anyMatch(instruction -> instruction instanceof FieldInstruction field
                && field.opcode() == Opcode.GETFIELD && field.owner().asInternalName().equals(OPTIONS)
                && field.name().equalsString("keyMappings")
                && field.type().equalsString("[Lnet/minecraft/client/KeyMapping;")));
        assertEquals(1, calls(persistence, KEY_MAPPING, "getName", "()Ljava/lang/String;"));
        assertEquals(1, calls(persistence, KEY_MAPPING, "saveString", "()Ljava/lang/String;"));
        assertEquals(1, calls(persistence, KEY_MAPPING, "setKey", "(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V"));
    }

    @Test
    void persistenceLoopsOverTheKeyArrayIncludingAppendedKeys() throws IOException {
        List<CodeElement> elements = method(OPTIONS, "processOptions", "(Lnet/minecraft/client/Options$FieldAccess;)V")
                .code().orElseThrow().elementList();
        Map<Label, Integer> labels = new HashMap<>();
        for (int index = 0; index < elements.size(); index++) {
            if (elements.get(index) instanceof LabelTarget label) {
                labels.put(label.label(), index);
            }
        }
        int arrayRead = -1;
        int keyRead = -1;
        int keyWrite = -1;
        boolean loopsOverKeys = false;
        for (int index = 0; index < elements.size(); index++) {
            CodeElement element = elements.get(index);
            if (element instanceof FieldInstruction field && field.opcode() == Opcode.GETFIELD
                    && field.owner().asInternalName().equals(OPTIONS) && field.name().equalsString("keyMappings")) {
                arrayRead = index;
            }
            if (element instanceof InvokeInstruction call && isCall(call, KEY_MAPPING, "saveString", "()Ljava/lang/String;")) {
                keyRead = index;
            }
            if (element instanceof InvokeInstruction call
                    && isCall(call, KEY_MAPPING, "setKey", "(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V")) {
                keyWrite = index;
            }
            if (element instanceof BranchInstruction branch && branch.opcode() == Opcode.GOTO) {
                int target = labels.get(branch.target());
                if (arrayRead >= 0 && arrayRead < target && target < keyRead && keyRead < keyWrite && keyWrite < index) {
                    loopsOverKeys = true;
                }
            }
        }
        assertTrue(loopsOverKeys, "The appended key must participate in vanilla's load/save iteration.");
    }

    @Test
    void registrationKeepsTheToggleOnJAndSettingsUnboundByDefault() throws IOException {
        List<Instruction> registration = instructions(method("com/example/stunlite/StunLiteControls",
                "register", "()Lnet/minecraft/client/KeyMapping;"));
        List<ConstantDesc> constructorConstants = new ArrayList<>();
        Map<String, Integer> defaults = new HashMap<>();
        for (Instruction instruction : registration) {
            if (instruction instanceof ConstantInstruction constant) {
                constructorConstants.add(constant.constantValue());
            }
            if (instruction instanceof InvokeInstruction call && call.owner().asInternalName().equals(KEY_MAPPING)
                    && call.name().equalsString("<init>")) {
                String name = constructorConstants.stream().filter(String.class::isInstance)
                        .map(String.class::cast).findFirst().orElseThrow();
                int key = constructorConstants.stream().filter(Integer.class::isInstance)
                        .map(Integer.class::cast).findFirst().orElseThrow();
                defaults.put(name, key);
                constructorConstants.clear();
            }
        }
        assertEquals(Map.of("key.stun-lite.toggle", 74, "key.stun-lite.settings", -1), defaults);
    }

    @Test
    void loadHookAppendsBothBindingsOnceAndPreservesOtherKeysAndRebinds() throws Exception {
        KeyMapping toggle = new KeyMapping("key.stun-lite-test.toggle", InputConstants.Type.KEYSYM,
                74, KeyMapping.Category.GAMEPLAY);
        KeyMapping settings = new KeyMapping("key.stun-lite-test.settings", InputConstants.Type.KEYSYM,
                -1, KeyMapping.Category.GAMEPLAY);
        KeyMapping unrelated = new KeyMapping("key.stun-lite-test.other", InputConstants.Type.KEYSYM,
                75, KeyMapping.Category.GAMEPLAY);
        toggle.setKey(InputConstants.Type.KEYSYM.getOrCreate(76));
        var toggleField = StunLiteControls.class.getDeclaredField("toggleKey");
        var settingsField = StunLiteControls.class.getDeclaredField("settingsKey");
        toggleField.setAccessible(true);
        settingsField.setAccessible(true);
        Object previousToggle = toggleField.get(null);
        Object previousSettings = settingsField.get(null);
        try {
            // Supplying already-created keys bypasses register's one-time Loader
            // lookup, while exercising the actual Options hook's array behavior.
            toggleField.set(null, toggle);
            settingsField.set(null, settings);
            OptionsKeyMixin options = new OptionsKeyMixin() {};
            options.keyMappings = new KeyMapping[]{unrelated};
            var hook = OptionsKeyMixin.class.getDeclaredMethod("stunlite$registerToggle", CallbackInfo.class);
            hook.setAccessible(true);
            hook.invoke(options, new CallbackInfo("load", false));
            assertArrayEquals(new KeyMapping[]{unrelated, toggle, settings}, options.keyMappings);
            hook.invoke(options, new CallbackInfo("load", false));
            assertArrayEquals(new KeyMapping[]{unrelated, toggle, settings}, options.keyMappings);
            assertEquals("key.keyboard.l", toggle.saveString());
            assertTrue(settings.isUnbound());
        } finally {
            toggleField.set(null, previousToggle);
            settingsField.set(null, previousSettings);
        }
    }

    private static AnnotationValue value(Annotation annotation, String name) {
        return annotation.elements().stream().filter(element -> element.name().equalsString(name)).findFirst().orElseThrow().value();
    }

    private static MethodModel method(String owner, String name, String descriptor) throws IOException {
        return VanillaHookCompatibilityTest.readClass(owner).methods().stream()
                .filter(method -> method.methodName().equalsString(name) && method.methodType().equalsString(descriptor))
                .findFirst().orElseThrow();
    }

    private static List<Instruction> instructions(MethodModel method) {
        return method.code().orElseThrow().elementStream().filter(Instruction.class::isInstance).map(Instruction.class::cast).toList();
    }

    private static boolean isCall(InvokeInstruction call, String owner, String name, String descriptor) {
        return call.owner().asInternalName().equals(owner) && call.name().equalsString(name) && call.type().equalsString(descriptor);
    }

    private static long calls(List<Instruction> instructions, String owner, String name, String descriptor) {
        return instructions.stream().filter(InvokeInstruction.class::isInstance).map(InvokeInstruction.class::cast)
                .filter(call -> isCall(call, owner, name, descriptor)).count();
    }
}
