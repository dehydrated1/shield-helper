package com.example.shieldhelper.client;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class TargetMotionTrackerTest {
    @Test
    void interpolationGoalsRecoverWalkingWhenEntityMotionIsUnavailable() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 0L);
        estimator.sample(new Vec3(0.1D, 0.0D, 0.0D), new Vec3(0.28D, 0.0D, 0.0D), 1L);
        estimator.sample(new Vec3(0.2D, 0.0D, 0.0D), new Vec3(0.56D, 0.0D, 0.0D), 2L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                new Vec3(0.2D, 0.0D, 0.0D),
                new Vec3(0.56D, 0.0D, 0.0D),
                true,
                2L
        );

        assertEquals(0.56D, snapshot.feetPosition().x, 1.0E-6D);
        assertEquals(0.28D, snapshot.velocity().x, 1.0E-6D);
        assertEquals(0.0D, snapshot.velocity().y, 1.0E-6D);
        assertTrue(snapshot.grounded());
        assertTrue(snapshot.confident());
        assertEquals(0, snapshot.ageTicks());
    }

    @Test
    void sharpStrafeReversalImmediatelyDropsOppositeHistory() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 0L);
        estimator.sample(new Vec3(0.25D, 0.0D, 0.0D), new Vec3(0.25D, 0.0D, 0.0D), 1L);
        estimator.sample(new Vec3(0.5D, 0.0D, 0.0D), new Vec3(0.5D, 0.0D, 0.0D), 2L);
        estimator.sample(new Vec3(0.75D, 0.0D, 0.0D), new Vec3(0.75D, 0.0D, 0.0D), 3L);
        estimator.sample(new Vec3(0.5D, 0.0D, 0.0D), new Vec3(0.5D, 0.0D, 0.0D), 4L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                new Vec3(0.5D, 0.0D, 0.0D),
                new Vec3(0.5D, 0.0D, 0.0D),
                true,
                4L
        );

        assertTrue(snapshot.confident());
        assertEquals(-0.25D, snapshot.velocity().x, 1.0E-6D);
    }

    @Test
    void accelerationInfluencesTheEstimateOnItsFirstSample() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 0L);
        estimator.sample(new Vec3(0.2D, 0.0D, 0.0D), new Vec3(0.2D, 0.0D, 0.0D), 1L);
        estimator.sample(new Vec3(0.4D, 0.0D, 0.0D), new Vec3(0.4D, 0.0D, 0.0D), 2L);
        estimator.sample(new Vec3(0.6D, 0.0D, 0.0D), new Vec3(0.6D, 0.0D, 0.0D), 3L);
        estimator.sample(new Vec3(1.0D, 0.0D, 0.0D), new Vec3(1.0D, 0.0D, 0.0D), 4L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                new Vec3(1.0D, 0.0D, 0.0D),
                new Vec3(1.0D, 0.0D, 0.0D),
                true,
                4L
        );

        assertEquals(0.35D, snapshot.velocity().x, 1.0E-6D);
    }

    @Test
    void materialTurnDropsTheOldDirectionBeforePlanning() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 0L);
        estimator.sample(new Vec3(0.3D, 0.0D, 0.0D), new Vec3(0.3D, 0.0D, 0.0D), 1L);
        estimator.sample(new Vec3(0.6D, 0.0D, 0.0D), new Vec3(0.6D, 0.0D, 0.0D), 2L);
        Vec3 turned = new Vec3(0.75D, 0.0D, 0.259807621D);
        estimator.sample(turned, turned, 3L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                turned,
                turned,
                true,
                3L
        );

        assertEquals(0.15D, snapshot.velocity().x, 1.0E-6D);
        assertEquals(0.259807621D, snapshot.velocity().z, 1.0E-6D);
    }

    @Test
    void aLateGoalInTheSameClientTickUpdatesVelocityImmediately() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 0L);
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 1L);
        estimator.sample(Vec3.ZERO, new Vec3(0.3D, 0.0D, 0.0D), 1L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                Vec3.ZERO,
                new Vec3(0.3D, 0.0D, 0.0D),
                true,
                1L
        );

        assertTrue(snapshot.confident());
        assertEquals(0.3D, snapshot.velocity().x, 1.0E-6D);
    }

    @Test
    void staleMotionExpiresInsteadOfPredictingAnOldDirection() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 0L);
        estimator.sample(new Vec3(0.2D, 0.0D, 0.0D), new Vec3(0.3D, 0.0D, 0.0D), 1L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                new Vec3(0.3D, 0.0D, 0.0D),
                new Vec3(0.3D, 0.0D, 0.0D),
                true,
                5L
        );

        assertFalse(snapshot.confident());
        assertEquals(Vec3.ZERO, snapshot.velocity());
    }

    @Test
    void settledInterpolationStopsInsteadOfRetainingTheLastRunDirection() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 0L);
        estimator.sample(new Vec3(0.2D, 0.0D, 0.0D), new Vec3(0.3D, 0.0D, 0.0D), 1L);
        estimator.sample(new Vec3(0.3D, 0.0D, 0.0D), new Vec3(0.3D, 0.0D, 0.0D), 2L);
        estimator.sample(new Vec3(0.3D, 0.0D, 0.0D), new Vec3(0.3D, 0.0D, 0.0D), 3L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                new Vec3(0.3D, 0.0D, 0.0D),
                new Vec3(0.3D, 0.0D, 0.0D),
                true,
                3L
        );

        assertFalse(snapshot.confident());
        assertEquals(Vec3.ZERO, snapshot.velocity());
    }

    @Test
    void implausiblePositionBurstResetsTheEstimate() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 0L);
        estimator.sample(new Vec3(0.2D, 0.0D, 0.0D), new Vec3(0.25D, 0.0D, 0.0D), 1L);
        estimator.sample(new Vec3(5.0D, 0.0D, 0.0D), new Vec3(5.0D, 0.0D, 0.0D), 2L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                new Vec3(5.0D, 0.0D, 0.0D),
                new Vec3(5.0D, 0.0D, 0.0D),
                true,
                2L
        );

        assertFalse(snapshot.confident());
        assertEquals(Vec3.ZERO, snapshot.velocity());
    }

    @Test
    void unchangedNetworkGoalFallsBackToFreshRenderedInterpolation() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, new Vec3(0.6D, 0.0D, 0.0D), 0L);
        estimator.sample(new Vec3(0.2D, 0.0D, 0.0D), new Vec3(0.6D, 0.0D, 0.0D), 1L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                new Vec3(0.2D, 0.0D, 0.0D),
                new Vec3(0.6D, 0.0D, 0.0D),
                true,
                1L
        );

        assertTrue(snapshot.confident());
        assertEquals(0.2D, snapshot.velocity().x, 1.0E-6D);
    }

    @Test
    void fresherRenderedSlowdownReplacesAnOldFullSpeedGoal() {
        TargetMotionTracker.Estimator estimator = new TargetMotionTracker.Estimator();
        estimator.sample(Vec3.ZERO, Vec3.ZERO, 0L);
        estimator.sample(new Vec3(0.1D, 0.0D, 0.0D), new Vec3(0.3D, 0.0D, 0.0D), 1L);
        estimator.sample(new Vec3(0.15D, 0.0D, 0.0D), new Vec3(0.3D, 0.0D, 0.0D), 2L);

        TargetMotionTracker.Snapshot snapshot = estimator.snapshot(
                new Vec3(0.15D, 0.0D, 0.0D),
                new Vec3(0.3D, 0.0D, 0.0D),
                true,
                2L
        );

        assertTrue(snapshot.confident());
        assertEquals(0.05625D, snapshot.velocity().x, 1.0E-6D);
        assertEquals(0, snapshot.ageTicks());
    }
}
