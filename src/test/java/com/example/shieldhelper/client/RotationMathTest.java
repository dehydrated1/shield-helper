package com.example.shieldhelper.client;

import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RotationMathTest {
    @Test
    void calculatesMinecraftYawAndPitch() {
        RotationMath.Rotation south = RotationMath.toTarget(Vec3.ZERO, new Vec3(0.0D, 0.0D, 1.0D));
        RotationMath.Rotation east = RotationMath.toTarget(Vec3.ZERO, new Vec3(1.0D, 0.0D, 0.0D));
        RotationMath.Rotation above = RotationMath.toTarget(Vec3.ZERO, new Vec3(0.0D, 1.0D, 0.0D));

        assertEquals(0.0F, south.yaw(), 0.0001F);
        assertEquals(0.0F, south.pitch(), 0.0001F);
        assertEquals(-90.0F, east.yaw(), 0.0001F);
        assertEquals(0.0F, east.pitch(), 0.0001F);
        assertEquals(-90.0F, above.pitch(), 0.0001F);
    }

    @Test
    void wrapsYawAcrossTheNegativePositiveBoundary() {
        assertEquals(-2.0D, RotationMath.wrapDegrees(358.0D));
        assertEquals(2.0D, RotationMath.wrapDegrees(-358.0D));

        RotationMath.Rotation target = new RotationMath.Rotation(-179.9F, 10.0F);
        assertTrue(RotationMath.isLookingAt(179.9F, 10.1F, target, 0.25D));
        assertFalse(RotationMath.isLookingAt(179.0F, 10.1F, target, 0.25D));
    }

    @Test
    void stepsTowardNearestYawRevolutionOnMouseSensitivityGrid() {
        RotationMath.Rotation next = RotationMath.stepToward(
                725.0F,
                0.0F,
                new RotationMath.Rotation(10.0F, 60.0F),
                0.5D,
                30.0F,
                20.0F
        );

        assertTrue(next.yaw() > 720.0F);
        assertTrue(Math.abs(next.yaw() - 725.0F) <= 30.1F);
        assertTrue(Math.abs(next.pitch()) <= 20.1F);
        double mouseStep = RotationMath.mouseStepDegrees(0.5D);
        assertEquals(Math.rint((next.yaw() - 725.0F) / mouseStep),
                (next.yaw() - 725.0F) / mouseStep, 0.001D);
    }

    @Test
    void fullSnapReachesTargetInOneSensitivityQuantizedStep() {
        RotationMath.Rotation target = new RotationMath.Rotation(-140.0F, 72.0F);
        RotationMath.Rotation snapped = RotationMath.stepToward(
                35.0F,
                -40.0F,
                target,
                0.5D,
                180.0F,
                180.0F
        );

        assertTrue(RotationMath.isLookingAt(
                snapped.yaw(),
                snapped.pitch(),
                target,
                RotationMath.mouseStepDegrees(0.5D)
        ));
    }

    @Test
    void projectedPlacementStepUsesWrappedAndQuantizedFinalDelta() {
        double wrappedStep = RotationMath.projectedFinalYawStep(
                179.0F,
                0.0F,
                new RotationMath.Rotation(-179.0F, 0.0F),
                0.5D,
                30.0F,
                20.0F,
                0.75D
        );
        double longTurnFinalStep = RotationMath.projectedFinalYawStep(
                0.0F,
                0.0F,
                new RotationMath.Rotation(75.0F, 0.0F),
                0.5D,
                30.0F,
                20.0F,
                0.75D
        );

        assertTrue(wrappedStep > 0.0D && wrappedStep < 3.0D);
        assertTrue(longTurnFinalStep > 0.0D && longTurnFinalStep <= 30.0D);
    }

    @Test
    void correctsSilentMovementTowardOriginalWorldDirection() {
        Input forward = new Input(true, false, false, false, false, false, false);
        RotationMath.CorrectedMovement corrected = RotationMath.correctMovement(
                forward,
                new Vec2(0.0F, 1.0F),
                0.0F,
                90.0F
        );

        assertTrue(corrected.input().left());
        assertFalse(corrected.input().forward());
        assertFalse(corrected.input().sprint());
        assertEquals(1.0F, corrected.moveVector().x, 0.0001F);
        assertEquals(0.0F, corrected.moveVector().y, 0.0001F);
    }

    @Test
    void sprintingCorrectionKeepsAForwardImpulse() {
        Input sprintingForward = new Input(true, false, false, false, false, false, true);

        RotationMath.CorrectedMovement corrected = RotationMath.correctMovement(
                sprintingForward,
                new Vec2(0.0F, 1.0F),
                0.0F,
                90.0F
        );

        assertTrue(corrected.input().sprint());
        assertTrue(corrected.input().forward());
        assertTrue(corrected.input().left());
        assertTrue(corrected.moveVector().y > 1.0E-5F);
    }

    @Test
    void heldSprintDoesNotTurnBackwardMovementIntoForwardMovement() {
        Input sprintHeldWhileMovingBackward = new Input(false, true, false, false, false, false, true);

        RotationMath.CorrectedMovement corrected = RotationMath.correctMovement(
                sprintHeldWhileMovingBackward,
                new Vec2(0.0F, -1.0F),
                0.0F,
                0.0F
        );

        assertFalse(corrected.input().forward());
        assertTrue(corrected.input().backward());
        assertTrue(corrected.input().sprint());
    }

    @Test
    void restoredCameraUsesTheNearestEquivalentYawRevolution() {
        assertEquals(370.0F, RotationMath.nearestEquivalentYaw(10.0F, 340.0F), 0.0001F);
        assertEquals(-10.0F, RotationMath.nearestEquivalentYaw(350.0F, 10.0F), 0.0001F);
        assertEquals(725.0F, RotationMath.nearestEquivalentYaw(5.0F, 725.0F), 0.0001F);
        assertTrue(Math.abs(RotationMath.nearestEquivalentYaw(10.0F, 340.0F) - 340.0F)
                <= 180.0F);
    }

    @Test
    void correctsAllEightMovementDirectionsAcrossEightSilentYawOffsets() {
        for (int strafe = -1; strafe <= 1; strafe++) {
            for (int forward = -1; forward <= 1; forward++) {
                if (strafe == 0 && forward == 0) {
                    continue;
                }
                Vec2 originalVector = new Vec2(strafe, forward).normalized();
                Input originalInput = new Input(
                        forward > 0,
                        forward < 0,
                        strafe > 0,
                        strafe < 0,
                        true,
                        true,
                        false
                );
                double[] desiredWorld = worldDirection(originalVector, 0.0F);
                for (int yaw = 0; yaw < 360; yaw += 45) {
                    RotationMath.CorrectedMovement corrected = RotationMath.correctMovement(
                            originalInput,
                            originalVector,
                            0.0F,
                            yaw
                    );
                    double[] correctedWorld = worldDirection(corrected.moveVector(), yaw);
                    double dot = desiredWorld[0] * correctedWorld[0]
                            + desiredWorld[1] * correctedWorld[1];
                    assertTrue(dot > 0.999D, "direction mismatch at yaw=" + yaw);
                    assertEquals(corrected.moveVector().y > 0.0F, corrected.input().forward());
                    assertEquals(corrected.moveVector().y < 0.0F, corrected.input().backward());
                    assertEquals(corrected.moveVector().x > 0.0F, corrected.input().left());
                    assertEquals(corrected.moveVector().x < 0.0F, corrected.input().right());
                    assertTrue(corrected.input().jump());
                    assertTrue(corrected.input().shift());
                    assertFalse(corrected.input().sprint());
                }
            }
        }
    }

    private static double[] worldDirection(Vec2 movement, float yaw) {
        double radians = Math.toRadians(yaw);
        double sine = Math.sin(radians);
        double cosine = Math.cos(radians);
        return new double[]{
                movement.x * cosine - movement.y * sine,
                movement.y * cosine + movement.x * sine
        };
    }
}
