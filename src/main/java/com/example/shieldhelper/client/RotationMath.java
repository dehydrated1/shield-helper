package com.example.shieldhelper.client;

import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

public final class RotationMath {
    private static final double SENSITIVITY_MULTIPLIER = 0.6000000238418579D;
    private static final double SENSITIVITY_OFFSET = 0.20000000298023224D;
    private static final float ENTITY_TURN_SCALE = 0.15F;

    private RotationMath() {
    }

    public static Rotation toTarget(Vec3 origin, Vec3 target) {
        if (origin == null || target == null) {
            return null;
        }

        Vec3 delta = target.subtract(origin);
        double horizontalDistance = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        double yaw = Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0D;
        double pitch = -Math.toDegrees(Math.atan2(delta.y, horizontalDistance));
        if (!Double.isFinite(yaw) || !Double.isFinite(pitch)) {
            return null;
        }

        return new Rotation((float) yaw, (float) Math.max(-90.0D, Math.min(90.0D, pitch)));
    }

    public static double deltaDegrees(float currentYaw, float currentPitch, Rotation target) {
        if (target == null) {
            return Double.POSITIVE_INFINITY;
        }

        double yawDelta = wrapDegrees(target.yaw() - currentYaw);
        double pitchDelta = target.pitch() - currentPitch;
        return Math.hypot(yawDelta, pitchDelta);
    }

    public static boolean isLookingAt(float currentYaw, float currentPitch, Rotation target, double toleranceDegrees) {
        if (target == null || !Double.isFinite(toleranceDegrees) || toleranceDegrees < 0.0D) {
            return false;
        }

        return Math.abs(wrapDegrees(currentYaw - target.yaw())) <= toleranceDegrees
                && Math.abs(currentPitch - target.pitch()) <= toleranceDegrees;
    }

    public static Rotation stepToward(float currentYaw, float currentPitch, Rotation target,
                                      double sensitivity, float maxYawStep, float maxPitchStep) {
        if (target == null || !Double.isFinite(sensitivity)
                || !Float.isFinite(maxYawStep) || !Float.isFinite(maxPitchStep)
                || maxYawStep <= 0.0F || maxPitchStep <= 0.0F) {
            return null;
        }

        double multiplier = mouseMultiplier(sensitivity);
        double yawDelta = clamp(wrapDegrees(target.yaw() - currentYaw), -maxYawStep, maxYawStep);
        double pitchDelta = clamp(target.pitch() - currentPitch, -maxPitchStep, maxPitchStep);
        float nextYaw = currentYaw + quantizeMouseDelta(yawDelta, multiplier);
        float nextPitch = (float) clamp(
                currentPitch + quantizeMouseDelta(pitchDelta, multiplier),
                -90.0D,
                90.0D
        );
        return new Rotation(nextYaw, nextPitch);
    }

    public static double mouseStepDegrees(double sensitivity) {
        return mouseMultiplier(sensitivity) * ENTITY_TURN_SCALE;
    }

    public static double projectedFinalYawStep(float currentYaw, float currentPitch,
                                               Rotation target, double sensitivity,
                                               float maxYawStep, float maxPitchStep,
                                               double toleranceDegrees) {
        if (target == null || !Double.isFinite(toleranceDegrees)
                || toleranceDegrees < 0.0D) {
            return Double.NaN;
        }
        if (isLookingAt(currentYaw, currentPitch, target, toleranceDegrees)) {
            return 0.0D;
        }

        float simulatedYaw = currentYaw;
        float simulatedPitch = currentPitch;
        for (int tick = 0; tick < 64; tick++) {
            Rotation next = stepToward(
                    simulatedYaw,
                    simulatedPitch,
                    target,
                    sensitivity,
                    maxYawStep,
                    maxPitchStep
            );
            if (next == null) {
                return Double.NaN;
            }
            double yawStep = Math.abs(wrapDegrees(next.yaw() - simulatedYaw));
            double pitchStep = Math.abs(next.pitch() - simulatedPitch);
            if (yawStep <= 1.0E-7D && pitchStep <= 1.0E-7D) {
                return Double.NaN;
            }
            if (isLookingAt(next.yaw(), next.pitch(), target, toleranceDegrees)) {
                return yawStep;
            }
            simulatedYaw = next.yaw();
            simulatedPitch = next.pitch();
        }
        return Double.NaN;
    }

    public static CorrectedMovement correctMovement(Input input, Vec2 moveVector,
                                                     float visibleYaw, float serverYaw) {
        if (input == null || moveVector == null || moveVector.lengthSquared() <= 1.0E-6F) {
            return new CorrectedMovement(input, moveVector);
        }

        double[] desired = toWorld(moveVector.x, moveVector.y, visibleYaw);
        // Vanilla stops an active sprint when corrected movement has no forward
        // impulse, so keep sprint-forward correction within forward candidates.
        boolean preserveSprintForwardImpulse = input.sprint() && moveVector.y > 1.0E-5F;
        double bestDot = -Double.MAX_VALUE;
        int bestStrafe = 0;
        int bestForward = 0;
        Vec2 bestVector = moveVector;
        for (int strafe = -1; strafe <= 1; strafe++) {
            for (int forward = -1; forward <= 1; forward++) {
                if (strafe == 0 && forward == 0) {
                    continue;
                }
                if (preserveSprintForwardImpulse && forward <= 0) {
                    continue;
                }

                Vec2 candidate = new Vec2(strafe, forward).normalized();
                double[] world = toWorld(candidate.x, candidate.y, serverYaw);
                double dot = desired[0] * world[0] + desired[1] * world[1];
                if (dot > bestDot) {
                    bestDot = dot;
                    bestStrafe = strafe;
                    bestForward = forward;
                    bestVector = candidate;
                }
            }
        }

        Input corrected = new Input(
                bestForward > 0,
                bestForward < 0,
                bestStrafe > 0,
                bestStrafe < 0,
                input.jump(),
                input.shift(),
                input.sprint()
        );
        return new CorrectedMovement(corrected, bestVector);
    }

    public static double wrapDegrees(double degrees) {
        double wrapped = degrees % 360.0D;
        if (wrapped >= 180.0D) {
            wrapped -= 360.0D;
        } else if (wrapped < -180.0D) {
            wrapped += 360.0D;
        }
        return wrapped;
    }

    public static float nearestEquivalentYaw(float visibleYaw, float referenceYaw) {
        if (!Float.isFinite(visibleYaw) || !Float.isFinite(referenceYaw)) {
            return visibleYaw;
        }
        return (float) (referenceYaw + wrapDegrees(visibleYaw - referenceYaw));
    }

    private static double mouseMultiplier(double sensitivity) {
        double clampedSensitivity = clamp(sensitivity, 0.0D, 1.0D);
        double base = clampedSensitivity * SENSITIVITY_MULTIPLIER + SENSITIVITY_OFFSET;
        return base * base * base * 8.0D;
    }

    private static float quantizeMouseDelta(double delta, double multiplier) {
        double step = multiplier * ENTITY_TURN_SCALE;
        long mouseCounts = Math.round(delta / step);
        return (float) (mouseCounts * multiplier) * ENTITY_TURN_SCALE;
    }

    private static double[] toWorld(float strafe, float forward, float yaw) {
        double radians = Math.toRadians(yaw);
        double sine = Math.sin(radians);
        double cosine = Math.cos(radians);
        return new double[]{strafe * cosine - forward * sine, forward * cosine + strafe * sine};
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    public record Rotation(float yaw, float pitch) {
    }

    public record CorrectedMovement(Input input, Vec2 moveVector) {
    }
}
