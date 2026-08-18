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
        assertEquals(0.0D, ShieldSequenceController.publishedYawStep(
                12.0D, 10.0F, 5.0F, 10.0F, 8.0F
        ), 0.0001D);
        assertEquals(12.0D, ShieldSequenceController.publishedYawStep(
                12.0D, 10.0F, 5.0F, 10.0F, 5.0F
        ), 0.0001D);
    }
}
