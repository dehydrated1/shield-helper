package com.example.stunlite;

import com.example.stunlite.mixin.KeyMappingAccessor;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.client.KeyMapping;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunEarlyInputTest {
    private static final String INPUT = "com/example/stunlite/StunEarlyInput";
    private static final String OPTIONS = "net/minecraft/client/Options";
    private static final String ACCESSOR = "com/example/stunlite/mixin/KeyMappingAccessor";
    private static final Set<String> ACTION_KEYS = Set.of(
            "keyAttack", "keyUse", "keyPickItem", "keyTogglePerspective", "keySmoothCamera",
            "keyToggleGui", "keyToggleSpectatorShaderEffects", "keySocialInteractions",
            "keyInventory", "keyAdvancements", "keyQuickActions", "keySwapOffhand",
            "keyDrop", "keyChat", "keyCommand", "keySpectatorHotbar", "keyHotbarSlots");

    @Test
    void missingClientFailsClosed() {
        assertFalse(StunEarlyInput.isClear(null));
    }

    @Test
    void missingKeyOrAccessorCannotGrantEarlyDispatch() throws Exception {
        assertTrue(queued(null));
        KeyMapping ordinary = new KeyMapping("key.stun-lite-test.no-accessor", InputConstants.Type.KEYSYM,
                -1, KeyMapping.Category.GAMEPLAY);
        assertTrue(queued(ordinary), "Untransformed or incompatible mappings must retain the safe fallback.");
    }

    @Test
    void zeroQueuedClicksAllowsProgressWithoutConsumingTheMapping() throws Exception {
        ProbeKey key = new ProbeKey(0);
        assertFalse(queued(key));
        assertFalse(queued(key));
        assertEquals(0, key.clicks);
        assertEquals(2, key.reads);
    }

    @Test
    void queuedPressReleaseAndRepeatedClicksRemainAvailableToVanilla() throws Exception {
        for (int count : new int[]{1, 2, Integer.MAX_VALUE, -1, Integer.MIN_VALUE}) {
            ProbeKey key = new ProbeKey(count);
            assertFalse(key.isDown(), "A released key can still have queued click events.");
            assertTrue(queued(key));
            assertTrue(queued(key));
            assertEquals(count, key.clicks, "The guard must not consume or normalize pending input.");
            assertEquals(2, key.reads);
        }
    }

    @Test
    void getterAnnotationIsReadOnlyAndPinsTheActualField() throws IOException {
        MethodModel getter = method(ACCESSOR, "stunlite$getClickCount");
        assertEquals("()I", getter.methodType().stringValue());
        var accessor = getter.attributes().stream()
                .filter(RuntimeVisibleAnnotationsAttribute.class::isInstance)
                .map(RuntimeVisibleAnnotationsAttribute.class::cast)
                .flatMap(attribute -> attribute.annotations().stream())
                .filter(annotation -> annotation.className().equalsString(
                        "Lorg/spongepowered/asm/mixin/gen/Accessor;"))
                .findFirst().orElseThrow();
        var field = accessor.elements().stream().filter(element -> element.name().equalsString("value"))
                .findFirst().orElseThrow().value();
        assertEquals("clickCount", assertInstanceOf(AnnotationValue.OfString.class, field).stringValue());
        assertTrue(getter.code().isEmpty(), "Mixin supplies only the field getter, not a key mutator.");
    }

    @Test
    void allVanillaActionKeysAreInspectedButMovementKeysDoNotBlockTheStun() throws IOException {
        Set<String> keys = code(method(INPUT, "isClear")).stream()
                .filter(FieldInstruction.class::isInstance).map(FieldInstruction.class::cast)
                .filter(field -> field.owner().asInternalName().equals(OPTIONS))
                .filter(field -> field.name().stringValue().startsWith("key"))
                .map(field -> field.name().stringValue()).collect(Collectors.toSet());
        assertEquals(ACTION_KEYS, keys);
    }

    @Test
    void contextHeldUseAndHeldMiningAreCheckedBeforeGrantingAnEarlyAttack() throws IOException {
        MethodModel check = method(INPUT, "isClear");
        List<Instruction> instructions = code(check);
        assertCall(instructions, "net/minecraft/client/Minecraft", "isPaused");
        assertCall(instructions, "net/minecraft/client/Minecraft", "isWindowActive");
        assertCall(instructions, "net/minecraft/client/Minecraft", "getOverlay");
        assertCall(instructions, "net/minecraft/client/MouseHandler", "isMouseGrabbed");
        assertCall(instructions, "net/minecraft/client/KeyMapping", "isDown");
        assertCall(instructions, "net/minecraft/world/phys/HitResult", "getType");
        assertTrue(instructions.stream().anyMatch(instruction -> instruction instanceof FieldInstruction field
                && field.owner().asInternalName().equals("net/minecraft/client/Minecraft")
                && field.name().equalsString("screen")));
        assertTrue(instructions.stream().anyMatch(instruction -> instruction instanceof FieldInstruction field
                && field.owner().asInternalName().equals("net/minecraft/world/phys/HitResult$Type")
                && field.name().equalsString("ENTITY")),
                "A held attack needs an existing entity pick; a block, miss, or null must defer.");
        assertFalse(check.code().orElseThrow().exceptionHandlers().isEmpty(),
                "An unavailable input probe must fail closed instead of interrupting the tick.");
    }

    @Test
    void inputProbeNeverConsumesKeysWritesStateOrDispatchesGameplay() throws IOException {
        for (MethodModel method : VanillaHookCompatibilityTest.readClass(INPUT).methods()) {
            if (method.code().isEmpty()) {
                continue;
            }
            for (Instruction instruction : code(method)) {
                assertFalse(instruction.opcode() == Opcode.PUTFIELD || instruction.opcode() == Opcode.PUTSTATIC,
                        "The early input guard must be read-only.");
                if (instruction instanceof InvokeInstruction call) {
                    String owner = call.owner().asInternalName();
                    if (owner.equals("net/minecraft/client/KeyMapping")) {
                        assertTrue(call.name().equalsString("isDown"),
                                "Only held-state reads belong here; queued clicks are observed through the getter.");
                    }
                    assertFalse(owner.equals("com/example/stunlite/StunLite")
                                    || owner.equals("com/example/stunlite/StunLiteControls")
                                    || owner.equals("com/example/stunlite/StunSwapBackTiming")
                                    || owner.equals("net/minecraft/client/multiplayer/MultiPlayerGameMode")
                                    || owner.startsWith("net/minecraft/network/"),
                            "The probe cannot consume controls, advance timing, or dispatch gameplay.");
                }
            }
        }
        assertCall(code(method(INPUT, "queued")), ACCESSOR, "stunlite$getClickCount");
    }

    private static boolean queued(KeyMapping key) throws Exception {
        Method method = StunEarlyInput.class.getDeclaredMethod("queued", KeyMapping.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, key);
    }

    private static MethodModel method(String owner, String name) throws IOException {
        return VanillaHookCompatibilityTest.readClass(owner).methods().stream()
                .filter(method -> method.methodName().equalsString(name)).findFirst().orElseThrow();
    }

    private static List<Instruction> code(MethodModel method) {
        return method.code().orElseThrow().elementStream().filter(Instruction.class::isInstance)
                .map(Instruction.class::cast).toList();
    }

    private static void assertCall(List<Instruction> instructions, String owner, String name) {
        assertTrue(instructions.stream().anyMatch(instruction -> instruction instanceof InvokeInstruction call
                && call.owner().asInternalName().equals(owner) && call.name().equalsString(name)),
                "Missing observer: " + owner + "." + name);
    }

    private static final class ProbeKey extends KeyMapping implements KeyMappingAccessor {
        private final int clicks;
        private int reads;

        ProbeKey(int clicks) {
            super("key.stun-lite-test.probe-" + clicks, InputConstants.Type.KEYSYM,
                    -1, KeyMapping.Category.GAMEPLAY);
            this.clicks = clicks;
        }

        @Override
        public int stunlite$getClickCount() {
            reads++;
            return clicks;
        }
    }
}
