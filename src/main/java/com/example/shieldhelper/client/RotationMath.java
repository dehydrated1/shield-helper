package com.example.shieldhelper.client;

import net.minecraft.world.phys.Vec3;

public final class RotationMath {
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

    public static double wrapDegrees(double degrees) {
        double wrapped = degrees % 360.0D;
        if (wrapped >= 180.0D) {
            wrapped -= 360.0D;
        } else if (wrapped < -180.0D) {
            wrapped += 360.0D;
        }
        return wrapped;
    }

    public record Rotation(float yaw, float pitch) {
    }
}
