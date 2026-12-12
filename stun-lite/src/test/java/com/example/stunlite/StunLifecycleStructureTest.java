package com.example.stunlite;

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
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LoadInstruction;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunLifecycleStructureTest {
    private static final String CONTROLLER = "com/example/stunlite/StunLite";
    private static final String MIXIN = "com/example/stunlite/mixin/StunAttackMixin";
    private static final String GAME_MODE = "net/minecraft/client/multiplayer/MultiPlayerGameMode";
    private static final String COUNTDOWN = "com/example/stunlite/StunSwapBackTiming";
    private static final String CONTROLS = "com/example/stunlite/StunLiteControls";
    private static final String DEBUG_STATUS = "com/example/stunlite/StunDebugStatus";
    private static final String DEBUG_HUD = "com/example/stunlite/StunDebugHud";
    private static final String HUD_MIXIN = "com/example/stunlite/mixin/StunDebugHudMixin";
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";

    @Test
    void realTickEndHookOnlyRecordsStateAndHasNoReachablePacketEmission() throws IOException {
        MethodModel hook = method(MIXIN, "stunlite$tickEndSent");
        Annotation inject = annotations(hook).stream()
                .filter(annotation -> annotation.className().equalsString(INJECT)).findFirst().orElseThrow();
        var targets = assertInstanceOf(AnnotationValue.OfArray.class, value(inject, "method"));
        assertEquals("tick", assertInstanceOf(AnnotationValue.OfString.class, targets.values().getFirst()).stringValue());
        var ats = assertInstanceOf(AnnotationValue.OfArray.class, value(inject, "at"));
        Annotation at = assertInstanceOf(AnnotationValue.OfAnnotation.class, ats.values().getFirst()).annotation();
        assertEquals("INVOKE", assertInstanceOf(AnnotationValue.OfString.class, value(at, "value")).stringValue());
        assertEquals("Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V",
                assertInstanceOf(AnnotationValue.OfString.class, value(at, "target")).stringValue());
        assertTrue(assertInstanceOf(AnnotationValue.OfEnum.class, value(at, "shift")).constantName().equalsString("AFTER"));
        assertEquals(1, calls(instructions(hook), CONTROLLER, "afterClientTickEnd"));
        List<Instruction> observation = instructions(method(CONTROLLER, "afterClientTickEnd"));
        List<InvokeInstruction> outgoing = observation.stream()
                .filter(InvokeInstruction.class::isInstance).map(InvokeInstruction.class::cast).toList();
        assertEquals(1, outgoing.size(),
                "Tick END must not restore, cancel, sync a slot, or dispatch an attack, even indirectly.");
        assertTrue(isCall(outgoing.getFirst(), COUNTDOWN, "onTickEnd"));
        assertEquals(0, instructions(method(COUNTDOWN, "onTickEnd")).stream()
                .filter(InvokeInstruction.class::isInstance).count(),
                "The sole reachable tick-END helper must remain state-only, with no further calls.");
        assertEquals(0, observation.stream().filter(instruction -> instruction instanceof FieldInstruction field
                && field.opcode() == Opcode.PUTSTATIC && field.owner().asInternalName().equals(CONTROLLER)
                && field.name().equalsString("pending")).count(),
                "Tick END must retain ownership for a later safe completion or restore-only cleanup.");
    }

    @Test
    void everyNormallyReturningPhysicalClickInvokesVanillaAttackExactlyOnce() throws IOException {
        MethodModel attack = method(CONTROLLER, "onAttack");
        assertEquals(1, calls(instructions(attack), GAME_MODE, "attack"));
        // Follow compiled branches, including caught-validation exceptions. An
        // early return or branch around the physical attack must fail this test.
        var code = attack.code().orElseThrow();
        List<CodeElement> elements = code.elementList();
        Map<Label, Integer> labels = new HashMap<>();
        for (int index = 0; index < elements.size(); index++) {
            if (elements.get(index) instanceof LabelTarget target) {
                labels.put(target.label(), index);
            }
        }
        var paths = new ArrayDeque<Path>();
        var visited = new HashSet<Path>();
        paths.add(new Path(0, 0));
        int normalReturns = 0;
        while (!paths.isEmpty()) {
            Path path = paths.removeFirst();
            if (!visited.add(path)) {
                continue;
            }
            assertTrue(path.index() < elements.size(), "Control flow fell off the method.");
            CodeElement element = elements.get(path.index());
            int hits = path.hits();
            if (element instanceof InvokeInstruction call && isCall(call, GAME_MODE, "attack")) {
                hits++;
                assertEquals(1, hits, "A physical click may not send duplicate vanilla attacks.");
            }
            if (element instanceof Instruction instruction) {
                for (var handler : code.exceptionHandlers()) {
                    if (path.index() >= labels.get(handler.tryStart()) && path.index() < labels.get(handler.tryEnd())) {
                        paths.add(new Path(labels.get(handler.handler()), hits));
                    }
                }
                if (instruction.opcode() == Opcode.RETURN) {
                    assertEquals(1, hits, "A physical click was swallowed by the mod.");
                    normalReturns++;
                    continue;
                }
                if (instruction.opcode() == Opcode.ATHROW) {
                    continue;
                }
                assertFalse(instruction.opcode() == Opcode.TABLESWITCH || instruction.opcode() == Opcode.LOOKUPSWITCH,
                        "Extend the control-flow audit if this method gains a switch.");
                if (instruction instanceof BranchInstruction branch) {
                    paths.add(new Path(labels.get(branch.target()), hits));
                    if (branch.opcode() == Opcode.GOTO || branch.opcode() == Opcode.GOTO_W) {
                        continue;
                    }
                }
            }
            paths.add(new Path(path.index() + 1, hits));
        }
        assertTrue(normalReturns > 0, "The audit must reach a normal return.");
    }

    @Test
    void manualInputHooksCannotCancelVanillaInput() throws IOException {
        for (MethodModel method : VanillaHookCompatibilityTest.readClass(MIXIN).methods()) {
            for (Annotation annotation : annotations(method)) {
                if (annotation.className().equalsString(INJECT)) {
                    for (var element : annotation.elements()) {
                        if (element.name().equalsString("cancellable")) {
                            assertFalse(assertInstanceOf(AnnotationValue.OfBoolean.class, element.value()).booleanValue());
                        }
                    }
                }
            }
            for (Instruction instruction : instructions(method)) {
                if (instruction instanceof InvokeInstruction call
                        && call.owner().asInternalName().startsWith("org/spongepowered/asm/mixin/injection/callback/")) {
                    assertFalse(call.name().equalsString("cancel") || call.name().equalsString("setReturnValue"),
                            "No callback may swallow normal player input.");
                }
            }
        }
    }

    @Test
    void completionRunsOnlyAtGuardedTickHeadOrAfterVanillaManualInputDispatch() throws IOException {
        MethodModel hook = method(MIXIN, "stunlite$afterManualInputs");
        assertInjectAt(hook, List.of("handleKeybinds"), "RETURN");
        assertEquals(1, calls(instructions(hook), CONTROLLER, "afterManualInputs"));

        List<Instruction> tickStart = instructions(method(CONTROLLER, "onClientTick"));
        assertEquals(1, calls(tickStart, COUNTDOWN, "onTickStart"));
        assertEquals(0, calls(tickStart, CONTROLLER, "finishStun"),
                "Tick HEAD must pass through the early-input and timing guards before completion.");
        assertEquals(1, calls(tickStart, CONTROLLER, "tryEarlyFollowUp"));
        assertEquals(0, calls(tickStart, GAME_MODE, "attack"));

        List<Instruction> completion = instructions(method(CONTROLLER, "afterManualInputs"));
        int due = callIndex(completion, COUNTDOWN, "isDueAfterInputs");
        int ownership = callIndex(completion, CONTROLLER, "canHold");
        int finish = callIndex(completion, CONTROLLER, "finishStun");
        assertTrue(due < ownership && ownership < clearPendingIndex(completion)
                && clearPendingIndex(completion) < finish);
        assertEquals(1, calls(completion, CONTROLLER, "finishStun"));
        assertEquals(3, calls(completion, CONTROLLER, "cancelPending"),
                "Lost ownership, failed deferral, and expired/disabled extra hits must restore only.");
        assertEquals(0, calls(completion, COUNTDOWN, "onTickStart"),
                "The input-return hook must not advance or shorten the hold itself.");
        List<String> finishCallers = VanillaHookCompatibilityTest.readClass(CONTROLLER).methods().stream()
                .filter(candidate -> calls(instructions(candidate), CONTROLLER, "finishStun") > 0)
                .map(candidate -> candidate.methodName().stringValue()).sorted().toList();
        assertEquals(List.of("afterManualInputs", "tryEarlyFollowUp"), finishCallers,
                "Neither zero delay nor cancellation may reintroduce post-movement completion.");
    }

    @Test
    void earlyCompletionRequiresTheRealDueBoundaryAndRunsAfterControlsAndOwnership() throws IOException {
        MethodModel start = method(CONTROLLER, "onClientTick");
        List<Instruction> code = instructions(start);
        int controls = callIndex(code, CONTROLS, "tick");
        int ownership = callIndex(code, CONTROLLER, "canHold");
        int countdown = callIndex(code, COUNTDOWN, "onTickStart");
        int finishBoundary = fieldIndex(code, COUNTDOWN + "$Boundary", "FINISH", Opcode.GETSTATIC);
        int early = callIndex(code, CONTROLLER, "tryEarlyFollowUp");
        assertTrue(controls < ownership && ownership < countdown && countdown < finishBoundary
                && finishBoundary < early);
        assertRejectedComparisonCannotReach(start, finishBoundary + 1, false, early);
        List<String> earlyCallers = VanillaHookCompatibilityTest.readClass(CONTROLLER).methods().stream()
                .filter(candidate -> calls(instructions(candidate), CONTROLLER, "tryEarlyFollowUp") > 0)
                .map(candidate -> candidate.methodName().stringValue()).toList();
        assertEquals(List.of("onClientTick"), earlyCallers,
                "The early path must stay inside tick HEAD, not render, END, or a timer.");
    }

    @Test
    void earlyCompletionIsOneShotAndRejectsInputTimingOrReadinessWithoutConsumingTheFallback() throws IOException {
        MethodModel early = method(CONTROLLER, "tryEarlyFollowUp");
        List<Instruction> code = instructions(early);
        int capturedEnabled = fieldIndex(code, CONTROLLER + "$Pending", "doubleClick", Opcode.GETFIELD);
        int currentEnabled = fieldIndex(code, "com/example/stunlite/StunLiteConfig", "doubleClick", Opcode.GETFIELD);
        int input = callIndex(code, "com/example/stunlite/StunEarlyInput", "isClear");
        int ended = callIndex(code, COUNTDOWN, "hasTickEnded");
        int deadline = callIndex(code, "com/example/stunlite/StunTiming", "canFollowUp");
        int readiness = callIndex(code, CONTROLLER, "earlyTargetReady");
        int clear = clearPendingIndex(code);
        int finish = callIndex(code, CONTROLLER, "finishStun");
        assertTrue(capturedEnabled < currentEnabled && currentEnabled < input && input < ended
                && ended < deadline && deadline < readiness && readiness < clear && clear < finish);
        for (int condition : List.of(capturedEnabled, currentEnabled, input, deadline, readiness)) {
            assertRejectedComparisonCannotReach(early, condition + 1, true, clear);
            assertRejectedComparisonCannotReach(early, condition + 1, true, finish);
        }
        assertTrue(fieldIndex(code, CONTROLLER + "$Pending", "followUpAllowed", Opcode.GETFIELD) < deadline);
        assertTrue(fieldIndex(code, CONTROLLER + "$Pending", "firstHitNanos", Opcode.GETFIELD) < deadline);
        assertTrue(fieldIndex(code, CONTROLLER + "$Pending", "secondHitDelayMillis", Opcode.GETFIELD) < deadline);
        assertEquals(1, calls(code, CONTROLLER, "finishStun"));
        assertEquals(0, calls(code, CONTROLLER, "cancelPending"));
        assertEquals(0, calls(code, CONTROLLER, "restore"));
        assertEquals(0, calls(code, COUNTDOWN, "deferUntilNextInputPhase"),
                "An unmet target or unsafe early aim must leave this tick's RETURN fallback available.");
        assertEquals(0, calls(code, COUNTDOWN, "onTickStart"));
        assertEquals(0, calls(code, GAME_MODE, "attack"));
        assertEquals(1, code.stream().filter(instruction -> instruction instanceof FieldInstruction field
                && (field.opcode() == Opcode.PUTSTATIC || field.opcode() == Opcode.PUTFIELD)).count(),
                "The early helper may only consume pending immediately before shared completion.");
    }

    @Test
    void earlyTargetProbeIsReadOnlyAndRequiresTheActualRestorableWeaponAndFreshTarget() throws IOException {
        MethodModel probe = method(CONTROLLER, "earlyTargetReady");
        List<Instruction> code = instructions(probe);
        String eligibility = "com/example/stunlite/StunEligibility";
        String player = "net/minecraft/client/player/LocalPlayer";
        int identity = fieldIndex(code, CONTROLLER + "$Pending", "originalItem", Opcode.GETFIELD);
        int compatible = callIndex(code, eligibility, "canCheckBeforeRestore");
        int target = callIndex(code, eligibility, "targetAllowed");
        int ray = callIndex(code, player, "raycastHitResult");
        int reach = callIndex(code, eligibility, "reach");
        int clearRay = callIndex(code, eligibility, "clearRay");
        assertTrue(fieldIndex(code, CONTROLLER + "$Pending", "originalSlot", Opcode.GETFIELD)
                < callIndex(code, "net/minecraft/world/entity/player/Inventory", "getItem"));
        assertEquals(1, calls(code, player, "getMainHandItem"));
        assertEquals(2, calls(code, eligibility, "safeToSwap"),
                "Preflight must validate the actual original weapon and the currently held axe.");
        assertTrue(identity < compatible && compatible < target && target < ray && ray < reach && reach < clearRay);
        assertTrue(fieldIndex(code, CONTROLLER + "$Pending", "originalStack", Opcode.GETFIELD) < reach);
        assertTrue(fieldIndex(code, CONTROLLER + "$Pending", "axeStack", Opcode.GETFIELD) < reach);
        assertRejectedComparisonCannotReach(probe, identity + 1, false, ray);
        assertRejectedComparisonCannotReach(probe, compatible + 1, true, ray);
        assertRejectedComparisonCannotReach(probe, target + 1, true, ray);
        for (int index = 0; index < compatible; index++) {
            if (code.get(index) instanceof InvokeInstruction call && isCall(call, eligibility, "safeToSwap")) {
                assertRejectedComparisonCannotReach(probe, index + 1, true, ray);
            }
        }
        int picked = callIndex(code, "net/minecraft/world/phys/EntityHitResult", "getEntity");
        int pickedTarget = -1;
        for (int index = picked + 1; index < reach; index++) {
            if (code.get(index) instanceof FieldInstruction field && field.opcode() == Opcode.GETFIELD
                    && field.owner().asInternalName().equals(CONTROLLER + "$Pending")
                    && field.name().equalsString("target")) {
                pickedTarget = index;
                break;
            }
        }
        assertTrue(pickedTarget >= 0, "A fresh pick must still match the captured player exactly.");
        assertRejectedComparisonCannotReach(probe, pickedTarget + 1, false, clearRay);

        List<String> readOnlyCalls = List.of(
                player + ".getInventory", player + ".getMainHandItem", player + ".raycastHitResult",
                player + ".getEyePosition", player + ".getYRot", player + ".getXRot",
                "net/minecraft/world/entity/player/Inventory.getItem", "net/minecraft/world/item/ItemStack.getItem",
                "net/minecraft/world/phys/EntityHitResult.getEntity",
                eligibility + ".safeToSwap", eligibility + ".canCheckBeforeRestore",
                eligibility + ".targetAllowed", eligibility + ".reach", eligibility + ".clearRay");
        for (Instruction instruction : code) {
            assertFalse(instruction.opcode() == Opcode.PUTFIELD || instruction.opcode() == Opcode.PUTSTATIC,
                    "An optional preflight must not mutate pending, clocks, inventory, aim, or diagnostic state.");
            if (instruction instanceof InvokeInstruction call) {
                assertTrue(readOnlyCalls.contains(call.owner().asInternalName() + "." + call.name().stringValue()),
                        "Preflight may only read eligibility; no restore, cancel, dispatch, scheduling, or logging: " + call);
            }
        }
        List<String> probeCallers = VanillaHookCompatibilityTest.readClass(CONTROLLER).methods().stream()
                .filter(candidate -> calls(instructions(candidate), CONTROLLER, "earlyTargetReady") > 0)
                .map(candidate -> candidate.methodName().stringValue()).toList();
        assertEquals(List.of("tryEarlyFollowUp"), probeCallers,
                "The speculative probe must not replace the authoritative restored-weapon validation.");
    }

    @Test
    void earlyTargetProbeFailureReturnsFalseWithoutCleanupOrDiagnosticWork() throws IOException {
        MethodModel probe = method(CONTROLLER, "earlyTargetReady");
        var handlers = probe.code().orElseThrow().exceptionHandlers();
        assertFalse(handlers.isEmpty(), "Preflight exceptions must decline only the optional early opportunity.");
        List<Instruction> code = instructions(probe);
        // javac can split one catch into multiple protected ranges around returns.
        // Assert the behavior of every handler, not the number of table entries.
        for (var entry : handlers) {
            assertEquals("java/lang/RuntimeException", entry.catchType().orElseThrow().asInternalName());
            int handler = instructionIndexAt(probe, entry.handler());
            List<Instruction> fallback = code.subList(handler, code.size());
            assertEquals(3, fallback.size(), "The handler should only bind the ignored exception and return false.");
            assertEquals(Opcode.ICONST_0, fallback.get(1).opcode());
            assertEquals(Opcode.IRETURN, fallback.get(2).opcode());
            assertEquals(0, fallback.stream().filter(InvokeInstruction.class::isInstance).count());
        }
    }

    @Test
    void continuedMiningCancelsOnlyAnExistingCompletedTickWhenActuallyAimingAtABlock() throws IOException {
        MethodModel hook = method(MIXIN, "stunlite$mining");
        assertInjectAt(hook, List.of("continueAttack"), "HEAD");
        assertEquals("(ZLorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",
                hook.methodType().stringValue());
        assertEquals(1, calls(instructions(hook), CONTROLLER, "onContinueAttack"));

        MethodModel continuation = method(CONTROLLER, "onContinueAttack");
        List<Instruction> checks = instructions(continuation);
        int manual = callIndex(checks, CONTROLLER, "onManualInput");
        int tickEnded = callIndex(checks, COUNTDOWN, "hasTickEnded");
        int hit = fieldIndex(checks, MINECRAFT, "hitResult", Opcode.GETFIELD);
        int hitType = callIndex(checks, "net/minecraft/world/phys/HitResult", "getType");
        int block = fieldIndex(checks, "net/minecraft/world/phys/HitResult$Type", "BLOCK", Opcode.GETSTATIC);
        assertTrue(fieldIndex(checks, CONTROLLER, "pending", Opcode.GETSTATIC) < tickEnded);
        assertTrue(tickEnded < hit && hit < hitType && hitType < block && block < manual);
        assertEquals(1, calls(checks, CONTROLLER, "onManualInput"));
        assertEquals(0, calls(checks, CONTROLLER, "finishStun"));
        assertEquals(0, calls(checks, GAME_MODE, "attack"));

        int attacking = -1;
        for (int index = 0; index < tickEnded; index++) {
            if (checks.get(index) instanceof LoadInstruction load && load.slot() == 1) {
                attacking = index;
                break;
            }
        }
        assertTrue(attacking >= 0, "The vanilla attacking argument must guard cancellation.");
        assertBranchReturnsWithoutCall(continuation, attacking + 1, Opcode.IFEQ, manual);
        assertBranchReturnsWithoutCall(continuation, tickEnded + 1, Opcode.IFEQ, manual);
        assertBranchReturnsWithoutCall(continuation, hit + 1, Opcode.IFNULL, manual);
        assertBranchReturnsWithoutCall(continuation, block + 1, Opcode.IF_ACMPNE, manual);
        int pendingNull = -1;
        for (int index = attacking + 2; index < tickEnded; index++) {
            if (checks.get(index).opcode() == Opcode.IFNULL) {
                pendingNull = index;
                break;
            }
        }
        assertTrue(pendingNull >= 0, "Held mining with no pending action must remain vanilla.");
        assertBranchReturnsWithoutCall(continuation, pendingNull, Opcode.IFNULL, manual);
    }

    @Test
    void physicalAttackUseAndPickHooksInvalidatePendingAtTheirEntry() throws IOException {
        MethodModel attack = method(MIXIN, "stunlite$newAttack");
        assertInjectAt(attack, List.of("startAttack"), "HEAD");
        assertEquals(1, calls(instructions(attack), CONTROLLER, "onManualInput"));
        MethodModel use = method(MIXIN, "stunlite$newUse");
        assertInjectAt(use, List.of("startUseItem", "pickBlockOrEntity"), "HEAD");
        assertEquals(1, calls(instructions(use), CONTROLLER, "onManualInput"));
    }

    @Test
    void pendingIsConsumedBeforeRestorationOrFollowUpCanReenter() throws IOException {
        List<Instruction> boundary = instructions(method(CONTROLLER, "afterManualInputs"));
        int finish = callIndex(boundary, CONTROLLER, "finishStun");
        assertTrue(clearPendingIndex(boundary) < finish,
                "The safe input boundary must consume one-shot state before running completion.");
        List<Instruction> cancellation = instructions(method(CONTROLLER, "cancelPending"));
        assertTrue(clearPendingIndex(cancellation) < callIndex(cancellation, CONTROLLER, "restore"),
                "Cancellation must consume the state before a restore can re-enter.");
        List<Instruction> completion = instructions(method(CONTROLLER, "finishStun"));
        int restore = callIndex(completion, CONTROLLER, "restore");
        int attack = callIndex(completion, GAME_MODE, "attack");
        int raycast = callIndex(completion, "net/minecraft/client/player/LocalPlayer", "raycastHitResult");
        assertTrue(restore < attack, "The follow-up uses the restored original weapon.");
        assertTrue(raycast < attack, "The follow-up must use a fresh visible-target raycast.");
        assertEquals(1, calls(completion, GAME_MODE, "attack"));
    }

    @Test
    void interruptedTickCleanupOnlyRestoresAndNeverReplaysAnAttack() throws IOException {
        List<Instruction> cleanup = instructions(method(CONTROLLER, "cancelPending"));
        assertEquals(1, calls(cleanup, CONTROLLER, "restore"));
        assertEquals(0, calls(cleanup, CONTROLLER, "finishStun"));
        assertEquals(0, calls(cleanup, GAME_MODE, "attack"));
        List<Instruction> tickStart = instructions(method(CONTROLLER, "onClientTick"));
        assertEquals(1, calls(tickStart, COUNTDOWN, "onTickStart"));
        assertEquals(2, calls(tickStart, CONTROLLER, "cancelPending"),
                "Invalid ownership/context and interrupted ticks both use restore-only cancellation.");
        List<Instruction> tickEnd = instructions(method(CONTROLLER, "afterClientTickEnd"));
        assertEquals(0, calls(tickEnd, CONTROLLER, "cancelPending"),
                "A skipped input phase must defer restore-only cleanup until the next safe tick HEAD.");
    }

    @Test
    void controlsCanCancelOwnershipBeforeTheHoldAdvances() throws IOException {
        List<Instruction> tickStart = instructions(method(CONTROLLER, "onClientTick"));
        int controls = callIndex(tickStart, CONTROLS, "tick");
        assertTrue(controls < fieldIndex(tickStart, CONTROLLER, "pending", Opcode.GETSTATIC));
        assertTrue(controls < callIndex(tickStart, COUNTDOWN, "onTickStart"));
        assertTrue(callIndex(tickStart, CONTROLLER, "canHold")
                < callIndex(tickStart, COUNTDOWN, "onTickStart"));
    }

    @Test
    void manualInputCancelsTheFollowUpAndCanRestoreAnAlreadyCompletedTick() throws IOException {
        List<Instruction> manual = instructions(method(CONTROLLER, "onManualInput"));
        assertTrue(fieldIndex(manual, CONTROLLER + "$Pending", "followUpAllowed", Opcode.PUTFIELD)
                < callIndex(manual, COUNTDOWN, "hasTickEnded"));
        assertTrue(callIndex(manual, COUNTDOWN, "hasTickEnded")
                < callIndex(manual, CONTROLLER, "cancelPending"));
        assertEquals(0, calls(manual, CONTROLLER, "finishStun"));
        assertEquals(0, calls(manual, GAME_MODE, "attack"));
    }

    @Test
    void holdOwnershipIncludesTheSelectedSlotAndCapturedAxeItem() throws IOException {
        List<Instruction> ownership = instructions(method(CONTROLLER, "canHold"));
        assertEquals(1, calls(ownership, "net/minecraft/world/entity/player/Inventory", "getSelectedSlot"));
        assertTrue(fieldIndex(ownership, CONTROLLER + "$Pending", "axeSlot", Opcode.GETFIELD) >= 0);
        assertEquals(1, calls(ownership, "net/minecraft/client/player/LocalPlayer", "getMainHandItem"));
        assertTrue(fieldIndex(ownership, CONTROLLER + "$Pending", "axeStack", Opcode.GETFIELD) >= 0);
        assertEquals(2, calls(ownership, "net/minecraft/world/item/ItemStack", "getItem"),
                "Dropping or swapping the held axe must invalidate its captured ownership.");
    }

    @Test
    void attackSettingsAreCapturedAndTheFinalDispatchStillChecksTheDeadline() throws IOException {
        List<Instruction> capture = instructions(method(CONTROLLER + "$Pending", "<init>"));
        assertTrue(fieldIndex(capture, "com/example/stunlite/StunLiteConfig", "swapBackDelayTicks", Opcode.GETFIELD) >= 0);
        assertTrue(fieldIndex(capture, "com/example/stunlite/StunLiteConfig", "doubleClick", Opcode.GETFIELD) >= 0);
        assertTrue(fieldIndex(capture, "com/example/stunlite/StunLiteConfig", "secondHitDelayMillis", Opcode.GETFIELD)
                < fieldIndex(capture, CONTROLLER + "$Pending", "secondHitDelayMillis", Opcode.PUTFIELD));
        List<Instruction> finish = instructions(method(CONTROLLER, "finishStun"));
        int dispatch = callIndex(finish, GAME_MODE, "attack");
        assertTrue(fieldIndex(finish, CONTROLLER + "$Pending", "doubleClick", Opcode.GETFIELD) < dispatch);
        assertTrue(fieldIndex(finish, "com/example/stunlite/StunLiteConfig", "doubleClick", Opcode.GETFIELD) < dispatch);
        assertTrue(callIndex(finish, CONTROLS, "canAttack") < dispatch);
        int deadline = callIndex(finish, "com/example/stunlite/StunTiming", "canFollowUp");
        assertTrue(fieldIndex(finish, CONTROLLER + "$Pending", "secondHitDelayMillis", Opcode.GETFIELD) < deadline);
        assertTrue(callIndex(finish, "net/minecraft/client/player/LocalPlayer", "cannotAttackWithItem") < deadline,
                "The extra hit must respect vanilla's minimum-charge eligibility guard.");
        assertTrue(deadline < dispatch);
        assertEquals(1, calls(finish, "com/example/stunlite/StunLiteConfig", "get"));
        assertEquals(0, finish.subList(deadline + 1, dispatch).stream()
                .filter(InvokeInstruction.class::isInstance).count(),
                "No work may be inserted between the final deadline test and vanilla attack.");
    }

    @Test
    void onlyCompletedInputsMayDeferATargetAndTheDecisionPrecedesSlotRestoration() throws IOException {
        List<Instruction> input = instructions(method(CONTROLLER, "afterManualInputs"));
        int decide = callIndex(input, "com/example/stunlite/StunTiming", "decide");
        int defer = callIndex(input, COUNTDOWN, "deferUntilNextInputPhase");
        assertTrue(callIndex(input, CONTROLLER, "canHold") < decide);
        assertTrue(decide < defer && defer < clearPendingIndex(input));
        assertTrue(clearPendingIndex(input) < callIndex(input, CONTROLLER, "finishStun"));
        assertTrue(fieldIndex(input, CONTROLLER + "$Pending", "secondHitDelayMillis", Opcode.GETFIELD) < decide);
        assertEquals(0, calls(input, CONTROLLER, "restore"));
        List<String> deferralCallers = VanillaHookCompatibilityTest.readClass(CONTROLLER).methods().stream()
                .filter(candidate -> calls(instructions(candidate), COUNTDOWN, "deferUntilNextInputPhase") > 0)
                .map(candidate -> candidate.methodName().stringValue()).toList();
        assertEquals(List.of("afterManualInputs"), deferralCallers,
                "No tick-END or timer path may schedule or emit a delayed action.");
    }

    @Test
    void diagnosticsFlushOnlyAtTickReturnWhenNoFollowUpIsPending() throws IOException {
        MethodModel hook = method(MIXIN, "stunlite$flushDiagnostics");
        assertInjectAt(hook, List.of("tick"), "RETURN");
        assertEquals(1, calls(instructions(hook), CONTROLLER, "flushDiagnostics"));
        MethodModel flush = method(CONTROLLER, "flushDiagnostics");
        List<Instruction> code = instructions(flush);
        int pending = fieldIndex(code, CONTROLLER, "pending", Opcode.GETSTATIC);
        int output = callIndex(code, "com/example/stunlite/StunDiagnostics", "flush");
        assertBranchReturnsWithoutCall(flush, pending + 1, Opcode.IFNONNULL, output);
        for (Instruction instruction : code) {
            if (instruction instanceof InvokeInstruction call) {
                assertTrue(isCall(call, "com/example/stunlite/StunLiteConfig", "get")
                        || isCall(call, CONTROLS, "isAvailable") || isCall(call, CONTROLS, "isEnabled")
                        || isCall(call, CONTROLS, "canAttack")
                        || isCall(call, "com/example/stunlite/StunDiagnostics", "observeState")
                        || isCall(call, "com/example/stunlite/StunDiagnostics", "flush")
                        || isCall(call, DEBUG_STATUS, "failure"),
                        "Only read-only state snapshots and diagnostic flushing may run here: " + call.name());
            }
            assertFalse(instruction.opcode() == Opcode.PUTFIELD || instruction.opcode() == Opcode.PUTSTATIC,
                    "The observer cannot mutate gameplay state.");
        }
        assertTrue(callIndex(code, "com/example/stunlite/StunDiagnostics", "observeState") < output);
        assertFalse(flush.code().orElseThrow().exceptionHandlers().isEmpty());
        List<String> flushCallers = VanillaHookCompatibilityTest.readClass(CONTROLLER).methods().stream()
                .filter(candidate -> calls(instructions(candidate), "com/example/stunlite/StunDiagnostics", "flush") > 0)
                .map(candidate -> candidate.methodName().stringValue()).toList();
        assertEquals(List.of("flushDiagnostics"), flushCallers);
    }

    @Test
    void independentTickObservationsPrecedeGameplayAndLogFlushing() throws IOException {
        MethodModel tickHead = method(MIXIN, "stunlite$cleanup");
        assertInjectAt(tickHead, List.of("tick"), "HEAD");
        List<Instruction> head = instructions(tickHead);
        assertEquals(1, calls(head, DEBUG_STATUS, "tickHead"));
        assertTrue(callIndex(head, DEBUG_STATUS, "tickHead") < callIndex(head, CONTROLLER, "onClientTick"),
                "The HUD must observe the tick even if normal controller work fails.");

        MethodModel tickReturn = method(MIXIN, "stunlite$flushDiagnostics");
        assertInjectAt(tickReturn, List.of("tick"), "RETURN");
        List<Instruction> returned = instructions(tickReturn);
        assertEquals(1, calls(returned, DEBUG_STATUS, "tickReturn"));
        assertTrue(callIndex(returned, DEBUG_STATUS, "tickReturn")
                < callIndex(returned, CONTROLLER, "flushDiagnostics"),
                "The visible observer must not depend on the diagnostic logger or its buffer flushing.");
    }

    @Test
    void independentHudRendersFromGuiExtractionAndCannotCancelVanilla() throws IOException {
        MethodModel hook = method(HUD_MIXIN, "stunlite$debugHud");
        assertInjectAt(hook, List.of("extractRenderState"), "RETURN");
        assertEquals("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;"
                        + "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",
                hook.methodType().stringValue());
        List<InvokeInstruction> outgoing = instructions(hook).stream()
                .filter(InvokeInstruction.class::isInstance).map(InvokeInstruction.class::cast).toList();
        assertEquals(1, outgoing.size(), "The render callback only delegates to the read-only debug HUD.");
        assertTrue(isCall(outgoing.getFirst(), DEBUG_HUD, "extract"));
        for (Annotation annotation : annotations(hook)) {
            if (annotation.className().equalsString(INJECT)) {
                for (var element : annotation.elements()) {
                    if (element.name().equalsString("cancellable")) {
                        assertFalse(assertInstanceOf(AnnotationValue.OfBoolean.class, element.value()).booleanValue());
                    }
                }
            }
        }
    }

    @Test
    void hudCannotDispatchGameplayOrFlushTheDiagnosticLogger() throws IOException {
        for (MethodModel candidate : VanillaHookCompatibilityTest.readClass(DEBUG_HUD).methods()) {
            if (candidate.code().isEmpty()) {
                continue;
            }
            for (Instruction instruction : instructions(candidate)) {
                if (instruction instanceof InvokeInstruction call) {
                    String owner = call.owner().asInternalName();
                    assertFalse(owner.equals(CONTROLLER) || owner.equals(GAME_MODE) || owner.equals(COUNTDOWN)
                                    || owner.equals("com/example/stunlite/StunTiming")
                                    || owner.equals("com/example/stunlite/StunDiagnostics"),
                            "GUI extraction must not dispatch, reschedule, or flush attack work: " + call.name());
                    assertFalse(owner.startsWith("net/minecraft/network/")
                                    || owner.startsWith("org/slf4j/")
                                    || owner.startsWith("java/util/concurrent/"),
                            "The on-screen probe must be independent of networking, logger, and scheduled work.");
                }
                if (instruction instanceof FieldInstruction field
                        && (field.opcode() == Opcode.PUTFIELD || field.opcode() == Opcode.PUTSTATIC)) {
                    assertFalse(field.owner().asInternalName().startsWith("net/minecraft/"),
                            "GUI extraction may not write Minecraft gameplay state.");
                }
            }
        }
    }

    @Test
    void rawInputIsObservedAtAttackHeadBeforePendingCancellationWithoutCancellingVanilla() throws IOException {
        MethodModel hook = method(MIXIN, "stunlite$newAttack");
        assertInjectAt(hook, List.of("startAttack"), "HEAD");
        List<Instruction> calls = instructions(hook);
        assertTrue(callIndex(calls, CONTROLLER, "recordAttackInput")
                < callIndex(calls, CONTROLLER, "onManualInput"));
        MethodModel observer = method(CONTROLLER, "recordAttackInput");
        List<Instruction> code = instructions(observer);
        assertTrue(fieldIndex(code, "com/example/stunlite/StunLiteConfig", "debugSecondHit", Opcode.GETFIELD)
                < fieldIndex(code, MINECRAFT, "hitResult", Opcode.GETFIELD));
        assertEquals(1, calls(code, "com/example/stunlite/StunDiagnostics", "input"));
        assertEquals(0, calls(code, CONTROLLER, "cancelPending"));
        assertEquals(0, calls(code, GAME_MODE, "attack"));
        assertEquals(0, calls(code, "com/example/stunlite/StunDiagnostics", "flush"));
        assertFalse(observer.code().orElseThrow().exceptionHandlers().isEmpty(),
                "Observer failures must never swallow an attack.");
    }

    @Test
    void startGatesKeepTheirOrderingAndRecordOnlyAfterThePhysicalAttack() throws IOException {
        List<Instruction> gates = instructions(method(CONTROLLER, "prepareAttack"));
        int controls = callIndex(gates, CONTROLS, "canAttack");
        int pending = fieldIndex(gates, CONTROLLER, "pending", Opcode.GETSTATIC);
        int usable = callIndex(gates, CONTROLLER, "usable");
        int weapon = callIndex(gates, "com/example/stunlite/StunEligibility", "startingWeapon");
        int disable = callIndex(gates, "com/example/stunlite/StunEligibility", "canDisable");
        int ray = callIndex(gates, "com/example/stunlite/StunEligibility", "clearRay");
        int select = callIndex(gates, "net/minecraft/world/entity/player/Inventory", "setSelectedSlot");
        assertTrue(controls < pending && pending < usable && usable < weapon
                && weapon < disable && disable < ray && ray < select);
        assertTrue(select < fieldIndex(gates, CONTROLLER, "pending", Opcode.PUTSTATIC));
        assertTrue(select < fieldIndex(gates, CONTROLLER + "$Pending", "firstHitNanos", Opcode.PUTFIELD));
        assertEquals(0, calls(gates, GAME_MODE, "attack"));
        assertEquals(0, calls(gates, "com/example/stunlite/StunDiagnostics", "start"));
        for (var reason : StunDiagnostics.StartOutcome.values()) {
            if (reason != StunDiagnostics.StartOutcome.VALIDATION_THREW) {
                assertTrue(fieldIndex(gates, "com/example/stunlite/StunDiagnostics$StartOutcome",
                        reason.name(), Opcode.GETSTATIC) >= 0);
            }
        }
        List<Instruction> attack = instructions(method(CONTROLLER, "onAttack"));
        assertTrue(callIndex(attack, CONTROLLER, "prepareAttack") < callIndex(attack, GAME_MODE, "attack"));
        assertTrue(callIndex(attack, GAME_MODE, "attack") < callIndex(attack, CONTROLLER, "recordStartDiagnostic"));
        MethodModel recording = method(CONTROLLER, "recordStartDiagnostic");
        assertEquals(1, calls(instructions(recording), "com/example/stunlite/StunDiagnostics", "start"));
        assertEquals(0, calls(instructions(recording), "com/example/stunlite/StunDiagnostics", "flush"));
        assertFalse(recording.code().orElseThrow().exceptionHandlers().isEmpty());
    }

    @Test
    void debugChargeIsOptInAndSampledBeforeAttackAndFinalDeadline() throws IOException {
        List<Instruction> finish = instructions(method(CONTROLLER, "finishStun"));
        int sample = callIndex(finish, CONTROLLER, "sampleAttackCharge");
        int deadline = callIndex(finish, "com/example/stunlite/StunTiming", "canFollowUp");
        int attack = callIndex(finish, GAME_MODE, "attack");
        assertTrue(sample < deadline && deadline < attack);
        MethodModel sampler = method(CONTROLLER, "sampleAttackCharge");
        List<Instruction> code = instructions(sampler);
        int debug = fieldIndex(code, CONTROLLER + "$Pending", "debug", Opcode.GETFIELD);
        int charge = callIndex(code, "net/minecraft/client/player/LocalPlayer", "getAttackStrengthScale");
        assertBranchReturnsWithoutCall(sampler, debug + 1, Opcode.IFNULL, charge);
        assertFalse(sampler.code().orElseThrow().exceptionHandlers().isEmpty(),
                "A diagnostic read must not cancel an attack if it throws.");
        assertTrue(fieldIndex(instructions(method(CONTROLLER + "$Pending", "<init>")),
                "com/example/stunlite/StunLiteConfig", "debugSecondHit", Opcode.GETFIELD) >= 0);
    }

    @Test
    void diagnosticSuccessIsRecordedOnlyAfterAttackAndSwingReturn() throws IOException {
        List<Instruction> code = instructions(method(CONTROLLER, "finishStun"));
        int attack = callIndex(code, GAME_MODE, "attack");
        int swing = callIndex(code, "net/minecraft/client/player/LocalPlayer", "swing");
        int success = fieldIndex(code, "com/example/stunlite/StunDiagnostics$Outcome",
                "ATTACK_CALL_RETURNED", Opcode.GETSTATIC);
        assertTrue(attack < swing && swing < success);
        assertEquals(1, calls(code, GAME_MODE, "attack"));
        assertEquals(1, calls(code, "net/minecraft/client/player/LocalPlayer", "swing"));
        List<Instruction> record = instructions(method(CONTROLLER, "recordDiagnostic"));
        assertEquals(1, calls(record, "com/example/stunlite/StunDiagnostics", "complete"));
        assertEquals(1, record.stream().filter(InvokeInstruction.class::isInstance).count(),
                "Recording must not format or log anything in the input path.");
    }

    private static int clearPendingIndex(List<Instruction> instructions) {
        int index = fieldIndex(instructions, CONTROLLER, "pending", Opcode.PUTSTATIC);
        assertEquals(Opcode.ACONST_NULL, instructions.get(index - 1).opcode());
        return index;
    }

    private static void assertRejectedComparisonCannotReach(MethodModel method, int branchIndex,
                                                            boolean booleanCondition, int forbiddenIndex) {
        List<Instruction> code = instructions(method);
        BranchInstruction branch = assertInstanceOf(BranchInstruction.class, code.get(branchIndex));
        Opcode jumpOnReject = booleanCondition ? Opcode.IFEQ : Opcode.IF_ACMPNE;
        Opcode jumpOnAccept = booleanCondition ? Opcode.IFNE : Opcode.IF_ACMPEQ;
        assertTrue(branch.opcode() == jumpOnReject || branch.opcode() == jumpOnAccept,
                "Unexpected guard comparison: " + branch.opcode());
        Map<Label, Integer> labels = new HashMap<>();
        int index = 0;
        for (CodeElement element : method.code().orElseThrow().elementList()) {
            if (element instanceof LabelTarget target) {
                labels.put(target.label(), index);
            }
            if (element instanceof Instruction) {
                index++;
            }
        }
        var remaining = new ArrayDeque<Integer>();
        var visited = new HashSet<Integer>();
        remaining.add(branch.opcode() == jumpOnReject ? labels.get(branch.target()) : branchIndex + 1);
        while (!remaining.isEmpty()) {
            int current = remaining.removeFirst();
            if (!visited.add(current)) {
                continue;
            }
            assertTrue(current != forbiddenIndex, "A rejected guard reached early completion/state consumption.");
            Instruction instruction = code.get(current);
            if (instruction.opcode() == Opcode.RETURN || instruction.opcode() == Opcode.IRETURN
                    || instruction.opcode() == Opcode.ARETURN || instruction.opcode() == Opcode.ATHROW) {
                continue;
            }
            assertFalse(instruction.opcode() == Opcode.TABLESWITCH || instruction.opcode() == Opcode.LOOKUPSWITCH,
                    "Extend guard reachability for switch instructions.");
            if (instruction instanceof BranchInstruction next) {
                remaining.add(labels.get(next.target()));
                if (next.opcode() == Opcode.GOTO || next.opcode() == Opcode.GOTO_W) {
                    continue;
                }
            }
            remaining.add(current + 1);
        }
    }

    private static int instructionIndexAt(MethodModel method, Label label) {
        int index = 0;
        for (CodeElement element : method.code().orElseThrow().elementList()) {
            if (element instanceof LabelTarget target && target.label().equals(label)) {
                return index;
            }
            if (element instanceof Instruction) {
                index++;
            }
        }
        throw new AssertionError("Missing instruction label.");
    }

    private static void assertInjectAt(MethodModel method, List<String> targets, String point) {
        Annotation inject = annotations(method).stream()
                .filter(annotation -> annotation.className().equalsString(INJECT)).findFirst().orElseThrow();
        var targetValues = assertInstanceOf(AnnotationValue.OfArray.class, value(inject, "method"));
        assertEquals(targets, targetValues.values().stream()
                .map(target -> assertInstanceOf(AnnotationValue.OfString.class, target).stringValue()).toList());
        var ats = assertInstanceOf(AnnotationValue.OfArray.class, value(inject, "at"));
        assertEquals(1, ats.values().size());
        Annotation at = assertInstanceOf(AnnotationValue.OfAnnotation.class, ats.values().getFirst()).annotation();
        assertEquals(point, assertInstanceOf(AnnotationValue.OfString.class, value(at, "value")).stringValue());
    }

    private static void assertBranchReturnsWithoutCall(MethodModel method, int branchIndex, Opcode opcode,
                                                      int callIndex) {
        List<Instruction> instructions = instructions(method);
        BranchInstruction branch = assertInstanceOf(BranchInstruction.class, instructions.get(branchIndex));
        assertEquals(opcode, branch.opcode());
        int instructionIndex = 0;
        for (CodeElement element : method.code().orElseThrow().elementList()) {
            if (element instanceof LabelTarget target && target.label().equals(branch.target())) {
                assertTrue(instructionIndex > callIndex, "A rejected input guard must skip cancellation.");
                assertEquals(Opcode.RETURN, instructions.get(instructionIndex).opcode());
                return;
            }
            if (element instanceof Instruction) {
                instructionIndex++;
            }
        }
        throw new AssertionError("Missing guard branch target.");
    }

    private static int fieldIndex(List<Instruction> instructions, String owner, String name, Opcode opcode) {
        for (int index = 0; index < instructions.size(); index++) {
            if (instructions.get(index) instanceof FieldInstruction field && field.opcode() == opcode
                    && field.owner().asInternalName().equals(owner) && field.name().equalsString(name)) {
                return index;
            }
        }
        throw new AssertionError("Missing field instruction: " + owner + "." + name + " " + opcode);
    }

    private static MethodModel method(String owner, String name) throws IOException {
        return VanillaHookCompatibilityTest.readClass(owner).methods().stream()
                .filter(method -> method.methodName().equalsString(name)).findFirst().orElseThrow();
    }

    private static List<Instruction> instructions(MethodModel method) {
        return method.code().orElseThrow().elementStream()
                .filter(Instruction.class::isInstance).map(Instruction.class::cast).toList();
    }

    private static List<Annotation> annotations(MethodModel method) {
        return method.attributes().stream().filter(RuntimeVisibleAnnotationsAttribute.class::isInstance)
                .map(RuntimeVisibleAnnotationsAttribute.class::cast).flatMap(attribute -> attribute.annotations().stream()).toList();
    }

    private static AnnotationValue value(Annotation annotation, String name) {
        return annotation.elements().stream().filter(element -> element.name().equalsString(name))
                .findFirst().orElseThrow().value();
    }

    private static boolean isCall(InvokeInstruction call, String owner, String name) {
        return call.owner().asInternalName().equals(owner) && call.name().equalsString(name);
    }

    private static long calls(List<Instruction> instructions, String owner, String name) {
        return instructions.stream().filter(InvokeInstruction.class::isInstance).map(InvokeInstruction.class::cast)
                .filter(call -> isCall(call, owner, name)).count();
    }

    private static int callIndex(List<Instruction> instructions, String owner, String name) {
        for (int index = 0; index < instructions.size(); index++) {
            if (instructions.get(index) instanceof InvokeInstruction call && isCall(call, owner, name)) {
                return index;
            }
        }
        throw new AssertionError("Missing call: " + owner + "." + name);
    }

    private record Path(int index, int hits) {
    }
}
