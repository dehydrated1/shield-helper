package com.example.shieldhelper.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ShieldHelperStunLiteBridgeTest {
    @AfterEach
    void releaseTestRequest() {
        new ShieldHelperStunLiteBridge(() -> true).test(false);
    }

    @Test
    void requestSuspendsNewSequencesBeforeCleanupAndWaitsForReadiness() {
        AtomicBoolean cleanupReady = new AtomicBoolean(false);
        AtomicInteger polls = new AtomicInteger();
        Predicate<Boolean> bridge = new ShieldHelperStunLiteBridge(() -> {
            assertTrue(ShieldHelperStunLiteBridge.isRequested());
            polls.incrementAndGet();
            return cleanupReady.get();
        });

        assertFalse(bridge.test(true));
        assertTrue(ShieldHelperStunLiteBridge.isRequested());
        assertFalse(bridge.test(true));
        cleanupReady.set(true);
        assertTrue(bridge.test(true));
        assertTrue(ShieldHelperStunLiteBridge.isRequested());
        assertEquals(3, polls.get());
    }

    @Test
    void releaseDoesNotRunCleanupOrToggleAnyPersistentFeatureState() {
        AtomicInteger polls = new AtomicInteger();
        ShieldHelperStunLiteBridge bridge = new ShieldHelperStunLiteBridge(() -> {
            polls.incrementAndGet();
            return false;
        });

        assertFalse(bridge.test(true));
        assertTrue(bridge.test(false));
        assertFalse(ShieldHelperStunLiteBridge.isRequested());
        assertEquals(1, polls.get());
        assertTrue(bridge.test(null));
        assertFalse(ShieldHelperStunLiteBridge.isRequested());
        assertEquals(1, polls.get());
    }

    @Test
    void entrypointInstancesShareTheSameSuspensionState() {
        ShieldHelperStunLiteBridge first = new ShieldHelperStunLiteBridge(() -> true);
        ShieldHelperStunLiteBridge second = new ShieldHelperStunLiteBridge(() -> true);
        assertTrue(first.test(true));
        assertTrue(ShieldHelperStunLiteBridge.isRequested());
        assertTrue(second.test(false));
        assertFalse(ShieldHelperStunLiteBridge.isRequested());
    }

    @Test
    void failedCleanupDoesNotAllowFullAutomationToRestart() {
        ShieldHelperStunLiteBridge bridge = new ShieldHelperStunLiteBridge(() -> {
            throw new IllegalStateException("cleanup failed");
        });
        assertThrows(IllegalStateException.class, () -> bridge.test(true));
        assertTrue(ShieldHelperStunLiteBridge.isRequested());
    }

    @Test
    void everyUnfinishedSequenceRefusesHandoffEvenWithoutOtherOwnership() {
        for (ShieldSequenceController.State state : ShieldSequenceController.State.values()) {
            assertEquals(state == ShieldSequenceController.State.IDLE,
                    ShieldSequenceController.readyForStunLiteHandoff(state,
                            false, false, false, false, false, false, false, false),
                    state.name());
        }
    }

    @Test
    void anyRemainingCleanupInputOrRotationOwnershipRefusesHandoff() {
        for (int mask = 0; mask < 256; mask++) {
            assertEquals(mask == 0, ShieldSequenceController.readyForStunLiteHandoff(
                    ShieldSequenceController.State.IDLE,
                    (mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0,
                    (mask & 8) != 0, (mask & 16) != 0, (mask & 32) != 0,
                    (mask & 64) != 0, (mask & 128) != 0), "ownership mask " + mask);
        }
    }

    @Test
    void requestedOwnershipPassesManualUseAttackAndOuterSwingWithoutBlocking() {
        new ShieldHelperStunLiteBridge(() -> false).test(true);
        assertFalse(ShieldSequenceController.blocksManualUse(null));
        assertFalse(ShieldSequenceController.blocksManualAttack(null));
        assertFalse(ShieldSequenceController.consumeSuppressedOuterAttackSwing(null));
    }

    @Test
    void metadataExportsOnlyAnOptionalJdkInterfaceBridge() throws IOException {
        var metadata = JsonParser.parseString(Files.readString(Path.of(
                "src", "main", "resources", "fabric.mod.json"))).getAsJsonObject();
        var entry = metadata.getAsJsonObject("entrypoints")
                .getAsJsonArray("stun-lite:attack-owner-v1");
        assertEquals(1, entry.size());
        assertEquals(ShieldHelperStunLiteBridge.class.getName(), entry.get(0).getAsString());
        assertFalse(metadata.getAsJsonObject("depends").has("stun-lite"));
        assertTrue(Predicate.class.isAssignableFrom(ShieldHelperStunLiteBridge.class));
    }

    @Test
    void suspensionGatePrecedesActivationAndStartValidationRemainsDefensive() throws IOException {
        String code = controllerSource();
        String attack = method(code, "public boolean handleAttack", "private boolean interruptForManualInput");
        assertTrue(attack.indexOf("this.syntheticAttack")
                < attack.indexOf("ShieldHelperStunLiteBridge.isRequested()"));
        assertTrue(attack.indexOf("ShieldHelperStunLiteBridge.isRequested()")
                < attack.indexOf("activate();"));
        assertTrue(method(code, "private boolean canStart", "private boolean canRunAttackStage")
                .contains("ShieldHelperStunLiteBridge.isRequested()"));
    }

    @Test
    void handoffUsesExistingSafeRestoreAndDoesNotForceMovementOrRotationCleanup() throws IOException {
        String handoff = method(controllerSource(),
                "public static boolean yieldForStunLite", "static boolean readyForStunLiteHandoff");
        assertTrue(handoff.contains("interruptForManualInput(controller.minecraft.player, true)"));
        assertTrue(handoff.contains("controller.fastStunOriginalInput != null"));
        assertTrue(handoff.contains("SilentRotation.active()"));
        assertTrue(handoff.contains("VanillaWebInteraction.hasPendingInteraction()"));
        assertFalse(handoff.contains("restoreFastStunMovementInternal("));
        assertFalse(handoff.contains("SilentRotation.stop("));
        assertFalse(handoff.contains("selectSlot("));

        String bridge = Files.readString(Path.of("src", "main", "java", "com", "example",
                "shieldhelper", "client", "ShieldHelperStunLiteBridge.java"));
        assertFalse(bridge.contains("ShieldHelperConfig"));
        assertFalse(bridge.contains(".enabled ="));
        assertFalse(bridge.contains(".save("));
    }

    @Test
    void packetObserverOnlyAttributesGeneratedAttacksToTheFullModsSyntheticCall() throws IOException {
        String code = controllerSource();
        String attackObserver = method(code, "private static void onOutboundEntityAttack",
                "private static void onOutboundMainHandSwing");
        assertTrue(attackObserver.contains("controller.syntheticAttack"));
        String cleanup = method(code, "private void finishSequence", "private record PendingShieldClick");
        assertTrue(cleanup.contains("this.attackPacketSentThisAction = false;"));
        assertTrue(cleanup.contains("this.suppressNextOuterAttackSwing = false;"));
        assertTrue(cleanup.contains("this.allowNextOuterAttackSwing = false;"));
    }

    private static String controllerSource() throws IOException {
        return Files.readString(Path.of("src", "main", "java", "com", "example",
                "shieldhelper", "client", "ShieldSequenceController.java"));
    }

    private static String method(String source, String first, String next) {
        int start = source.indexOf(first);
        int end = source.indexOf(next, start);
        assertTrue(start >= 0 && end > start);
        return source.substring(start, end);
    }
}
