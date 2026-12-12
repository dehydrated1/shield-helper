package com.example.stunlite;

import java.io.IOException;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunLiteControlsStructureTest {
    private static final String CONTROLS = "com/example/stunlite/StunLiteControls";
    private static final String CONFIG = "com/example/stunlite/StunLiteConfig";
    private static final String OWNERSHIP = "com/example/stunlite/StunLiteOwnership";
    private static final String CONTROLLER = "com/example/stunlite/StunLite";

    @Test
    void guiEnableRequestOnlyQueuesAndPersistsIntentWithoutTakingOwnership() throws IOException {
        List<Instruction> request = instructions(method("requestEnabled"));
        int queued = fieldIndex(request, Opcode.PUTSTATIC, CONTROLS, "requestedEnabled");
        int persisted = fieldIndex(request, Opcode.PUTFIELD, CONFIG, "enabled");
        assertTrue(queued < persisted);
        assertTrue(persisted < callIndex(request, CONFIG, "save"));
        for (Instruction instruction : request) {
            if (instruction instanceof InvokeInstruction call) {
                assertFalse(call.owner().asInternalName().equals(OWNERSHIP));
                assertFalse(call.owner().asInternalName().equals(CONTROLLER));
                assertFalse(call.owner().asInternalName().equals("java/util/function/Predicate"));
            }
        }
    }

    @Test
    void tickRestoresPendingLiteStateBeforeApplyingAnOwnershipChange() throws IOException {
        List<Instruction> tick = instructions(method("tick"));
        int clearRequest = fieldIndex(tick, Opcode.PUTSTATIC, CONTROLS, "requestedEnabled");
        int cancelPending = callIndex(tick, CONTROLLER, "cancelPending");
        int changeOwner = callIndex(tick, OWNERSHIP, "setEnabled");
        assertEquals(Opcode.ACONST_NULL, tick.get(clearRequest - 1).opcode());
        assertTrue(clearRequest < cancelPending && cancelPending < changeOwner);
        assertTrue(callIndex(tick, CONTROLS, "requestEnabled") < changeOwner,
                "The hotkey and GUI must share the same persisted-state path.");
    }

    @Test
    void queuedRequestBlocksAttacksUntilTickAppliesIt() throws IOException {
        List<Instruction> eligibility = instructions(method("canAttack"));
        int requestRead = fieldIndex(eligibility, Opcode.GETSTATIC, CONTROLS, "requestedEnabled");
        assertTrue(eligibility.get(requestRead + 1) instanceof BranchInstruction);
        assertEquals(Opcode.IFNONNULL, eligibility.get(requestRead + 1).opcode());
        assertTrue(requestRead < callIndex(eligibility, OWNERSHIP, "canAttack"));
    }

    @Test
    void registrationQueuesSavedStateWithoutContactingTheBridgeForOwnership() throws IOException {
        List<Instruction> registration = instructions(method("register"));
        assertTrue(fieldIndex(registration, Opcode.GETFIELD, CONFIG, "enabled")
                < fieldIndex(registration, Opcode.PUTSTATIC, CONTROLS, "requestedEnabled"));
        for (Instruction instruction : registration) {
            if (instruction instanceof InvokeInstruction call && call.owner().asInternalName().equals(OWNERSHIP)) {
                assertTrue(call.name().equalsString("<init>"), "Options construction must not change attack ownership.");
            }
        }
    }

    @Test
    void ordinaryStatusNotificationsRespectTheSettingButErrorsRemainVisible() throws IOException {
        List<Instruction> status = instructions(method("showStatus"));
        int notifications = fieldIndex(status, Opcode.GETFIELD, CONFIG, "statusNotifications");
        assertEquals(Opcode.IFEQ, status.get(notifications + 1).opcode());
        assertTrue(notifications < callIndex(status, "net/minecraft/client/player/LocalPlayer", "sendOverlayMessage"));
        List<Instruction> errors = instructions(method("notifyPlayer"));
        assertTrue(errors.stream().noneMatch(instruction -> instruction instanceof FieldInstruction field
                && field.owner().asInternalName().equals(CONFIG) && field.name().equalsString("statusNotifications")));
    }

    private static MethodModel method(String name) throws IOException {
        return VanillaHookCompatibilityTest.readClass(CONTROLS).methods().stream()
                .filter(method -> method.methodName().equalsString(name)).findFirst().orElseThrow();
    }

    private static List<Instruction> instructions(MethodModel method) {
        return method.code().orElseThrow().elementStream().filter(Instruction.class::isInstance)
                .map(Instruction.class::cast).toList();
    }

    private static int fieldIndex(List<Instruction> instructions, Opcode opcode, String owner, String name) {
        for (int index = 0; index < instructions.size(); index++) {
            if (instructions.get(index) instanceof FieldInstruction field && field.opcode() == opcode
                    && field.owner().asInternalName().equals(owner) && field.name().equalsString(name)) {
                return index;
            }
        }
        throw new AssertionError("Missing field operation: " + owner + "." + name);
    }

    private static int callIndex(List<Instruction> instructions, String owner, String name) {
        for (int index = 0; index < instructions.size(); index++) {
            if (instructions.get(index) instanceof InvokeInstruction call
                    && call.owner().asInternalName().equals(owner) && call.name().equalsString(name)) {
                return index;
            }
        }
        throw new AssertionError("Missing call: " + owner + "." + name);
    }
}
