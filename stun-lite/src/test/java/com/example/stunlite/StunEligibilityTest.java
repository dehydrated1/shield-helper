package com.example.stunlite;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunEligibilityTest {
    @Test
    void capsReachByThePlayerAndKeepsTheSafetyMargin() {
        assertEquals(2.95D, StunEligibility.cappedReach(3.0D, 5.0D, 5.0D), 1.0E-10D);
    }

    @Test
    void capsReachByEitherWeapon() {
        assertEquals(1.95D, StunEligibility.cappedReach(3.0D, 2.0D, 5.0D), 1.0E-10D);
        assertEquals(1.45D, StunEligibility.cappedReach(3.0D, 5.0D, 1.5D), 1.0E-10D);
    }

    @Test
    void absentWeaponRangeDoesNotIncreasePlayerReach() {
        assertEquals(2.95D, StunEligibility.cappedReach(3.0D, Double.NaN, Double.NaN), 1.0E-10D);
        assertEquals(1.95D, StunEligibility.cappedReach(3.0D, Double.NaN, 2.0D), 1.0E-10D);
        assertEquals(1.95D, StunEligibility.cappedReach(3.0D, 2.0D, Double.NaN), 1.0E-10D);
    }

    @Test
    void nonFinitePlayerRangeCannotGrantReach() {
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertEquals(0.0D, StunEligibility.cappedReach(invalid, 3.0D, 3.0D));
        }
    }

    @Test
    void reachNeverBecomesNegative() {
        assertEquals(0.0D, StunEligibility.cappedReach(-1.0D, 3.0D, 3.0D));
        assertEquals(0.0D, StunEligibility.cappedReach(3.0D, -1.0D, 3.0D));
        assertEquals(0.0D, StunEligibility.cappedReach(3.0D, 3.0D, -1.0D));
        assertEquals(0.0D, StunEligibility.cappedReach(0.05D, 3.0D, 3.0D));
    }

    @Test
    void normalAxeDisableProducesACooldown() {
        assertTrue(StunEligibility.producesCooldown(5.0F, 1.0F));
        assertTrue(StunEligibility.producesCooldown(5.0F, 0.5F));
    }

    @Test
    void roundedCooldownMustReachAtLeastOneTick() {
        assertTrue(StunEligibility.producesCooldown(0.025F, 1.0F));
        assertFalse(StunEligibility.producesCooldown(Math.nextDown(0.025F), 1.0F));
    }

    @Test
    void zeroAndNegativeCooldownInputsCannotDisable() {
        for (float invalid : new float[]{0.0F, -0.0F, -1.0F}) {
            assertFalse(StunEligibility.producesCooldown(invalid, 1.0F));
            assertFalse(StunEligibility.producesCooldown(5.0F, invalid));
        }
    }

    @Test
    void rejectsNonFiniteCooldownInputs() {
        for (float invalid : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertFalse(StunEligibility.producesCooldown(invalid, 1.0F));
            assertFalse(StunEligibility.producesCooldown(5.0F, invalid));
        }
    }

    @Test
    void overflowAndUnderflowCannotProduceACooldown() {
        assertFalse(StunEligibility.producesCooldown(Float.MAX_VALUE, Float.MAX_VALUE));
        assertFalse(StunEligibility.producesCooldown(Float.MIN_VALUE, Float.MIN_VALUE));
    }

    @Test
    void shieldFacingSouthDistinguishesFrontSideAndBack() {
        assertEquals(0.0D, StunEligibility.shieldAngle(new Vec3(0.0D, 0.0D, 2.0D), Vec3.ZERO, 0.0F), 0.001D);
        assertEquals(Math.PI / 2.0D, StunEligibility.shieldAngle(new Vec3(2.0D, 0.0D, 0.0D), Vec3.ZERO, 0.0F), 0.001D);
        assertEquals(Math.PI, StunEligibility.shieldAngle(new Vec3(0.0D, 0.0D, -2.0D), Vec3.ZERO, 0.0F), 0.001D);
    }

    @Test
    void shieldAngleUsesMinecraftHeadYawDirections() {
        assertEquals(0.0D, StunEligibility.shieldAngle(new Vec3(2.0D, 0.0D, 0.0D), Vec3.ZERO, -90.0F), 0.001D);
        assertEquals(0.0D, StunEligibility.shieldAngle(new Vec3(-2.0D, 0.0D, 0.0D), Vec3.ZERO, 90.0F), 0.001D);
        assertEquals(0.0D, StunEligibility.shieldAngle(new Vec3(0.0D, 0.0D, -2.0D), Vec3.ZERO, 180.0F), 0.001D);
    }

    @Test
    void shieldAngleIsHorizontalAndRelativeToTargetPosition() {
        assertEquals(0.0D, StunEligibility.shieldAngle(
                new Vec3(10.0D, 200.0D, 22.0D), new Vec3(10.0D, -20.0D, 20.0D), 0.0F), 0.001D);
    }

    @Test
    void overlappingHorizontalPositionsHaveNoUsableShieldAngle() {
        assertTrue(Double.isNaN(StunEligibility.shieldAngle(Vec3.ZERO, Vec3.ZERO, 0.0F)));
        assertTrue(Double.isNaN(StunEligibility.shieldAngle(new Vec3(0.0D, 2.0D, 0.0D), Vec3.ZERO, 0.0F)));
        assertTrue(Double.isNaN(StunEligibility.shieldAngle(new Vec3(0.0D, 0.0D, 0.000001D), Vec3.ZERO, 0.0F)));
    }

    @Test
    void invalidHorizontalPositionOrHeadYawHasNoUsableShieldAngle() {
        assertTrue(Double.isNaN(StunEligibility.shieldAngle(new Vec3(Double.NaN, 0.0D, 2.0D), Vec3.ZERO, 0.0F)));
        assertTrue(Double.isNaN(StunEligibility.shieldAngle(new Vec3(0.0D, 0.0D, Double.POSITIVE_INFINITY), Vec3.ZERO, 0.0F)));
        assertTrue(Double.isNaN(StunEligibility.shieldAngle(new Vec3(0.0D, 0.0D, 2.0D), Vec3.ZERO, Float.NaN)));
        assertTrue(Double.isNaN(StunEligibility.shieldAngle(new Vec3(0.0D, 0.0D, 2.0D), Vec3.ZERO, Float.POSITIVE_INFINITY)));
    }
}
