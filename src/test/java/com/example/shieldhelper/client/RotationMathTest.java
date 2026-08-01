package com.example.shieldhelper.client;

import net.minecraft.world.phys.Vec3;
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
}
