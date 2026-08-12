package com.example.shieldhelper.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SmartWebDecisionTest {
    private static final BlockPos WEB_POS = new BlockPos(0, 64, 0);

    @Test
    void confirmedCenteredAndSlowedTargetConservesTheSecondWeb() {
        AABB centered = new AABB(0.2D, 64.0D, 0.2D, 0.8D, 65.8D, 0.8D);

        SmartWebDecision.Assessment assessment = SmartWebDecision.assess(
                centered,
                new Vec3(0.02D, 0.0D, 0.01D),
                WEB_POS
        );

        assertTrue(assessment.secure());
        assertTrue(assessment.centered());
        assertTrue(assessment.slowed());
        assertEquals(
                SmartWebDecision.Action.SKIP_SECURE,
                SmartWebDecision.decide(centered, new Vec3(0.02D, 0.0D, 0.01D),
                        WEB_POS, true, 12, 2)
        );
    }

    @Test
    void outwardEdgeMovementSpendsOnlyAboveTheReserve() {
        AABB eastEdge = new AABB(0.65D, 64.0D, 0.2D, 1.25D, 65.8D, 0.8D);
        Vec3 outward = new Vec3(0.12D, 0.0D, 0.0D);

        assertFalse(SmartWebDecision.assess(eastEdge, outward, WEB_POS).secure());
        assertEquals(
                SmartWebDecision.Action.SPEND_ESCAPE,
                SmartWebDecision.decide(eastEdge, outward, WEB_POS, true, 3, 2)
        );
        assertEquals(
                SmartWebDecision.Action.HOLD_RESERVE,
                SmartWebDecision.decide(eastEdge, outward, WEB_POS, true, 2, 2)
        );
    }

    @Test
    void inwardSlowMovementCanRemainSecureNearAnEdge() {
        AABB eastEdge = new AABB(0.62D, 64.0D, 0.2D, 1.22D, 65.8D, 0.8D);

        SmartWebDecision.Assessment assessment = SmartWebDecision.assess(
                eastEdge,
                new Vec3(-0.04D, 0.0D, 0.0D),
                WEB_POS
        );

        assertTrue(assessment.predictedTrapped());
        assertTrue(assessment.secure());
    }

    @Test
    void jumpingOutSpendsAnEscapeWeb() {
        AABB highFeet = new AABB(0.2D, 64.72D, 0.2D, 0.8D, 66.52D, 0.8D);
        Vec3 jump = new Vec3(0.0D, 0.42D, 0.0D);

        SmartWebDecision.Assessment assessment = SmartWebDecision.assess(
                highFeet,
                jump,
                WEB_POS
        );

        assertTrue(assessment.jumpingOut());
        assertEquals(
                SmartWebDecision.Action.SPEND_ESCAPE,
                SmartWebDecision.decide(highFeet, jump, WEB_POS, true, 5, 2)
        );
    }

    @Test
    void missingFirstWebRecoversEvenAtTheReserveOrDuringInventoryPrediction() {
        AABB target = new AABB(0.2D, 64.0D, 0.2D, 0.8D, 65.8D, 0.8D);

        assertEquals(
                SmartWebDecision.Action.SPEND_RECOVERY,
                SmartWebDecision.decide(target, Vec3.ZERO, WEB_POS, false, 1, 2)
        );
        assertEquals(
                SmartWebDecision.Action.SPEND_RECOVERY,
                SmartWebDecision.decide(target, Vec3.ZERO, WEB_POS, false, 0, 2)
        );
    }

    @Test
    void confirmedSecureWebWinsRegardlessOfLocalInteractionResult() {
        AABB target = new AABB(0.2D, 64.0D, 0.2D, 0.8D, 65.8D, 0.8D);

        assertEquals(
                SmartWebDecision.Action.SKIP_SECURE,
                SmartWebDecision.decide(target, Vec3.ZERO, WEB_POS, true, 8, 2)
        );
    }

    @Test
    void outwardEscapeIsDetectedPerAxisDespiteStrongInwardMotionOnTheOtherAxis() {
        AABB northEastEdge = new AABB(0.65D, 64.0D, 0.65D, 1.25D, 65.8D, 1.25D);
        Vec3 mixedDirection = new Vec3(0.16D, 0.0D, -0.40D);

        assertTrue(
                SmartWebDecision.assess(northEastEdge, mixedDirection, WEB_POS).horizontalExit()
        );
    }
}
