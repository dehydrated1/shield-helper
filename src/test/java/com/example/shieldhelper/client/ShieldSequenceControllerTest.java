package com.example.shieldhelper.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ShieldSequenceControllerTest {
    @Test
    void convertsConfiguredMillisecondsToMonotonicDeadlines() {
        long now = 4_000_000_000L;

        assertEquals(now, ShieldSequenceController.deadline(now, 0));
        assertEquals(now, ShieldSequenceController.deadline(now, -50));
        assertEquals(now + 50_000_000L, ShieldSequenceController.deadline(now, 50));
    }

    @Test
    void stunDoubleClickUsesTheFirstMovementBoundaryWithinItsFiftyMillisecondCap() {
        assertEquals(0, ShieldSequenceController.capStunDoubleClickDelay(-1));
        assertEquals(25, ShieldSequenceController.capStunDoubleClickDelay(25));
        assertEquals(50, ShieldSequenceController.capStunDoubleClickDelay(75));

        assertFalse(ShieldSequenceController.transitionReady(
                true, 40L, 50L, 9L, 10L
        ));
        assertTrue(ShieldSequenceController.transitionReady(
                true, 40L, 50L, 10L, 10L
        ));
        assertFalse(ShieldSequenceController.transitionReady(
                false, 40L, 50L, 10L, 10L
        ));
        assertTrue(ShieldSequenceController.transitionReady(
                false, 50L, 50L, 10L, 10L
        ));

        // At LocalPlayer.tick HEAD, movement tick 9 means tick 9 completed and
        // tick 10 is about to run. The stun can therefore attack before tick 10
        // physics without collapsing the required prior movement boundary.
        assertFalse(ShieldSequenceController.transitionReadyForUpcomingMovement(
                true, 40L, 50L, 8L, 10L
        ));
        assertTrue(ShieldSequenceController.transitionReadyForUpcomingMovement(
                true, 40L, 50L, 9L, 10L
        ));
    }

    @Test
    void webInteractionWaitsForAClearingMovementBeforeRestore() {
        assertEquals(2, ShieldSequenceController.webRestoreMovementTicks(true));
        assertEquals(1, ShieldSequenceController.webRestoreMovementTicks(false));
    }

    @Test
    void usedReplanSurvivesAnotherCellCrossingWhileStillValid() {
        assertTrue(ShieldSequenceController.keepsCurrentWebPlan(true, true, true));
        assertTrue(ShieldSequenceController.keepsCurrentWebPlan(false, false, true));
        assertFalse(ShieldSequenceController.keepsCurrentWebPlan(true, false, true));
        assertFalse(ShieldSequenceController.keepsCurrentWebPlan(true, true, false));
    }

    @Test
    void inlineFirstHitWaitsUntilAfterTheUpcomingMovement() {
        assertEquals(42L, ShieldSequenceController.deferPastUpcomingMovement(40L, 41L));
        assertEquals(40L, ShieldSequenceController.deferPastUpcomingMovement(40L, 40L));
    }

    @Test
    void aggressiveModesUseTheGuaranteedImmediateAxeHit() {
        assertTrue(ShieldSequenceController.usesImmediateFirstAttack(true, false));
        assertTrue(ShieldSequenceController.usesImmediateFirstAttack(false, true));
        assertTrue(ShieldSequenceController.usesImmediateFirstAttack(true, true));
        assertFalse(ShieldSequenceController.usesImmediateFirstAttack(false, false));
        assertFalse(ShieldSequenceController.shouldSendImmediateFirstSwing(true));
        assertTrue(ShieldSequenceController.shouldSendImmediateFirstSwing(false));
    }

    @Test
    void onlyTheInlineGeneratedAttackOwnsTheOuterVanillaSwing() {
        assertFalse(ShieldSequenceController.shouldSuppressOuterAttackSwing(
                true, true, false
        ));
        assertTrue(ShieldSequenceController.shouldSuppressOuterAttackSwing(
                true, false, false
        ));
        assertTrue(ShieldSequenceController.shouldSuppressOuterAttackSwing(
                false, false, true
        ));
        assertFalse(ShieldSequenceController.shouldSuppressOuterAttackSwing(
                false, false, false
        ));
    }

    @Test
    void aPostSendAttackFailureStillOwnsItsRequiredSwing() {
        assertFalse(ShieldSequenceController.shouldSwingAfterAttackFailure(false, false));
        assertTrue(ShieldSequenceController.shouldSwingAfterAttackFailure(true, false));
        assertFalse(ShieldSequenceController.shouldSwingAfterAttackFailure(true, true));
    }

    @Test
    void outerSwingRepairIsScopedAndCannotDuplicateAnObservedSwing() {
        assertTrue(ShieldSequenceController.shouldRepairOuterAttackSwing(
                true, true, true, false
        ));
        assertFalse(ShieldSequenceController.shouldRepairOuterAttackSwing(
                false, true, true, false
        ));
        assertFalse(ShieldSequenceController.shouldRepairOuterAttackSwing(
                true, false, true, false
        ));
        assertFalse(ShieldSequenceController.shouldRepairOuterAttackSwing(
                true, true, true, true
        ));
    }

    @Test
    void failedLocalPlacementDoesNotSkipGrimsExpectedSequenceId() {
        assertTrue(ShieldSequenceController.rollsBackSkippedPrediction(7, 8, false));
        assertFalse(ShieldSequenceController.rollsBackSkippedPrediction(7, 8, true));
        assertFalse(ShieldSequenceController.rollsBackSkippedPrediction(7, 7, false));
        assertFalse(ShieldSequenceController.rollsBackSkippedPrediction(-1, 0, false));
    }

    @Test
    void deferredImmediateFirstAttackRunsOnlyAtPrePhysicsHead() {
        assertTrue(ShieldSequenceController.shouldRunImmediateFirstAttackBeforePhysics(
                ShieldSequenceController.State.WAITING_TO_ATTACK,
                true,
                false
        ));
        assertFalse(ShieldSequenceController.shouldRunImmediateFirstAttackBeforePhysics(
                ShieldSequenceController.State.WAITING_TO_ATTACK,
                true,
                true
        ));
        assertFalse(ShieldSequenceController.shouldRunImmediateFirstAttackBeforePhysics(
                ShieldSequenceController.State.WAITING_TO_ATTACK,
                false,
                false
        ));
        for (ShieldSequenceController.State state : ShieldSequenceController.State.values()) {
            if (state != ShieldSequenceController.State.WAITING_TO_ATTACK) {
                assertFalse(ShieldSequenceController.shouldRunImmediateFirstAttackBeforePhysics(
                        state,
                        true,
                        false
                ));
            }
        }
    }

    @Test
    void deferredImmediateFirstAttackStillRequiresAPublishedTargetRay() {
        assertTrue(ShieldSequenceController.canSendImmediateFirstAttack(true, false));
        assertTrue(ShieldSequenceController.canSendImmediateFirstAttack(false, true));
        assertFalse(ShieldSequenceController.canSendImmediateFirstAttack(false, false));
        assertTrue(ShieldSequenceController.holdsPublishedRotationForImmediateFirst(
                true, false
        ));
        assertFalse(ShieldSequenceController.holdsPublishedRotationForImmediateFirst(
                true, true
        ));
        assertFalse(ShieldSequenceController.holdsPublishedRotationForImmediateFirst(
                false, false
        ));
        assertFalse(ShieldSequenceController.refreshesFirstAttackTickStartRange(10L, 10L));
        assertTrue(ShieldSequenceController.refreshesFirstAttackTickStartRange(10L, 11L));
    }

    @Test
    void attackRestoreWaitsForTheMovementThatClearsItsActionState() {
        assertTrue(ShieldSequenceController.waitsForAttackMovementBeforeRestore(
                ShieldSequenceController.State.WAITING_TO_RESTORE,
                true
        ));
        assertFalse(ShieldSequenceController.waitsForAttackMovementBeforeRestore(
                ShieldSequenceController.State.WAITING_TO_RESTORE,
                false
        ));
        assertFalse(ShieldSequenceController.waitsForAttackMovementBeforeRestore(
                ShieldSequenceController.State.WAITING_TO_STUN,
                true
        ));
    }

    @Test
    void pendingSilentActionsKeepTheirPublishedRotationUntilTheNextTick() {
        assertTrue(ShieldSequenceController.preservesSilentRotationAtTickEnd(
                ShieldSequenceController.State.WAITING_TO_STUN
        ));
        assertTrue(ShieldSequenceController.preservesSilentRotationAtTickEnd(
                ShieldSequenceController.State.WAITING_FOR_ATTACK_INPUT
        ));
        assertTrue(ShieldSequenceController.preservesSilentRotationAtTickEnd(
                ShieldSequenceController.State.WAITING_FOR_WEB_INPUT
        ));
        assertFalse(ShieldSequenceController.preservesSilentRotationAtTickEnd(
                ShieldSequenceController.State.WAITING_TO_RESTORE
        ));
    }

    @Test
    void releasedUseNeedsExactlyOneCleanTickBeforeTheAxeHit() {
        assertEquals(1, ShieldSequenceController.releaseSettleMovementTicks());
    }

    @Test
    void armedSuperWebPlanIsNotInvalidatedOnItsActionTick() {
        assertTrue(ShieldSequenceController.keepsArmedSuperWebPlan(true, true, true));
        assertFalse(ShieldSequenceController.keepsArmedSuperWebPlan(false, true, true));
        assertFalse(ShieldSequenceController.keepsArmedSuperWebPlan(true, false, true));
        assertFalse(ShieldSequenceController.keepsArmedSuperWebPlan(true, true, false));
    }

    @Test
    void abortDoesNotRestoreAcrossAnUnclearedAttackOrUse() {
        assertTrue(ShieldSequenceController.canRestoreImmediatelyOnAbort(false, false, false));
        assertFalse(ShieldSequenceController.canRestoreImmediatelyOnAbort(true, false, false));
        assertFalse(ShieldSequenceController.canRestoreImmediatelyOnAbort(false, true, false));
        assertFalse(ShieldSequenceController.canRestoreImmediatelyOnAbort(false, false, true));
    }

    @Test
    void doubleWebRecoveryIsBoundedToTheFirstAttempt() {
        assertTrue(ShieldSequenceController.shouldScheduleSecondWeb(true, 1, true));
        assertFalse(ShieldSequenceController.shouldScheduleSecondWeb(false, 1, true));
        assertFalse(ShieldSequenceController.shouldScheduleSecondWeb(true, 2, true));
        assertFalse(ShieldSequenceController.shouldScheduleSecondWeb(true, 1, false));
    }

    @Test
    void secondWebDoesNotTrustAnUnconfirmedFirstPlacementAsSupport() {
        BlockPos firstWebPos = new BlockPos(2, 64, 3);
        BlockPos unrelatedSupport = firstWebPos.below();

        assertTrue(ShieldSequenceController.isWebSupportSafeForAttempt(
                1, firstWebPos, firstWebPos, false
        ));
        assertTrue(ShieldSequenceController.isWebSupportSafeForAttempt(
                2, unrelatedSupport, firstWebPos, false
        ));
        assertTrue(ShieldSequenceController.isWebSupportSafeForAttempt(
                2, firstWebPos, firstWebPos, true
        ));
        assertFalse(ShieldSequenceController.isWebSupportSafeForAttempt(
                2, firstWebPos, firstWebPos, false
        ));

        assertTrue(ShieldSequenceController.isCobwebSupportTrusted(
                false, 1, unrelatedSupport, null, false
        ));
        assertFalse(ShieldSequenceController.isCobwebSupportTrusted(
                true, 1, firstWebPos, null, false
        ));
        assertFalse(ShieldSequenceController.isCobwebSupportTrusted(
                true, 2, firstWebPos, firstWebPos, false
        ));
        assertTrue(ShieldSequenceController.isCobwebSupportTrusted(
                true, 2, firstWebPos, firstWebPos, true
        ));
    }

    @Test
    void blockPredictionAcknowledgementMayCumulativelyConfirmThePlacement() {
        assertTrue(ShieldSequenceController.acknowledgesPrediction(12, 12));
        assertTrue(ShieldSequenceController.acknowledgesPrediction(13, 12));
        assertFalse(ShieldSequenceController.acknowledgesPrediction(11, 12));
        assertFalse(ShieldSequenceController.acknowledgesPrediction(12, -1));
    }

    @Test
    void smartModeStabilizesSecureWebsButDoesNotDelayObservedEscapes() {
        assertTrue(ShieldSequenceController.waitsForSmartConfirmation(
                true, true, false, true, true, 1, 1, 3, 2, false
        ));
        assertFalse(ShieldSequenceController.waitsForSmartConfirmation(
                true, true, true, true, true, 1, 1, 3, 2, true
        ));
        assertFalse(ShieldSequenceController.waitsForSmartConfirmation(
                true, true, false, true, false, 1, 1, 3, 2, true
        ));
        assertTrue(ShieldSequenceController.waitsForSmartConfirmation(
                true, true, false, true, true, 2, 2, 6, 2, true
        ));
        assertFalse(ShieldSequenceController.waitsForSmartConfirmation(
                true, true, false, true, true, 6, 6, 6, 2, true
        ));
    }

    @Test
    void smartModeGivesMissingSentWebsABoundedConfirmationGrace() {
        assertTrue(ShieldSequenceController.waitsForSmartConfirmation(
                true, true, false, false, false, 2, 0, 3, 2, false
        ));
        assertFalse(ShieldSequenceController.waitsForSmartConfirmation(
                true, true, false, false, false, 3, 0, 3, 2, false
        ));
        assertFalse(ShieldSequenceController.waitsForSmartConfirmation(
                true, false, false, false, false, 1, 0, 3, 2, false
        ));
        assertFalse(ShieldSequenceController.waitsForSmartConfirmation(
                false, true, false, false, false, 1, 0, 3, 2, false
        ));
    }

    @Test
    void stagedAttackRequiresThePublishedRotationRayToCrossTheTarget() {
        Vec3 eye = new Vec3(0.0D, 1.0D, 0.0D);
        AABB target = new AABB(-0.3D, 0.5D, 2.0D, 0.3D, 1.5D, 2.6D);

        assertTrue(ShieldSequenceController.rotationIntersectsTarget(
                eye, target, new RotationMath.Rotation(0.0F, 0.0F), 3.0D
        ));
        assertFalse(ShieldSequenceController.rotationIntersectsTarget(
                eye, target, new RotationMath.Rotation(90.0F, 0.0F), 3.0D
        ));
        assertFalse(ShieldSequenceController.rotationIntersectsTarget(
                eye, target, new RotationMath.Rotation(0.0F, 0.0F), 1.0D
        ));
    }

    @Test
    void regularQueuedAttackRequiresTheCurrentVisibleRayToStillCrossTheTarget() {
        Vec3 publishedEye = new Vec3(0.0D, 1.0D, 0.0D);
        AABB target = new AABB(-0.3D, 0.5D, 2.0D, 0.3D, 1.5D, 2.6D);
        RotationMath.Rotation onTarget = new RotationMath.Rotation(0.0F, 0.0F);
        RotationMath.Rotation movedCamera = new RotationMath.Rotation(90.0F, 0.0F);

        assertTrue(ShieldSequenceController.currentVisibleAttackRayIsSafe(
                false, publishedEye, target, onTarget, 3.0D
        ));
        assertFalse(ShieldSequenceController.currentVisibleAttackRayIsSafe(
                false, publishedEye, target, movedCamera, 3.0D
        ));
        assertTrue(ShieldSequenceController.currentVisibleAttackRayIsSafe(
                true, publishedEye, target, movedCamera, 3.0D
        ));
    }

    @Test
    void customAttackRangeComponentsConservativelyCapSwappedWeaponReach() {
        assertEquals(1.95D, ShieldSequenceController.conservativeAttackReach(
                4.5D, 4.0D, Double.NaN, 2.0D
        ), 0.0001D);
        assertEquals(2.95D, ShieldSequenceController.conservativeAttackReach(
                4.5D, 4.0D, 3.5D, 3.0D
        ), 0.0001D);
        assertEquals(3.45D, ShieldSequenceController.conservativeAttackReach(
                4.5D, 4.0D, 3.5D, Double.NaN
        ), 0.0001D);
        assertEquals(0.0D, ShieldSequenceController.conservativeAttackReach(
                Double.NaN, 4.0D, 3.5D, 3.0D
        ));
    }

    @Test
    void heldItemsThatChangeMovementPredictionAreRejected() {
        assertTrue(ShieldSequenceController.isMovementAffectingAttributePath(
                "movement_speed"
        ));
        assertTrue(ShieldSequenceController.isMovementAffectingAttributePath(
                "gravity"
        ));
        assertTrue(ShieldSequenceController.isMovementAffectingAttributePath(
                "knockback_resistance"
        ));
        assertFalse(ShieldSequenceController.isMovementAffectingAttributePath(
                "attack_damage"
        ));
        assertFalse(ShieldSequenceController.isMovementAffectingAttributePath(
                "block_interaction_range"
        ));
        assertTrue(ShieldSequenceController.isMovementAffectingAttributePath(
                "custom_locomotion"
        ));
    }

    @Test
    void recoveryExcludesAFirstBlockOnlyAfterAnInteractionWasSent() {
        BlockPos webPos = new BlockPos(2, 64, 3);
        WebPlacementPlanner.Plan plan = new WebPlacementPlanner.Plan(
                webPos,
                new BlockHitResult(
                        new Vec3(2.5D, 64.0D, 3.5D),
                        Direction.UP,
                        webPos.below(),
                        false
                ),
                new RotationMath.Rotation(15.0F, 20.0F)
        );

        assertEquals(webPos, ShieldSequenceController.recoveryExclusion(plan, true));
        assertNull(ShieldSequenceController.recoveryExclusion(plan, false));
        assertNull(ShieldSequenceController.recoveryExclusion(null, true));
    }

    @Test
    void sentWebRecoveryRequiresGenuinelyDifferentPlacementGeometry() {
        BlockPos webPos = new BlockPos(2, 64, 3);
        BlockHitResult firstHit = new BlockHitResult(
                new Vec3(2.5D, 64.0D, 3.5D),
                Direction.UP,
                webPos.below(),
                false
        );
        WebPlacementPlanner.Plan first = new WebPlacementPlanner.Plan(
                webPos,
                firstHit,
                new RotationMath.Rotation(15.0F, 20.0F)
        );
        WebPlacementPlanner.Plan exactReplay = new WebPlacementPlanner.Plan(
                webPos,
                firstHit,
                new RotationMath.Rotation(25.0F, 10.0F)
        );
        WebPlacementPlanner.Plan alternateSample = new WebPlacementPlanner.Plan(
                webPos,
                new BlockHitResult(
                        new Vec3(2.7D, 64.0D, 3.5D),
                        Direction.UP,
                        webPos.below(),
                        false
                ),
                new RotationMath.Rotation(16.0F, 20.0F)
        );

        assertFalse(ShieldSequenceController.distinctWebGeometry(exactReplay, first));
        assertTrue(ShieldSequenceController.distinctWebGeometry(alternateSample, first));
    }

    @Test
    void repeatedPlacementYawStepIsRejectedUnlessItIsAtMostTwoDegrees() {
        double mouseStep = RotationMath.mouseStepDegrees(0.5D);

        assertFalse(ShieldSequenceController.isPlacementYawStepSafe(
                12.0D, 12.0D, mouseStep
        ));
        assertTrue(ShieldSequenceController.isPlacementYawStepSafe(
                12.0D, 12.0D + mouseStep, mouseStep
        ));
        assertTrue(ShieldSequenceController.isPlacementYawStepSafe(
                12.0D, 2.0D, mouseStep
        ));
    }

    @Test
    void publishedYawStepUsesTheWholeSentRotationAndRetainsItWithoutARotationPacket() {
        assertEquals(35.0D, ShieldSequenceController.publishedYawStep(
                12.0D, 10.0F, 5.0F, 45.0F, 8.0F
        ), 0.0001D);
        assertEquals(340.0D, ShieldSequenceController.publishedYawStep(
                12.0D, 170.0F, 5.0F, -170.0F, 8.0F
        ), 0.0001D);
        assertEquals(0.0D, ShieldSequenceController.publishedYawStep(
                12.0D, 10.0F, 5.0F, 10.0F, 8.0F
        ), 0.0001D);
        assertEquals(12.0D, ShieldSequenceController.publishedYawStep(
                12.0D, 10.0F, 5.0F, 10.0F, 5.0F
        ), 0.0001D);
        assertEquals(
                ShieldSequenceController.publishedYawStep(
                        0.0D, 1_000_000.0F, 0.0F, 0.01F, 0.0F
                ),
                ShieldSequenceController.publishedYawStep(
                        0.0D, 1_000_000.0F, 0.0F, 0.02F, 0.0F
                ),
                "Controller tracking must use Grim's float subtraction"
        );
    }

    @Test
    void placementUsesTheLatestObservedPacketDeltaAtActionTime() {
        assertEquals(8.0D, ShieldSequenceController.currentPlacementYawStep(
                8.0D, 10.0D
        ));
        assertEquals(10.0D, ShieldSequenceController.currentPlacementYawStep(
                Double.NaN, 10.0D
        ));
    }

    @Test
    void rawMovementInvalidatesArmedActionsButVanillaSendPositionDoesNot() {
        assertTrue(ShieldSequenceController.shouldInvalidateForUnexpectedMovement(
                false, true, ShieldSequenceController.State.WAITING_FOR_ATTACK_INPUT
        ));
        assertTrue(ShieldSequenceController.shouldInvalidateForUnexpectedMovement(
                false, true, ShieldSequenceController.State.WAITING_FOR_WEB_INPUT
        ));
        assertFalse(ShieldSequenceController.shouldInvalidateForUnexpectedMovement(
                true, true, ShieldSequenceController.State.WAITING_FOR_WEB_INPUT
        ));
        assertFalse(ShieldSequenceController.shouldInvalidateForUnexpectedMovement(
                false, false, ShieldSequenceController.State.WAITING_FOR_WEB_INPUT
        ));
        assertFalse(ShieldSequenceController.shouldInvalidateForUnexpectedMovement(
                false, true, ShieldSequenceController.State.IDLE
        ));
    }

    @Test
    void unexpectedMovementStopsReentrantActionsAndRestoresAtASafeHeadBoundary() {
        assertTrue(ShieldSequenceController.actionContinuationAllowed(false, 7L, 7L));
        assertFalse(ShieldSequenceController.actionContinuationAllowed(true, 7L, 7L));
        assertFalse(ShieldSequenceController.actionContinuationAllowed(false, 7L, 8L));
        assertFalse(ShieldSequenceController.shouldRefreshUnexpectedMovementGate(true, true));
        assertTrue(ShieldSequenceController.shouldRefreshUnexpectedMovementGate(false, true));
        assertTrue(ShieldSequenceController.shouldRefreshUnexpectedMovementGate(true, false));

        assertFalse(ShieldSequenceController.shouldRunUnexpectedMovementRestore(
                true,
                ShieldSequenceController.State.WAITING_TO_RESTORE,
                100L,
                100L,
                11L,
                12L
        ));
        assertTrue(ShieldSequenceController.shouldRunUnexpectedMovementRestore(
                true,
                ShieldSequenceController.State.WAITING_TO_RESTORE,
                100L,
                100L,
                12L,
                12L
        ));
        assertFalse(ShieldSequenceController.shouldRunUnexpectedMovementRestore(
                false,
                ShieldSequenceController.State.WAITING_TO_RESTORE,
                100L,
                100L,
                12L,
                12L
        ));
        assertFalse(ShieldSequenceController.shouldRunUnexpectedMovementRestore(
                true,
                ShieldSequenceController.State.WAITING_FOR_ATTACK_INPUT,
                100L,
                100L,
                12L,
                12L
        ));
    }
}
