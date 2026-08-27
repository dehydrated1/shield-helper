package com.example.shieldhelper.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Optional;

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
    void shieldDisableFacingUsesTheTargetsHorizontalHeadYaw() {
        Vec3 target = new Vec3(0.0D, 64.0D, 0.0D);

        assertEquals(0.0D, ShieldSequenceController.horizontalShieldAttackAngle(
                new Vec3(0.0D, 70.0D, 2.0D), target, 0.0F
        ), 1.0E-6D);
        assertEquals(Math.PI / 2.0D, ShieldSequenceController.horizontalShieldAttackAngle(
                new Vec3(2.0D, 60.0D, 0.0D), target, 0.0F
        ), 1.0E-6D, "vertical separation must not change vanilla's shield angle");
        assertEquals(Math.PI, ShieldSequenceController.horizontalShieldAttackAngle(
                new Vec3(0.0D, 64.0D, -2.0D), target, 0.0F
        ), 1.0E-6D);

        assertEquals(0.0D, ShieldSequenceController.horizontalShieldAttackAngle(
                new Vec3(-2.0D, 64.0D, 0.0D), target, 90.0F
        ), 1.0E-6D, "yaw 90 faces negative X");
        assertEquals(Math.PI, ShieldSequenceController.horizontalShieldAttackAngle(
                new Vec3(2.0D, 64.0D, 0.0D), target, 90.0F
        ), 1.0E-6D);

        double angle89 = Math.toRadians(89.0D);
        double angle91 = Math.toRadians(91.0D);
        assertEquals(angle89, ShieldSequenceController.horizontalShieldAttackAngle(
                new Vec3(Math.sin(angle89) * 2.0D, 64.0D, Math.cos(angle89) * 2.0D),
                target,
                0.0F
        ), 1.0E-6D);
        assertEquals(angle91, ShieldSequenceController.horizontalShieldAttackAngle(
                new Vec3(Math.sin(angle91) * 2.0D, 64.0D, Math.cos(angle91) * 2.0D),
                target,
                0.0F
        ), 1.0E-6D);

        BlocksAttacks.DamageReduction vanillaBoundary =
                new BlocksAttacks.DamageReduction(90.0F, Optional.empty(), 0.0F, 1.0F);
        assertEquals(1.0F, vanillaBoundary.resolve(null, 1.0F, Math.PI / 2.0D));
        assertEquals(0.0F, vanillaBoundary.resolve(null, 1.0F, angle91));
    }

    @Test
    void shieldFacingAndDisableDurationFailClosedOnInvalidInputs() {
        Vec3 position = new Vec3(0.0D, 64.0D, 0.0D);
        assertTrue(Double.isNaN(ShieldSequenceController.horizontalShieldAttackAngle(
                null, position, 0.0F
        )));
        assertTrue(Double.isNaN(ShieldSequenceController.horizontalShieldAttackAngle(
                position, position, 0.0F
        )));
        assertTrue(Double.isNaN(ShieldSequenceController.horizontalShieldAttackAngle(
                new Vec3(Double.NaN, 64.0D, 1.0D), position, 0.0F
        )));
        assertTrue(Double.isNaN(ShieldSequenceController.horizontalShieldAttackAngle(
                new Vec3(0.0D, 64.0D, 1.0D), position, Float.POSITIVE_INFINITY
        )));

        assertTrue(ShieldSequenceController.producesShieldDisableCooldown(5.0F, 1.0F));
        assertTrue(ShieldSequenceController.producesShieldDisableCooldown(0.025F, 1.0F));
        assertFalse(ShieldSequenceController.producesShieldDisableCooldown(0.024F, 1.0F));
        assertFalse(ShieldSequenceController.producesShieldDisableCooldown(0.0F, 1.0F));
        assertFalse(ShieldSequenceController.producesShieldDisableCooldown(5.0F, 0.0F));
        assertFalse(ShieldSequenceController.producesShieldDisableCooldown(Float.NaN, 1.0F));
        assertFalse(ShieldSequenceController.producesShieldDisableCooldown(
                Float.POSITIVE_INFINITY, 1.0F
        ));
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
    void onlyAnArmedCompatibleWebPlanIsFrozenAgainstMovementRefreshes() {
        assertTrue(ShieldSequenceController.keepsArmedWebPlan(true, true, true));
        assertFalse(ShieldSequenceController.keepsArmedWebPlan(false, true, true),
                "an unarmed regular plan must reconsider same-cell velocity changes");
        assertFalse(ShieldSequenceController.keepsArmedWebPlan(true, false, true),
                "invalid geometry must refresh even after earlier replacements");
        assertFalse(ShieldSequenceController.keepsArmedWebPlan(true, true, false),
                "a stale published ray must be refreshed before the click");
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
    void everyReadyFirstAttackStartsAtThePrePhysicsBoundary() {
        assertTrue(ShieldSequenceController.shouldRunFirstAttackBeforePhysics(
                ShieldSequenceController.State.WAITING_TO_ATTACK,
                false
        ));
        assertFalse(ShieldSequenceController.shouldRunFirstAttackBeforePhysics(
                ShieldSequenceController.State.WAITING_TO_ATTACK,
                true
        ));
        assertFalse(ShieldSequenceController.shouldRunFirstAttackBeforePhysics(
                ShieldSequenceController.State.WAITING_TO_SWAP,
                false
        ));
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
        assertTrue(ShieldSequenceController.preservesSilentRotationAtTickEnd(
                ShieldSequenceController.State.WAITING_FOR_POST_WEB_BLOCK_INPUT
        ));
        assertFalse(ShieldSequenceController.preservesSilentRotationAtTickEnd(
                ShieldSequenceController.State.WAITING_TO_RESTORE
        ));
        assertTrue(ShieldSequenceController.isPlacementInputState(
                ShieldSequenceController.State.WAITING_FOR_POST_WEB_BLOCK_INPUT
        ));
        assertFalse(ShieldSequenceController.isPlacementInputState(
                ShieldSequenceController.State.WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT
        ));
        assertFalse(ShieldSequenceController.isPlacementInputState(
                ShieldSequenceController.State.WAITING_TO_RESTORE
        ));
    }

    @Test
    void postWebBlockSilentAimSynchronizesAgainstTheHiddenPlannedRotation() {
        RotationMath.Rotation planned = new RotationMath.Rotation(73.0F, -24.0F);

        assertTrue(ShieldSequenceController.placementRotationSynchronized(
                true, true,
                -120.0F, 60.0F,
                73.0F, -24.0F,
                planned, 0.75D
        ), "the visible camera must be irrelevant while silent aim owns the barrier look");
        assertFalse(ShieldSequenceController.placementRotationSynchronized(
                true, false,
                73.0F, -24.0F,
                73.0F, -24.0F,
                planned, 0.75D
        ), "a silent placement must not run without its rotation owner");
        assertFalse(ShieldSequenceController.placementRotationSynchronized(
                true, true,
                73.0F, -24.0F,
                74.0F, -24.0F,
                planned, 0.75D
        ));
        assertFalse(ShieldSequenceController.placementRotationSynchronized(
                true, true,
                73.0F, -24.0F,
                73.0F, -23.0F,
                planned, 0.75D
        ));
        assertTrue(ShieldSequenceController.placementRotationSynchronized(
                false, false,
                73.0F, -24.0F,
                -120.0F, 60.0F,
                planned, 0.75D
        ), "regular aim must continue using the visible camera rotation");
    }

    @Test
    void placementAimPredictsTheNextPublishedEyeDuringSteadyStrafe() {
        Vec3 currentEye = new Vec3(1.0D, 65.62D, 2.0D);
        Vec3 previousPublishedEye = new Vec3(0.7D, 65.62D, 2.0D);
        Vec3 lastPublishedEye = new Vec3(1.0D, 65.62D, 2.0D);

        Vec3 predicted = ShieldSequenceController.predictedPostMovementEye(
                currentEye,
                previousPublishedEye,
                lastPublishedEye,
                new Vec3(0.3D, 0.0D, 0.0D)
        );

        assertEquals(1.3D, predicted.x, 1.0E-6D);
        assertEquals(65.62D, predicted.y, 1.0E-6D);
        assertEquals(2.0D, predicted.z, 1.0E-6D);
    }

    @Test
    void airbornePlacementAimUsesCurrentVerticalVelocityInsteadOfOldDisplacement() {
        Vec3 predicted = ShieldSequenceController.predictedPostMovementEye(
                new Vec3(1.0D, 66.04D, 2.0D),
                new Vec3(1.0D, 65.62D, 2.0D),
                new Vec3(1.0D, 66.04D, 2.0D),
                new Vec3(0.0D, 0.3332D, 0.0D)
        );

        assertEquals(66.3732D, predicted.y, 1.0E-6D);
    }

    @Test
    void freshOppositeStrafePredictsTheReversalInsteadOfRepeatingOldMovement() {
        Vec3 predictedMovement = ShieldSequenceController.predictedHorizontalMovement(
                new Vec3(0.12D, 0.0D, 0.0D),
                new Vec2(-1.0F, 0.0F),
                0.0F,
                0.10D
        );

        assertEquals(0.022D, predictedMovement.x, 1.0E-6D);
        assertEquals(0.0D, predictedMovement.z, 1.0E-6D);
    }

    @Test
    void publishedPlacementRayRejectsPreStrafeEyeRotation() {
        Vec3 oldEye = new Vec3(0.0D, 65.62D, 0.0D);
        Vec3 publishedEye = new Vec3(0.0D, 65.62D, 0.35D);
        Vec3 hitLocation = new Vec3(3.0D, 64.5D, 0.0D);
        RotationMath.Rotation stale = RotationMath.toTarget(oldEye, hitLocation);
        RotationMath.Rotation corrected = RotationMath.toTarget(publishedEye, hitLocation);

        assertFalse(ShieldSequenceController.publishedPlacementRaySynchronized(
                publishedEye,
                hitLocation,
                stale.yaw(),
                stale.pitch(),
                0.75D
        ));
        assertTrue(ShieldSequenceController.publishedPlacementRaySynchronized(
                publishedEye,
                hitLocation,
                corrected.yaw(),
                corrected.pitch(),
                0.75D
        ));
    }

    @Test
    void releasedUseNeedsExactlyOneCleanTickBeforeTheAxeHit() {
        assertEquals(1, ShieldSequenceController.releaseSettleMovementTicks());
    }

    @Test
    void armedWebPlanIsNotInvalidatedOnItsActionTick() {
        assertTrue(ShieldSequenceController.keepsArmedWebPlan(true, true, true));
        assertFalse(ShieldSequenceController.keepsArmedWebPlan(false, true, true));
        assertFalse(ShieldSequenceController.keepsArmedWebPlan(true, false, true));
        assertFalse(ShieldSequenceController.keepsArmedWebPlan(true, true, false));
    }

    @Test
    void unsafeLiveAbortDefersRestoreInsteadOfDroppingIt() {
        assertTrue(ShieldSequenceController.canRestoreImmediatelyOnAbort(false, false, false));
        assertFalse(ShieldSequenceController.canRestoreImmediatelyOnAbort(true, false, false));
        assertFalse(ShieldSequenceController.canRestoreImmediatelyOnAbort(false, true, false));
        assertFalse(ShieldSequenceController.canRestoreImmediatelyOnAbort(false, false, true));

        boolean restoreRequired = ShieldSequenceController.shouldRestoreAfterAbort(
                true, true, true, true
        );
        assertTrue(restoreRequired);
        assertTrue(ShieldSequenceController.shouldDeferRestoreAfterAbort(
                restoreRequired,
                ShieldSequenceController.canRestoreImmediatelyOnAbort(false, false, true)
        ), "a post-movement abort must retain its slot restore for a safe head boundary");
        assertTrue(ShieldSequenceController.shouldDeferRestoreAfterAbort(
                restoreRequired,
                ShieldSequenceController.canRestoreImmediatelyOnAbort(true, false, false)
        ), "an attack-owned movement must complete before restoring");
        assertFalse(ShieldSequenceController.shouldDeferRestoreAfterAbort(
                restoreRequired,
                ShieldSequenceController.canRestoreImmediatelyOnAbort(false, false, false)
        ));
    }

    @Test
    void detachedOrInvalidWorldContextNeverRetainsAnAbortRestore() {
        assertFalse(ShieldSequenceController.shouldRestoreAfterAbort(
                true, true, false, true
        ), "a detached controller cannot restore after disconnect or level replacement");
        assertFalse(ShieldSequenceController.shouldRestoreAfterAbort(
                true, false, true, true
        ));
        assertFalse(ShieldSequenceController.shouldRestoreAfterAbort(
                false, true, true, true
        ));
        assertFalse(ShieldSequenceController.shouldRestoreAfterAbort(
                true, true, true, false
        ));
        assertFalse(ShieldSequenceController.shouldDeferRestoreAfterAbort(false, false));
    }

    @Test
    void doubleWebRecoveryIsBoundedToTheFirstAttempt() {
        assertTrue(ShieldSequenceController.shouldScheduleSecondWeb(true, 1, true));
        assertFalse(ShieldSequenceController.shouldScheduleSecondWeb(false, 1, true));
        assertFalse(ShieldSequenceController.shouldScheduleSecondWeb(true, 2, true));
        assertFalse(ShieldSequenceController.shouldScheduleSecondWeb(true, 1, false));
    }

    @Test
    void postWebBlockRequiresAnEnabledDoubleWebAndASuccessfulAnchor() {
        BlockPos anchor = new BlockPos(2, 64, 3);

        assertTrue(ShieldSequenceController.shouldSchedulePostWebBlock(
                true, true, anchor, true
        ));
        assertFalse(ShieldSequenceController.shouldSchedulePostWebBlock(
                false, true, anchor, true
        ));
        assertFalse(ShieldSequenceController.shouldSchedulePostWebBlock(
                true, false, anchor, true
        ));
        assertFalse(ShieldSequenceController.shouldSchedulePostWebBlock(
                true, true, null, true
        ));
        assertFalse(ShieldSequenceController.shouldSchedulePostWebBlock(
                true, true, anchor, false
        ));
    }

    @Test
    void failedSecondWebKeepsTheFirstSuccessfulBarrierAnchor() {
        BlockPos first = new BlockPos(2, 64, 3);
        BlockPos second = new BlockPos(3, 64, 3);
        WebPlacementPlanner.Plan secondPlan = new WebPlacementPlanner.Plan(
                second,
                new BlockHitResult(
                        Vec3.atCenterOf(second.below()),
                        Direction.UP,
                        second.below(),
                        false
                ),
                new RotationMath.Rotation(10.0F, 20.0F)
        );

        assertEquals(first, ShieldSequenceController.updatedSuccessfulWebPos(
                first, secondPlan, false, true, true
        ));
        assertEquals(first, ShieldSequenceController.updatedSuccessfulWebPos(
                first, secondPlan, true, false, true
        ));
        assertEquals(first, ShieldSequenceController.updatedSuccessfulWebPos(
                first, secondPlan, true, true, false
        ));
        assertEquals(second, ShieldSequenceController.updatedSuccessfulWebPos(
                first, secondPlan, true, true, true
        ));
    }

    @Test
    void placementPacketAttributionRequiresThePlannedMainHandFace() {
        BlockPos support = new BlockPos(2, 63, 3);
        BlockHitResult plannedHit = new BlockHitResult(
                new Vec3(2.5D, 64.0D, 3.5D),
                Direction.UP,
                support,
                false
        );
        WebPlacementPlanner.Plan plan = new WebPlacementPlanner.Plan(
                support.above(),
                plannedHit,
                new RotationMath.Rotation(10.0F, 20.0F)
        );

        assertTrue(ShieldSequenceController.matchesActivePlacementPacket(
                InteractionHand.MAIN_HAND, plannedHit, plan
        ));
        assertFalse(ShieldSequenceController.matchesActivePlacementPacket(
                InteractionHand.OFF_HAND, plannedHit, plan
        ));
        assertFalse(ShieldSequenceController.matchesActivePlacementPacket(
                InteractionHand.MAIN_HAND,
                new BlockHitResult(plannedHit.getLocation(), Direction.NORTH, support, false),
                plan
        ));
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
    void entityHitIsAllowedWhenTheBlockRayMisses() {
        Vec3 eye = new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 entityHit = new Vec3(0.0D, 1.0D, 2.0D);
        BlockHitResult blockMiss = BlockHitResult.miss(
                new Vec3(0.0D, 1.0D, 3.0D),
                Direction.SOUTH,
                new BlockPos(0, 1, 3)
        );

        assertTrue(ShieldSequenceController.entityHitPrecedesBlockHit(
                eye, entityHit, blockMiss
        ));
    }

    @Test
    void entityHitMustBeStrictlyCloserThanTheBlockHit() {
        Vec3 eye = new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 entityHit = new Vec3(0.0D, 1.0D, 2.0D);

        assertTrue(ShieldSequenceController.entityHitPrecedesBlockHit(
                eye,
                entityHit,
                new BlockHitResult(
                        new Vec3(0.0D, 1.0D, 3.0D),
                        Direction.NORTH,
                        new BlockPos(0, 1, 3),
                        false
                )
        ));
        assertFalse(ShieldSequenceController.entityHitPrecedesBlockHit(
                eye,
                entityHit,
                new BlockHitResult(
                        new Vec3(0.0D, 1.0D, 1.0D),
                        Direction.NORTH,
                        new BlockPos(0, 1, 1),
                        false
                )
        ));
        assertFalse(ShieldSequenceController.entityHitPrecedesBlockHit(
                eye,
                entityHit,
                new BlockHitResult(
                        entityHit,
                        Direction.NORTH,
                        new BlockPos(0, 1, 2),
                        false
                )
        ));
    }

    @Test
    void invalidEntityAndBlockHitInputsFailClosed() {
        Vec3 eye = new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 entityHit = new Vec3(0.0D, 1.0D, 2.0D);
        BlockHitResult blockHit = new BlockHitResult(
                new Vec3(0.0D, 1.0D, 3.0D),
                Direction.NORTH,
                new BlockPos(0, 1, 3),
                false
        );

        assertFalse(ShieldSequenceController.entityHitPrecedesBlockHit(
                null, entityHit, blockHit
        ));
        assertFalse(ShieldSequenceController.entityHitPrecedesBlockHit(
                eye, null, blockHit
        ));
        assertFalse(ShieldSequenceController.entityHitPrecedesBlockHit(
                eye, entityHit, null
        ));
        assertFalse(ShieldSequenceController.entityHitPrecedesBlockHit(
                new Vec3(Double.NaN, 1.0D, 0.0D), entityHit, blockHit
        ));
        assertFalse(ShieldSequenceController.entityHitPrecedesBlockHit(
                eye, new Vec3(0.0D, Double.POSITIVE_INFINITY, 2.0D), blockHit
        ));
        assertFalse(ShieldSequenceController.entityHitPrecedesBlockHit(
                eye,
                entityHit,
                new BlockHitResult(
                        new Vec3(0.0D, 1.0D, Double.NEGATIVE_INFINITY),
                        Direction.NORTH,
                        new BlockPos(0, 1, 3),
                        false
                )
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
        assertTrue(ShieldSequenceController.shouldInvalidateForUnexpectedMovement(
                false, true, ShieldSequenceController.State.WAITING_FOR_POST_WEB_BLOCK_INPUT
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
