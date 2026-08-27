package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the narrow packet-producing surface used by the static Grim audit. */
final class GeneratedPacketSurfaceTest {
    @Test
    void helperUsesOnlyReviewedVanillaActionEntrypoints() throws IOException {
        Path sourceRoot = Path.of("src", "main", "java", "com", "example", "shieldhelper");
        List<Path> sources;
        try (var paths = Files.walk(sourceRoot)) {
            sources = paths.filter(path -> path.toString().endsWith(".java")).toList();
        }
        StringBuilder combined = new StringBuilder();
        for (Path source : sources) {
            combined.append(Files.readString(source)).append('\n');
        }
        String code = combined.toString();

        assertFalse(code.contains("new Serverbound"),
                "generated packets must keep using audited vanilla entrypoints");
        assertFalse(code.contains(".connection.send("),
                "the helper must observe rather than fabricate movement/input packets");
        assertEquals(1, occurrences(code, "this.gameMode.attack("));
        assertEquals(1, occurrences(code, "this.gameMode.useItemOn("));
        assertEquals(1, occurrences(code, "this.gameMode.releaseUsingItem("));
        assertEquals(1, occurrences(code, "setSelectedSlot("));

        assertTrue(code.contains("method = \"pickBlockOrEntity\""));
        assertTrue(code.contains("method = \"startDestroyBlock\""));
        assertTrue(code.contains("method = \"continueDestroyBlock\""));
        assertTrue(code.contains("method = \"startUseItem\""));
    }

    @Test
    void postWebBlockHandoffDropsTheCompletedWebsSilentLook() throws IOException {
        String code = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldSequenceController.java"
        ));
        int methodStart = code.indexOf("private void beginPostWebBlockAfterMovement");
        int methodEnd = code.indexOf("private boolean primePostWebBlock", methodStart);
        assertTrue(methodStart >= 0 && methodEnd > methodStart);

        String method = code.substring(methodStart, methodEnd);
        int reset = method.indexOf("this.webUseAwaitingMovementReset = false;");
        int stop = method.indexOf("SilentRotation.stop(this);");
        int prepare = method.indexOf("primePostWebBlock(player, config)");
        assertTrue(reset >= 0 && stop > reset && prepare > stop,
                "the final web's silent yaw must be released before barrier aim is prepared");
    }

    @Test
    void shieldTriggerRequiresTheActuallyActiveBlockingStack() throws IOException {
        String code = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldSequenceController.java"
        ));
        int methodStart = code.indexOf("private static boolean isBlocking");
        int methodEnd = code.indexOf("private static int findItem", methodStart);
        assertTrue(methodStart >= 0 && methodEnd > methodStart);

        String method = code.substring(methodStart, methodEnd);
        assertTrue(method.contains("getItemBlockingWith()"));
        assertFalse(method.contains("isUsingItem()"),
                "shield use intent must not bypass the vanilla block-delay check");
        assertFalse(method.contains("getUseItem()"),
                "only getItemBlockingWith may prove that the shield can currently block");
    }

    @Test
    void shieldDisableGateRejectsUnsynchronizedOrNonMeleeCases() throws IOException {
        String code = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldSequenceController.java"
        ));
        int methodStart = code.indexOf("private static boolean canDisableTargetShield");
        int methodEnd = code.indexOf("static boolean producesShieldDisableCooldown", methodStart);
        assertTrue(methodStart >= 0 && methodEnd > methodStart);

        String method = code.substring(methodStart, methodEnd);
        assertTrue(method.contains("attacker.isSpectator()"));
        assertTrue(method.contains("targetPlayer.isCreative()"));
        assertTrue(method.contains("DamageTypeTags.IS_PROJECTILE"));
    }

    @Test
    void everyGeneratedAttackUsesTheWorldOutlineOcclusionGate() throws IOException {
        String code = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldSequenceController.java"
        ));

        String trigger = code.substring(
                code.indexOf("public boolean handleAttack"),
                code.indexOf("public static boolean consumeSuppressedOuterAttackSwing")
        );
        String first = code.substring(
                code.indexOf("private void executeFirstAttack"),
                code.indexOf("private void executeStunAttack")
        );
        String stun = code.substring(
                code.indexOf("private void executeStunAttack"),
                code.indexOf("private boolean beginAimedAttack")
        );
        String aimed = code.substring(
                code.indexOf("private boolean isAimedAttackSynchronized"),
                code.indexOf("private void executeAimedAttack")
        );
        String rayGate = code.substring(
                code.indexOf("private boolean attackRayReachesTarget"),
                code.indexOf("static boolean entityHitPrecedesBlockHit")
        );

        assertTrue(trigger.contains("attackRayReachesTarget("));
        int initialGate = trigger.indexOf("if (!attackRayReachesTarget(");
        int initialGateEnd = trigger.indexOf("if (!usesSilentAim(config)", initialGate);
        String rejectedInitialRay = trigger.substring(initialGate, initialGateEnd);
        assertTrue(rejectedInitialRay.contains("this.suppressNextOuterAttackSwing = true;"));
        assertTrue(rejectedInitialRay.contains("return true;"),
                "a stale occluded EntityHitResult must not fall through to vanilla attack");
        assertTrue(first.contains("attackRayReachesTarget("));
        assertTrue(stun.contains("attackRayReachesTarget("));
        assertTrue(aimed.contains("attackRayReachesTarget("));
        assertTrue(rayGate.contains("ClipContext.Block.OUTLINE"));
        assertFalse(rayGate.contains("ClipContext.Block.COLLIDER"),
                "non-colliding outlines such as sugar cane must still block the attack ray");
    }

    @Test
    void connectionCleanupReleasesStaticWorldTrackers() throws IOException {
        String runtime = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldHelperRuntime.java"
        ));
        int cleanupStart = runtime.indexOf("public static void cancelPendingSequences()");
        int cleanupEnd = runtime.indexOf("public static void beforePlayerMovement", cleanupStart);
        assertTrue(cleanupStart >= 0 && cleanupEnd > cleanupStart);

        String cleanup = runtime.substring(cleanupStart, cleanupEnd);
        assertTrue(cleanup.contains("TargetMotionTracker.reset();"));
        assertTrue(cleanup.contains("PredictedSupportTracker.reset();"));
        assertTrue(cleanup.contains("PlacementRotationTracker.reset();"));
    }

    @Test
    void movingTargetWebDecisionsUseTheStartTickLocomotionSample() throws IOException {
        String runtime = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldHelperRuntime.java"
        ));
        assertTrue(runtime.contains(
                "ClientTickEvents.END_CLIENT_TICK.register(ShieldHelperRuntime::tick);"
        ));
        assertTrue(runtime.contains(
                "ClientTickEvents.START_CLIENT_TICK.register(TargetMotionTracker::tick);"
        ), "queued movement goals must be sampled before the local player's action tick");
        int tickStart = runtime.indexOf("private static void tick(Minecraft client)");
        int tickEnd = runtime.indexOf("private static void handleMacroToggleHotkey", tickStart);
        assertTrue(tickStart >= 0 && tickEnd > tickStart);
        assertFalse(runtime.substring(tickStart, tickEnd).contains("TargetMotionTracker.tick(client);"),
                "end-tick sampling is one action tick late for newly queued reversals");
        assertEquals(1, occurrences(runtime, "TargetMotionTracker::tick"),
                "remote interpolation must be sampled exactly once per client tick");

        String controller = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldSequenceController.java"
        ));
        int decisionStart = controller.indexOf("if (this.smartDoubleWebRequested)");
        int decisionEnd = controller.indexOf("this.secondWebStartAttempts++;", decisionStart);
        assertTrue(decisionStart >= 0 && decisionEnd > decisionStart);
        String decision = controller.substring(decisionStart, decisionEnd);
        assertEquals(1, occurrences(
                decision,
                "TargetMotionTracker.snapshot(this.target)"
        ), "velocity and interpolation goal must come from one coherent sample");
        assertTrue(decision.contains("targetMotion.feetPosition().subtract(renderedTargetFeet)"));
        assertEquals(2, occurrences(decision, "trackedTargetBox,"),
                "both smart-spending branches must assess the latest server-goal box");
        assertEquals(2, occurrences(decision, "targetMotion.velocity(),"));
        assertFalse(decision.contains("this.target.getDeltaMovement()"),
                "ordinary remote walking does not update LivingEntity delta movement");

        int feetBlockStart = controller.indexOf(
                "private static BlockPos targetFeetBlock(LivingEntity target)"
        );
        int feetBlockEnd = controller.indexOf("\n    }", feetBlockStart);
        assertTrue(feetBlockStart >= 0 && feetBlockEnd > feetBlockStart);
        String feetBlock = controller.substring(feetBlockStart, feetBlockEnd);
        assertTrue(feetBlock.contains("TargetMotionTracker.snapshot(target).feetPosition()"),
                "cell-cross replanning must use the latest interpolation goal, not rendered lag");
        assertFalse(feetBlock.contains("target.getX()"));
    }

    @Test
    void movingPlayerAimPredictsTheSameSilentCorrectedInputUsedByPhysics() throws IOException {
        String controller = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldSequenceController.java"
        ));
        int refreshStart = controller.indexOf(
                "private boolean refreshPlacementRotationForUpcomingMovement("
        );
        int predictorStart = controller.indexOf(
                "private Vec3 predictUpcomingLocalMovement(", refreshStart
        );
        int predictorEnd = controller.indexOf(
                "private boolean isVanillaWebSynchronized(", predictorStart
        );
        assertTrue(refreshStart >= 0 && predictorStart > refreshStart
                && predictorEnd > predictorStart);

        String refresh = controller.substring(refreshStart, predictorStart);
        assertTrue(refresh.contains("RotationMath.stepToward("));
        assertTrue(refresh.contains("upcomingRotation.yaw()"),
                "eye prediction must use the rotation that will be sent this movement tick");

        String predictor = controller.substring(predictorStart, predictorEnd);
        assertTrue(predictor.contains("RotationMath.correctMovement("),
                "silent movement prediction must match the correction applied before physics");
        assertTrue(predictor.contains("player.input.keyPresses"));
        assertTrue(predictor.contains("upcomingYaw"));
    }

    @Test
    void shieldDisableUsesActualItemUseAndStartsReadyWorkBeforePhysics() throws IOException {
        String controller = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldSequenceController.java"
        ));
        int sequenceStart = controller.indexOf("private void startSequence(");
        int advanceStart = controller.indexOf("private void advanceReady(", sequenceStart);
        assertTrue(sequenceStart >= 0 && advanceStart > sequenceStart);
        String sequence = controller.substring(sequenceStart, advanceStart);
        assertTrue(sequence.contains("if (player.isUsingItem())"));
        assertFalse(sequence.contains("options.keyUse.isDown()"),
                "held right click without active item use must not add a release tick");

        int headStart = controller.indexOf("public static void beforePlayerTick(");
        int headEnd = controller.indexOf("public static void cancelActive()", headStart);
        assertTrue(headStart >= 0 && headEnd > headStart);
        String head = controller.substring(headStart, headEnd);
        assertTrue(head.contains("controller.state == State.WAITING_TO_SWAP"));
        assertTrue(head.contains("shouldRunFirstAttackBeforePhysics("));
        assertTrue(head.contains("controller.executeSwap(now);"));
        assertTrue(head.contains("controller.executeFirstAttack(now);"));
    }

    @Test
    void movingPlayerRayMissRequeuesInsteadOfFinishingTheWebAttempt() throws IOException {
        String controller = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldSequenceController.java"
        ));
        int executeStart = controller.indexOf("private void executeVanillaWeb(");
        int retryStart = controller.indexOf("private boolean retryVanillaWebAfterRayMiss(");
        int retryEnd = controller.indexOf("private int currentPredictionSequence()", retryStart);
        assertTrue(executeStart >= 0 && retryStart > executeStart && retryEnd > retryStart);

        String execute = controller.substring(executeStart, retryStart);
        int exactRay = execute.indexOf("this.webPlacementPlanner.exactCameraHit(");
        int marksRetry = execute.indexOf("placementRetryNeeded = true;", exactRay);
        int invokesRetry = execute.indexOf("retryVanillaWebAfterRayMiss(", marksRetry);
        int finishesAttempt = execute.indexOf("finishAfterWeb(", invokesRetry);
        assertTrue(exactRay >= 0 && marksRetry > exactRay && invokesRetry > marksRetry
                        && finishesAttempt > invokesRetry,
                "a translated-eye ray miss must retry before any completion path");

        String retry = controller.substring(retryStart, retryEnd);
        int clearsExecutingPending = retry.indexOf("VanillaWebInteraction.stop(this);");
        int installsReplacement = retry.indexOf("primeStunWeb(", clearsExecutingPending);
        assertTrue(clearsExecutingPending >= 0 && installsReplacement > clearsExecutingPending,
                "the executing Pending must be replaced without its final clear deleting the retry");
    }

    @Test
    void deferredReleaseAndMovementCorrectionRevalidateTheirLiveContext() throws IOException {
        String code = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "client",
                "ShieldSequenceController.java"
        ));

        String release = code.substring(
                code.indexOf("private void executeReleaseUse"),
                code.indexOf("private void executeSwap")
        );
        int continuationGate = release.indexOf("canContinue(player, this.target, config)");
        int shieldGate = release.indexOf("canDisableTargetShieldInSlot(");
        int occlusionGate = release.indexOf("attackRayReachesTarget(");
        int releaseCall = release.indexOf("this.gameMode.releaseUsingItem(player)");
        assertTrue(continuationGate >= 0 && shieldGate > continuationGate
                        && occlusionGate > shieldGate && releaseCall > occlusionGate,
                "target, shield, and world ray must be checked before releasing the user's item");

        String correction = code.substring(
                code.indexOf("private void prepareFastStunMovementInternal"),
                code.indexOf("private void restoreFastStunMovementInternal")
        );
        assertTrue(correction.contains("player.isPassenger()"),
                "mounting mid-sequence must not rewrite vehicle steering input");

        String mixin = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "mixin",
                "LocalPlayerSilentRotationMixin.java"
        ));
        int passengerGate = mixin.indexOf("!player.isPassenger()");
        int applyRotation = mixin.indexOf("SilentRotation.apply(player)");
        assertTrue(passengerGate >= 0 && applyRotation > passengerGate,
                "mounting mid-sequence must not alter the passenger rotation packet");
    }

    private static int occurrences(String value, String needle) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }
}
