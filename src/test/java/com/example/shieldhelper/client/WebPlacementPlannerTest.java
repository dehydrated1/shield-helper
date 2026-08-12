package com.example.shieldhelper.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WebPlacementPlannerTest {
    @Test
    void disabledLatencyKeepsTheLegacyValidationHorizon() {
        assertEquals(4, WebPlacementPlanner.validationHorizonTicks(-1));
        assertEquals(4, WebPlacementPlanner.validationHorizonTicks(0));
        assertEquals(7, WebPlacementPlanner.validationHorizonTicks(3));
        assertEquals(10, WebPlacementPlanner.validationHorizonTicks(99));
    }

    @Test
    void latencyLeadMovesTheCaptureHorizonWithoutExceedingTheTrajectory() {
        assertEquals(1, WebPlacementPlanner.captureTick(8, 1, false, 0));
        assertEquals(4, WebPlacementPlanner.captureTick(8, 1, false, 3));
        assertEquals(5, WebPlacementPlanner.captureTick(8, 99, true, 4));
        assertEquals(7, WebPlacementPlanner.captureTick(8, 99, false, 4));
    }

    @Test
    void acceptsPlacementsNearThePlayerTargetLine() {
        Vec3 player = new Vec3(0.0D, 0.0D, 0.0D);
        Vec3 target = new Vec3(4.0D, 0.0D, 0.0D);

        assertTrue(WebPlacementPlanner.isBetween(player, target, new BlockPos(1, 0, 0)));
        assertTrue(WebPlacementPlanner.isBetween(player, target, new BlockPos(4, 0, 0)));
    }

    @Test
    void rejectsPlacementsFarOffLineOrBehindThePlayer() {
        Vec3 player = new Vec3(0.0D, 0.0D, 0.0D);
        Vec3 target = new Vec3(4.0D, 0.0D, 0.0D);

        assertFalse(WebPlacementPlanner.isBetween(player, target, new BlockPos(1, 0, 3)));
        assertFalse(WebPlacementPlanner.isBetween(player, target, new BlockPos(-3, 0, 0)));
        assertFalse(WebPlacementPlanner.isBetween(player, player, new BlockPos(0, 0, 0)));
    }

    @Test
    void predictsShortGroundedMotionWithHorizontalDrag() {
        List<Vec3> trajectory = WebPlacementPlanner.predictShortHorizon(
                new Vec3(0.0D, 64.0D, 0.0D),
                new Vec3(0.6D, 0.0D, 0.0D),
                true,
                2
        );

        assertEquals(3, trajectory.size());
        assertEquals(0.6D, trajectory.get(1).x, 1.0E-6D);
        assertEquals(1.146D, trajectory.get(2).x, 1.0E-6D);
        assertEquals(64.0D, trajectory.get(2).y, 1.0E-6D);
    }

    @Test
    void candidateCellsCoverCurrentAndPredictedLowerBody() {
        List<BlockPos> candidates = WebPlacementPlanner.candidateCells(
                List.of(
                        new Vec3(0.4D, 64.0D, 0.5D),
                        new Vec3(1.4D, 64.0D, 0.5D)
                ),
                0.6D
        );

        assertTrue(candidates.contains(new BlockPos(0, 64, 0)));
        assertTrue(candidates.contains(new BlockPos(1, 64, 0)));
    }

    @Test
    void recoveryCandidatesExcludeOnlyTheFirstAttemptedBlock() {
        BlockPos firstAttempt = new BlockPos(0, 64, 0);
        List<Vec3> trajectory = List.of(
                new Vec3(0.4D, 64.0D, 0.5D),
                new Vec3(1.4D, 64.0D, 0.5D)
        );

        List<BlockPos> recoveryCandidates = WebPlacementPlanner.candidateCells(
                trajectory,
                0.6D,
                firstAttempt
        );

        assertFalse(recoveryCandidates.contains(firstAttempt));
        assertTrue(recoveryCandidates.contains(new BlockPos(1, 64, 0)));
        assertTrue(recoveryCandidates.contains(new BlockPos(0, 65, 0)));
        assertTrue(WebPlacementPlanner.candidateCells(trajectory, 0.6D, null)
                .contains(firstAttempt));
        assertFalse(WebPlacementPlanner.candidateCells(trajectory, 0.6D, null)
                .contains(new BlockPos(0, 65, 0)));
        assertTrue(WebPlacementPlanner.candidateCells(trajectory, 0.6D, null, true)
                .contains(new BlockPos(0, 65, 0)));
    }

    @Test
    void captureScoreCanPreferLeadCellDespiteExtraRotationTick() {
        Vec3 predictedFeet = new Vec3(1.45D, 64.0D, 0.5D);
        double staleScore = WebPlacementPlanner.candidateScore(
                new BlockPos(0, 64, 0),
                predictedFeet,
                0.6D,
                1,
                1.0D
        );
        double leadScore = WebPlacementPlanner.candidateScore(
                new BlockPos(1, 64, 0),
                predictedFeet,
                0.6D,
                2,
                31.0D
        );

        assertTrue(leadScore < staleScore);
    }

    @Test
    void estimatesRotationTicksFromBothYawAndPitchCaps() {
        assertEquals(1, WebPlacementPlanner.estimateRotationTicks(
                0.0F, 0.0F, new RotationMath.Rotation(29.0F, 19.0F)
        ));
        assertEquals(2, WebPlacementPlanner.estimateRotationTicks(
                0.0F, 0.0F, new RotationMath.Rotation(31.0F, 19.0F)
        ));
        assertEquals(2, WebPlacementPlanner.estimateRotationTicks(
                0.0F, 0.0F, new RotationMath.Rotation(1.0F, 21.0F)
        ));
    }

    @Test
    void aggressiveModeSamplesNineInsetPointsAcrossEachFace() {
        BlockPos clickedPos = new BlockPos(2, 3, 4);

        List<Vec3> points = WebPlacementPlanner.faceHitLocations(
                clickedPos,
                Direction.UP,
                true
        );

        assertEquals(9, points.size());
        assertEquals(new Vec3(2.5D, 4.0D, 4.5D), points.get(0));
        assertTrue(points.contains(new Vec3(2.15D, 4.0D, 4.15D)));
        assertTrue(points.contains(new Vec3(2.5D, 4.0D, 4.5D)));
        assertTrue(points.contains(new Vec3(2.85D, 4.0D, 4.85D)));
        assertEquals(
                List.of(new Vec3(3.0D, 3.5D, 4.5D)),
                WebPlacementPlanner.faceHitLocations(clickedPos, Direction.EAST, false)
        );
    }
}
