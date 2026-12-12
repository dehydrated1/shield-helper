package com.example.shieldhelper.client;

import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static com.example.shieldhelper.config.ShieldHelperConfig.SNEAK_DISABLE_ALWAYS;
import static com.example.shieldhelper.config.ShieldHelperConfig.SNEAK_DISABLE_OFF;
import static com.example.shieldhelper.config.ShieldHelperConfig.SNEAK_DISABLE_SMART;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ShieldDisableSneakTest {
    @Test
    void smartSneakStartsAtTheInclusiveDistanceThreshold() {
        assertFalse(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, Math.nextDown(2.5D)));
        assertTrue(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, 2.5D));
        assertTrue(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, Math.nextUp(2.5D)));
        assertEquals(2.5D, ShieldDisableSneak.SMART_MIN_DISTANCE_BLOCKS);
    }

    @Test
    void smartSneakRequiresGroundedMovementAndAValidDistantTarget() {
        assertFalse(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, 0.0D));
        assertFalse(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, 1.5D));
        assertFalse(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, false, 3.0D));
        assertTrue(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, 3.0D));
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, -1.0D}) {
            assertFalse(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, invalid));
        }
    }

    @Test
    void alwaysModeDoesNotDependOnDistanceOrGroundedMovement() {
        assertTrue(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_ALWAYS, true, 0.0D));
        assertTrue(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_ALWAYS, false, 1.0D));
        assertTrue(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_ALWAYS, false, Double.NaN));
    }

    @Test
    void offAndUnknownModesNeverRequestAutomaticSneak() {
        for (String mode : new String[]{SNEAK_DISABLE_OFF, "unknown", "", null}) {
            assertFalse(ShieldDisableSneak.shouldSneak(mode, true, 3.0D));
            assertFalse(ShieldDisableSneak.shouldSneak(mode, false, 0.0D));
        }
    }

    @Test
    void distanceUsesTheNearestHorizontalHitboxEdgeInsteadOfTheTargetCenter() {
        AABB target = new AABB(2.5D, 0.0D, -0.3D, 3.1D, 1.8D, 0.3D);

        assertEquals(2.5D, ShieldDisableSneak.horizontalDistanceToHitbox(Vec3.ZERO, target), 1.0E-9D);
        assertEquals(2.5D, ShieldDisableSneak.horizontalDistanceToHitbox(
                new Vec3(5.6D, 0.0D, 0.0D), target), 1.0E-9D);
        AABB widerTarget = new AABB(1.0D, 0.0D, -2.0D, 4.6D, 1.8D, 2.0D);
        double wideTargetDistance = ShieldDisableSneak.horizontalDistanceToHitbox(Vec3.ZERO, widerTarget);
        assertEquals(1.0D, wideTargetDistance, 1.0E-9D);
        assertFalse(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, wideTargetDistance));
    }

    @Test
    void diagonalDistanceUsesTheNearestCorner() {
        AABB target = new AABB(3.0D, 0.0D, 4.0D, 4.0D, 2.0D, 5.0D);

        assertEquals(5.0D, ShieldDisableSneak.horizontalDistanceToHitbox(Vec3.ZERO, target), 1.0E-9D);
        assertEquals(5.0D, ShieldDisableSneak.horizontalDistanceToHitbox(
                new Vec3(7.0D, 0.0D, 9.0D), target), 1.0E-9D);
    }

    @Test
    void horizontalOverlapIsZeroRegardlessOfHeightOrTargetHeight() {
        AABB target = new AABB(-0.3D, 0.0D, -0.3D, 0.3D, 1.8D, 0.3D);
        AABB tallTarget = new AABB(2.5D, -1000.0D, -0.3D, 3.1D, 1000.0D, 0.3D);

        assertEquals(0.0D, ShieldDisableSneak.horizontalDistanceToHitbox(Vec3.ZERO, target));
        assertEquals(0.0D, ShieldDisableSneak.horizontalDistanceToHitbox(
                new Vec3(0.3D, 400.0D, -0.3D), target));
        assertEquals(2.5D, ShieldDisableSneak.horizontalDistanceToHitbox(
                new Vec3(0.0D, -2000.0D, 0.0D), tallTarget), 1.0E-9D);
    }

    @Test
    void invalidPointOrHitboxCoordinatesCannotEnableSmartSneak() {
        AABB validTarget = new AABB(3.0D, 0.0D, 4.0D, 4.0D, 2.0D, 5.0D);
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            for (int axis = 0; axis < 3; axis++) {
                double[] coordinates = {0.0D, 0.0D, 0.0D};
                coordinates[axis] = invalid;
                double distance = ShieldDisableSneak.horizontalDistanceToHitbox(
                        new Vec3(coordinates[0], coordinates[1], coordinates[2]), validTarget);
                assertTrue(Double.isNaN(distance), "Invalid player coordinate " + axis);
                assertFalse(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, distance));
            }
            for (int bound = 0; bound < 6; bound++) {
                double[] bounds = {3.0D, 0.0D, 4.0D, 4.0D, 2.0D, 5.0D};
                bounds[bound] = invalid;
                AABB invalidTarget = new AABB(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]);
                double distance = ShieldDisableSneak.horizontalDistanceToHitbox(Vec3.ZERO, invalidTarget);
                assertTrue(Double.isNaN(distance), "Invalid target bound " + bound);
                assertFalse(ShieldDisableSneak.shouldSneak(SNEAK_DISABLE_SMART, true, distance));
            }
        }
    }

    @Test
    void disabledFeaturePreservesFreshlyPolledInput() {
        Input standing = new Input(true, false, true, false, true, false, true);
        Input manuallySneaking = new Input(false, true, false, true, false, true, false);

        assertSame(standing, ShieldDisableSneak.apply(standing, false));
        assertSame(manuallySneaking, ShieldDisableSneak.apply(manuallySneaking, false));
        assertNull(ShieldDisableSneak.apply(null, false));
        assertNull(ShieldDisableSneak.apply(null, true));
    }

    @Test
    void automaticSneakPreservesEveryOtherInputFlag() {
        for (int flags = 0; flags < 64; flags++) {
            Input original = new Input(
                    (flags & 1) != 0,
                    (flags & 2) != 0,
                    (flags & 4) != 0,
                    (flags & 8) != 0,
                    (flags & 16) != 0,
                    false,
                    (flags & 32) != 0
            );

            Input sneaking = ShieldDisableSneak.apply(original, true);

            assertTrue(sneaking.shift());
            assertEquals(original.forward(), sneaking.forward());
            assertEquals(original.backward(), sneaking.backward());
            assertEquals(original.left(), sneaking.left());
            assertEquals(original.right(), sneaking.right());
            assertEquals(original.jump(), sneaking.jump());
            assertEquals(original.sprint(), sneaking.sprint());
            assertFalse(original.shift(), "Automatic sneak must not mutate polled input");
        }
    }

    @Test
    void alreadyHeldSneakNeedsNoReplacement() {
        Input manuallySneaking = new Input(true, false, false, false, false, true, false);

        assertSame(manuallySneaking, ShieldDisableSneak.apply(manuallySneaking, true));
    }

    @Test
    void endingAutomaticSneakReturnsControlToTheNextPhysicalInputPoll() {
        Input initialPoll = new Input(true, false, false, false, false, false, false);
        assertTrue(ShieldDisableSneak.apply(initialPoll, true).shift());

        Input nextStandingPoll = new Input(false, true, false, false, true, false, false);
        Input nextManualSneakPoll = new Input(false, true, false, false, true, true, false);

        assertSame(nextStandingPoll, ShieldDisableSneak.apply(nextStandingPoll, false));
        assertFalse(ShieldDisableSneak.apply(nextStandingPoll, false).shift());
        assertSame(nextManualSneakPoll, ShieldDisableSneak.apply(nextManualSneakPoll, false));
        assertTrue(ShieldDisableSneak.apply(nextManualSneakPoll, false).shift());
    }

    @Test
    void attackWaitsUntilSneakingHasBeenPublishedAndIsStillHeld() {
        Input standing = new Input(false, false, false, false, false, false, false);
        Input sneaking = ShieldDisableSneak.apply(standing, true);

        assertFalse(ShieldDisableSneak.isReady(true, standing, standing));
        assertFalse(ShieldDisableSneak.isReady(true, sneaking, standing));
        assertTrue(ShieldDisableSneak.isReady(true, sneaking, sneaking));
        assertFalse(ShieldDisableSneak.isReady(true, standing, sneaking));
    }

    @Test
    void missingInputBlocksEnabledSneakButDoesNotDelayDisabledFeature() {
        Input sneaking = new Input(false, false, false, false, false, true, false);

        assertFalse(ShieldDisableSneak.isReady(true, null, sneaking));
        assertFalse(ShieldDisableSneak.isReady(true, sneaking, null));
        assertFalse(ShieldDisableSneak.isReady(true, null, null));
        assertTrue(ShieldDisableSneak.isReady(false, null, null));
    }

    @Test
    void previouslyPublishedManualSneakIsImmediatelyReady() {
        Input currentPoll = new Input(true, false, false, false, true, true, false);
        Input lastPublished = new Input(false, false, true, false, false, true, false);

        assertTrue(ShieldDisableSneak.isReady(true, currentPoll, lastPublished));
    }

    @Test
    void sneakingCoversReleaseSwapAndBothAttackStages() {
        ShieldSequenceController.State[] attackStates = {
                ShieldSequenceController.State.WAITING_TO_RELEASE_USE,
                ShieldSequenceController.State.WAITING_TO_SWAP,
                ShieldSequenceController.State.WAITING_TO_ATTACK,
                ShieldSequenceController.State.WAITING_TO_STUN,
                ShieldSequenceController.State.WAITING_FOR_ATTACK_INPUT
        };

        for (ShieldSequenceController.State state : attackStates) {
            assertTrue(ShieldDisableSneak.isAttackPhase(state, false), state.name());
            assertTrue(ShieldDisableSneak.isAttackPhase(state, true), state.name());
        }
    }

    @Test
    void finalAttackKeepsSneakThroughMovementThenReleasesItForPlacementAndRestore() {
        ShieldSequenceController.State[] postAttackStates = {
                ShieldSequenceController.State.WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT,
                ShieldSequenceController.State.WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT,
                ShieldSequenceController.State.WAITING_FOR_WEB_INPUT,
                ShieldSequenceController.State.WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT,
                ShieldSequenceController.State.WAITING_FOR_POST_WEB_BLOCK_INPUT,
                ShieldSequenceController.State.WAITING_TO_RESTORE
        };

        for (ShieldSequenceController.State state : postAttackStates) {
            assertTrue(ShieldDisableSneak.isAttackPhase(state, true), state.name());
            assertFalse(ShieldDisableSneak.isAttackPhase(state, false), state.name());
        }
        assertFalse(ShieldDisableSneak.isAttackPhase(ShieldSequenceController.State.IDLE, false));
        assertFalse(ShieldDisableSneak.isAttackPhase(ShieldSequenceController.State.IDLE, true),
                "An aborted or completed sequence must never keep automatic sneak active");
    }

    @Test
    void silentAimMovementCorrectionPreservesAutomaticSneakAndJump() {
        Input original = new Input(true, false, false, false, true, false, false);
        Input sneaking = ShieldDisableSneak.apply(original, true);

        RotationMath.CorrectedMovement corrected = RotationMath.correctMovement(
                sneaking, new Vec2(0.0F, 1.0F), 0.0F, 90.0F
        );

        assertTrue(corrected.input().shift());
        assertTrue(corrected.input().jump());
        assertFalse(corrected.input().sprint());
        assertTrue(corrected.input().left());
        assertFalse(corrected.input().forward());
        assertEquals(1.0F, corrected.moveVector().x, 0.0001F);
        assertEquals(0.0F, corrected.moveVector().y, 0.0001F);
    }

    @Test
    void automaticSneakDoesNotDiscardTheUsersSprintKeyDuringSilentCorrection() {
        Input original = new Input(true, false, false, false, false, false, true);

        RotationMath.CorrectedMovement corrected = RotationMath.correctMovement(
                ShieldDisableSneak.apply(original, true), new Vec2(0.0F, 1.0F), 0.0F, 90.0F
        );

        assertTrue(corrected.input().shift());
        assertTrue(corrected.input().sprint());
        assertFalse(corrected.input().jump());
        assertTrue(corrected.moveVector().y > 1.0E-5F);
    }
}
