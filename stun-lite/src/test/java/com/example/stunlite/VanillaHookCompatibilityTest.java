package com.example.stunlite;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.reflect.AccessFlag;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reads shipped class bytes, without initializing Minecraft or applying mixins. */
class VanillaHookCompatibilityTest {
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";
    private static final String GAME_MODE = "net/minecraft/client/multiplayer/MultiPlayerGameMode";
    private static final String PACKET_LISTENER = "net/minecraft/client/multiplayer/ClientPacketListener";
    private static final String TICK_END = "net/minecraft/network/protocol/game/ServerboundClientTickEndPacket";
    private static final String CLIENT_LEVEL = "net/minecraft/client/multiplayer/ClientLevel";

    @Test
    void physicalAttackHasExactlyOneVanillaAttackCallToRedirect() throws IOException {
        List<InvokeInstruction> attackCalls = instructions(method(MINECRAFT, "startAttack", "()Z")).stream()
                .filter(InvokeInstruction.class::isInstance)
                .map(InvokeInstruction.class::cast)
                .filter(call -> isCall(call, GAME_MODE, "attack",
                        "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)V"))
                .toList();
        assertEquals(1, attackCalls.size(), "The attack redirect must match one physical entity attack.");
        assertEquals(Opcode.INVOKEVIRTUAL, attackCalls.getFirst().opcode());
    }

    @Test
    void tickSendHookUniquelyFollowsTheActualTickEndPacket() throws IOException {
        List<Instruction> instructions = instructions(method(MINECRAFT, "tick", "()V"));
        int sendIndex = -1;
        int sends = 0;
        for (int i = 0; i < instructions.size(); i++) {
            if (instructions.get(i) instanceof InvokeInstruction call
                    && isCall(call, PACKET_LISTENER, "send", "(Lnet/minecraft/network/protocol/Packet;)V")) {
                sends++;
                sendIndex = i;
                assertEquals(Opcode.INVOKEVIRTUAL, call.opcode());
            }
        }
        assertEquals(1, sends, "The unqualified AFTER-send hook must not run for an unrelated packet.");
        assertTrue(sendIndex > 0);
        FieldInstruction packet = assertInstanceOf(FieldInstruction.class, instructions.get(sendIndex - 1));
        assertEquals(Opcode.GETSTATIC, packet.opcode());
        assertEquals(TICK_END, packet.owner().asInternalName());
        assertTrue(packet.name().equalsString("INSTANCE"));
        assertTrue(packet.type().equalsString("L" + TICK_END + ";"));
    }

    @Test
    void carriedItemInvokerStillTargetsThePrivateVanillaSyncMethod() throws IOException {
        MethodModel sync = method(GAME_MODE, "ensureHasSentCarriedItem", "()V");
        assertTrue(sync.flags().has(AccessFlag.PRIVATE));
        assertTrue(sync.code().isPresent());
    }

    @Test
    void queuedClickAccessorTargetsTheShippedPrivateIntegerWithoutChangingIt() throws IOException {
        var clickCount = readClass("net/minecraft/client/KeyMapping").fields().stream()
                .filter(field -> field.fieldName().equalsString("clickCount")).findFirst().orElseThrow();
        assertTrue(clickCount.fieldType().equalsString("I"));
        assertTrue(clickCount.flags().has(AccessFlag.PRIVATE));
        MethodModel getter = method("com/example/stunlite/mixin/KeyMappingAccessor",
                "stunlite$getClickCount", "()I");
        assertTrue(getter.flags().has(AccessFlag.PUBLIC));
        assertTrue(getter.flags().has(AccessFlag.ABSTRACT));
        assertTrue(getter.code().isEmpty());
    }

    @Test
    void earlyInputProbeCoversEveryVanillaConsumedActionKey() throws IOException {
        List<Instruction> vanilla = instructions(method(MINECRAFT, "handleKeybinds", "()V"));
        Set<String> inspected = instructions(method("com/example/stunlite/StunEarlyInput", "isClear",
                "(Lnet/minecraft/client/Minecraft;)Z")).stream()
                .filter(FieldInstruction.class::isInstance).map(FieldInstruction.class::cast)
                .filter(field -> field.owner().asInternalName().equals("net/minecraft/client/Options"))
                .map(field -> field.name().stringValue()).collect(Collectors.toSet());
        int directKeys = 0;
        int hotbarArrays = 0;
        for (int i = 0; i < vanilla.size(); i++) {
            if (!(vanilla.get(i) instanceof InvokeInstruction call)
                    || !isCall(call, "net/minecraft/client/KeyMapping", "consumeClick", "()Z")) {
                continue;
            }
            if (vanilla.get(i - 1) instanceof FieldInstruction field
                    && field.owner().asInternalName().equals("net/minecraft/client/Options")) {
                directKeys++;
                assertTrue(inspected.contains(field.name().stringValue()),
                        "Queued vanilla action is absent from the early-input veto: " + field.name());
            } else {
                assertEquals(Opcode.AALOAD, vanilla.get(i - 1).opcode(),
                        "Extend the input audit if vanilla changes how it loads a consumed key.");
                FieldInstruction hotbar = assertInstanceOf(FieldInstruction.class, vanilla.get(i - 3));
                assertEquals("net/minecraft/client/Options", hotbar.owner().asInternalName());
                assertTrue(hotbar.name().equalsString("keyHotbarSlots"));
                assertTrue(inspected.contains("keyHotbarSlots"));
                hotbarArrays++;
            }
        }
        assertTrue(directKeys >= 16, "The audit must actually visit vanilla action dispatches.");
        assertEquals(1, hotbarArrays, "Every numbered hotbar key must remain covered.");
    }

    @Test
    void localPlayerStillExposesTheFreshEntityRaycast() throws IOException {
        MethodModel raycast = method("net/minecraft/client/player/LocalPlayer", "raycastHitResult",
                "(FLnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/phys/HitResult;");
        assertTrue(raycast.flags().has(AccessFlag.PUBLIC));
        assertTrue(raycast.code().isPresent());
    }

    @Test
    void independentHudHookTargetsTheShippedGuiExtractionSignature() throws IOException {
        MethodModel extraction = method("net/minecraft/client/gui/Gui", "extractRenderState",
                "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V");
        assertTrue(extraction.flags().has(AccessFlag.PUBLIC));
        assertTrue(extraction.code().isPresent());
        assertTrue(instructions(extraction).stream().anyMatch(instruction -> instruction.opcode() == Opcode.RETURN),
                "The HUD observer requires a normal GUI extraction return, independently of Minecraft.tick.");
    }

    @Test
    void bothManualUseCancellationHooksStillExist() throws IOException {
        assertTrue(method(MINECRAFT, "startUseItem", "()V").code().isPresent());
        assertTrue(method(MINECRAFT, "pickBlockOrEntity", "()V").code().isPresent());
    }

    @Test
    void inputDispatchHasOneReturnAfterQueuedClicksUsesPicksHotbarChangesAndHeldMining() throws IOException {
        MethodModel keybinds = method(MINECRAFT, "handleKeybinds", "()V");
        assertTrue(keybinds.flags().has(AccessFlag.PRIVATE));
        List<Instruction> input = instructions(keybinds);
        int continuation = uniqueCallIndex(input, MINECRAFT, "continueAttack", "(Z)V");
        assertEquals(Opcode.RETURN, input.getLast().opcode());
        assertEquals(1, input.stream().filter(instruction -> instruction.opcode() == Opcode.RETURN).count(),
                "The delayed RETURN hook must never run from an early return ahead of queued inputs.");
        assertEquals(input.size() - 2, continuation,
                "Held mining must complete immediately before the delayed-completion RETURN hook.");
        for (String target : List.of("startAttack", "startUseItem", "pickBlockOrEntity")) {
            List<Integer> dispatches = callIndices(input, MINECRAFT, target, target.equals("startAttack") ? "()Z" : "()V");
            assertTrue(!dispatches.isEmpty(), "Missing manual input dispatch: " + target);
            assertTrue(dispatches.stream().allMatch(index -> index < continuation),
                    "Every " + target + " dispatch must precede delayed completion.");
        }
        assertTrue(uniqueCallIndex(input, "net/minecraft/world/entity/player/Inventory", "setSelectedSlot", "(I)V")
                < continuation, "Queued hotbar keys must win ownership before delayed completion.");
        assertTrue(uniqueCallIndex(input, "net/minecraft/client/player/LocalPlayer", "drop", "(Z)Z")
                < continuation, "Queued drops must change the held item before the ownership recheck.");
        assertTrue(input.subList(0, continuation).stream().anyMatch(instruction ->
                        instruction instanceof FieldInstruction field
                                && field.owner().asInternalName().equals(
                                "net/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action")
                                && field.name().equalsString("SWAP_ITEM_WITH_OFFHAND")),
                "Queued offhand swaps must be handled before delayed completion.");
    }

    @Test
    void vanillaRunsInputDispatchOnlyInsideTickAndBeforeEntityPhysics() throws IOException {
        assertEquals(List.of("tick()V"), callersOf(MINECRAFT, "handleKeybinds", "()V"),
                "The after-input completion hook requires exactly one tick-owned call path.");
        List<Instruction> tick = instructions(method(MINECRAFT, "tick", "()V"));
        int inputs = uniqueCallIndex(tick, MINECRAFT, "handleKeybinds", "()V");
        int physics = uniqueCallIndex(tick, CLIENT_LEVEL, "tickEntities", "()V");
        int tickEnd = uniqueCallIndex(tick, PACKET_LISTENER, "send", "(Lnet/minecraft/network/protocol/Packet;)V");
        assertTrue(inputs < physics && physics < tickEnd,
                "The normal fallback input phase must remain before new physics and tick END.");
    }

    @Test
    void manualRestorationHooksAreOnlyCalledFromTheVanillaPrePhysicsInputPhase() throws IOException {
        for (String target : List.of("startAttack", "startUseItem", "pickBlockOrEntity")) {
            assertEquals(List.of("handleKeybinds()V"),
                    callersOf(MINECRAFT, target, target.equals("startAttack") ? "()Z" : "()V"),
                    "Manual restoration must not acquire an outside-tick vanilla call path: " + target);
        }
    }

    @Test
    void heldMiningHookIsOnlyReachedFromTheCompletedInputPhaseAndDoesNotAttackEntities() throws IOException {
        assertEquals(List.of("handleKeybinds()V"), callersOf(MINECRAFT, "continueAttack", "(Z)V"));
        MethodModel continuation = method(MINECRAFT, "continueAttack", "(Z)V");
        assertTrue(continuation.flags().has(AccessFlag.PRIVATE));
        List<Instruction> mining = instructions(continuation);
        assertEquals(1, callIndices(mining, GAME_MODE, "continueDestroyBlock",
                "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z").size());
        assertEquals(0, callIndices(mining, GAME_MODE, "attack",
                "(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)V").size());
        assertEquals(1, callIndices(mining, "net/minecraft/world/phys/HitResult", "getType",
                "()Lnet/minecraft/world/phys/HitResult$Type;").size());
        assertTrue(mining.stream().anyMatch(instruction -> instruction instanceof FieldInstruction field
                && field.owner().asInternalName().equals("net/minecraft/world/phys/HitResult$Type")
                && field.name().equalsString("BLOCK")));
    }

    private static List<String> callersOf(String owner, String name, String descriptor) throws IOException {
        return readClass(MINECRAFT).methods().stream().filter(method -> method.code().isPresent())
                .filter(method -> !callIndices(instructions(method), owner, name, descriptor).isEmpty())
                .map(method -> method.methodName().stringValue() + method.methodType().stringValue()).toList();
    }

    private static int uniqueCallIndex(List<Instruction> instructions, String owner, String name, String descriptor) {
        List<Integer> indices = callIndices(instructions, owner, name, descriptor);
        assertEquals(1, indices.size(), "Expected one vanilla call: " + owner + "." + name + descriptor);
        return indices.getFirst();
    }

    private static List<Integer> callIndices(List<Instruction> instructions, String owner, String name, String descriptor) {
        return java.util.stream.IntStream.range(0, instructions.size())
                .filter(index -> instructions.get(index) instanceof InvokeInstruction call
                        && isCall(call, owner, name, descriptor)).boxed().toList();
    }

    private static boolean isCall(InvokeInstruction call, String owner, String name, String descriptor) {
        return call.owner().asInternalName().equals(owner)
                && call.name().equalsString(name) && call.type().equalsString(descriptor);
    }

    private static List<Instruction> instructions(MethodModel method) {
        return method.code().orElseThrow().elementStream()
                .filter(Instruction.class::isInstance).map(Instruction.class::cast).toList();
    }

    private static MethodModel method(String owner, String name, String descriptor) throws IOException {
        return readClass(owner).methods().stream()
                .filter(method -> method.methodName().equalsString(name) && method.methodType().equalsString(descriptor))
                .findFirst().orElseThrow(() -> new AssertionError("Missing vanilla hook: " + owner + "." + name + descriptor));
    }

    static ClassModel readClass(String internalName) throws IOException {
        try (var input = VanillaHookCompatibilityTest.class.getResourceAsStream("/" + internalName + ".class")) {
            assertNotNull(input, "Missing compiled class: " + internalName);
            return ClassFile.of().parse(input.readAllBytes());
        }
    }
}
