package com.example.shieldhelper.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.player.LocalPlayer;

@Environment(EnvType.CLIENT)
public final class SilentRotation {
    private static volatile boolean active;
    private static volatile float yaw;
    private static volatile float pitch;
    private static volatile Object holder;

    private SilentRotation() {
    }

    public static void set(float yaw, float pitch, Object holder) {
        SilentRotation.yaw = yaw;
        SilentRotation.pitch = pitch;
        SilentRotation.holder = holder;
        active = true;
    }

    public static void stop(Object holder) {
        if (SilentRotation.holder == holder) {
            active = false;
            SilentRotation.holder = null;
        }
    }

    public static void clear() {
        active = false;
        holder = null;
    }

    public static boolean active() {
        return active;
    }

    public static boolean ownedBy(Object expectedHolder) {
        return active && holder == expectedHolder;
    }

    public static float targetYaw(Object expectedHolder) {
        if (!ownedBy(expectedHolder)) {
            throw new IllegalStateException("Silent rotation is not owned by the expected holder");
        }
        return yaw;
    }

    public static float targetPitch(Object expectedHolder) {
        if (!ownedBy(expectedHolder)) {
            throw new IllegalStateException("Silent rotation is not owned by the expected holder");
        }
        return pitch;
    }

    public static boolean appliedTo(LocalPlayer player) {
        return active && player != null && Float.compare(player.getYRot(), yaw) == 0 && Float.compare(player.getXRot(), pitch) == 0;
    }

    public static Snapshot apply(LocalPlayer player) {
        Snapshot snapshot = new Snapshot(
                player.getYRot(),
                player.getXRot(),
                player.yRotO,
                player.xRotO,
                player.yBodyRot,
                player.yBodyRotO,
                player.yHeadRot,
                player.yHeadRotO,
                yaw
        );
        player.setYRot(yaw);
        player.setXRot(pitch);
        // Previous rotations are render interpolation state, not packet state. They must
        // remain untouched so restoring after the movement tick does not move the camera.
        player.yBodyRot = yaw;
        player.yHeadRot = yaw;
        return snapshot;
    }

    public record Snapshot(float yaw, float pitch, float previousYaw, float previousPitch, float bodyYaw,
                           float previousBodyYaw, float headYaw, float previousHeadYaw,
                           float appliedYaw) {
        public void restore(LocalPlayer player) {
            float restoredYaw = RotationMath.nearestEquivalentYaw(this.yaw, this.appliedYaw);
            float revolutionShift = restoredYaw - this.yaw;
            player.setYRot(restoredYaw);
            player.setXRot(this.pitch);
            player.yRotO = this.previousYaw + revolutionShift;
            player.xRotO = this.previousPitch;
            player.yBodyRot = this.bodyYaw + revolutionShift;
            player.yBodyRotO = this.previousBodyYaw + revolutionShift;
            player.yHeadRot = this.headYaw + revolutionShift;
            player.yHeadRotO = this.previousHeadYaw + revolutionShift;
        }
    }
}
