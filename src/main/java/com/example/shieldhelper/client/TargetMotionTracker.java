package com.example.shieldhelper.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Estimates remote-player locomotion from the positions used by client-side
 * interpolation. Ordinary player movement packets do not update
 * {@link LivingEntity#getDeltaMovement()}, so that value is not a useful
 * walking/strafe velocity on the client.
 */
@Environment(EnvType.CLIENT)
public final class TargetMotionTracker {
    private static final int HISTORY_SIZE = 4;
    private static final int MAXIMUM_FRESH_AGE_TICKS = 3;
    private static final double POSITION_EPSILON_SQUARED = 1.0E-10D;
    private static final double SETTLED_POSITION_EPSILON_SQUARED = 1.0E-6D;
    private static final double DIRECTION_CHANGE_MINIMUM_SPEED = 0.03D;
    private static final double DIRECTION_CHANGE_MAXIMUM_COSINE = 0.70D;
    private static final double LATEST_SAMPLE_WEIGHT = 0.75D;
    private static final double MAXIMUM_HORIZONTAL_SPEED = 1.5D;
    private static final double MAXIMUM_VERTICAL_SPEED = 1.5D;

    private static final Map<LivingEntity, Estimator> ESTIMATORS = new WeakHashMap<>();
    private static ClientLevel trackedLevel;
    private static long sampleTick;

    private TargetMotionTracker() {
    }

    /** Samples every remote player at tick start, after queued movement packets are applied. */
    public static void tick(Minecraft client) {
        ClientLevel level = client == null ? null : client.level;
        if (level == null) {
            reset();
            return;
        }
        if (trackedLevel != level) {
            reset();
            trackedLevel = level;
        }

        sampleTick++;
        ESTIMATORS.entrySet().removeIf(entry -> entry.getKey() == null
                || entry.getKey().isRemoved() || entry.getKey().level() != level);
        for (var player : level.players()) {
            if (player instanceof RemotePlayer remotePlayer && !remotePlayer.isRemoved()) {
                sample(remotePlayer, sampleTick);
            }
        }
    }

    public static void reset() {
        ESTIMATORS.clear();
        trackedLevel = null;
        sampleTick = 0L;
    }

    /**
     * Returns the freshest bounded estimate available for {@code target}. The
     * origin is the newest interpolation goal when one exists, rather than the
     * deliberately delayed rendered position.
     */
    public static Snapshot snapshot(LivingEntity target) {
        if (target == null) {
            return Snapshot.EMPTY;
        }

        Vec3 renderedFeet = feetPosition(target);
        Vec3 goalFeet = interpolationGoal(target, renderedFeet);
        Estimator estimator = ESTIMATORS.get(target);
        if (estimator != null) {
            if (target instanceof RemotePlayer remotePlayer) {
                // A packet can be handled after START_CLIENT_TICK but before the
                // local player's preparation hook. Feed that newer goal here so
                // the decision sees it now instead of one combat tick later.
                estimator.sample(renderedFeet, goalFeet, sampleTick);
            }
            return estimator.snapshot(renderedFeet, goalFeet, target.onGround(), sampleTick);
        }

        Vec3 previousPosition = target.oldPosition();
        Vec3 observedVelocity = previousPosition == null
                ? Vec3.ZERO
                : renderedFeet.subtract(previousPosition);
        observedVelocity = boundedVelocity(observedVelocity);
        boolean confident = observedVelocity.lengthSqr() > POSITION_EPSILON_SQUARED;
        return snapshot(goalFeet, observedVelocity, target.onGround(), confident, 0);
    }

    private static void sample(RemotePlayer target, long tick) {
        Vec3 renderedFeet = feetPosition(target);
        Vec3 goalFeet = interpolationGoal(target, renderedFeet);
        ESTIMATORS.computeIfAbsent(target, ignored -> new Estimator())
                .sample(renderedFeet, goalFeet, tick);
    }

    private static Vec3 interpolationGoal(LivingEntity target, Vec3 fallback) {
        if (target == null || fallback == null || !target.isInterpolating()
                || target.getInterpolation() == null) {
            return fallback;
        }
        Vec3 goal = target.getInterpolation().position();
        return isFinite(goal) ? goal : fallback;
    }

    private static Vec3 feetPosition(LivingEntity target) {
        return new Vec3(target.getX(), target.getBoundingBox().minY, target.getZ());
    }

    private static Snapshot snapshot(Vec3 origin, Vec3 velocity, boolean grounded,
                                     boolean confident, int ageTicks) {
        Vec3 safeOrigin = isFinite(origin) ? origin : Vec3.ZERO;
        Vec3 safeVelocity = boundedVelocity(velocity);
        if (grounded) {
            safeVelocity = new Vec3(safeVelocity.x, 0.0D, safeVelocity.z);
        }
        return new Snapshot(
                safeOrigin,
                safeVelocity,
                grounded,
                confident && safeVelocity.lengthSqr() > POSITION_EPSILON_SQUARED,
                Math.max(0, ageTicks)
        );
    }

    private static Vec3 boundedVelocity(Vec3 velocity) {
        if (!isFinite(velocity)) {
            return Vec3.ZERO;
        }
        double horizontalSpeed = Math.hypot(velocity.x, velocity.z);
        double horizontalScale = horizontalSpeed > MAXIMUM_HORIZONTAL_SPEED
                ? MAXIMUM_HORIZONTAL_SPEED / horizontalSpeed
                : 1.0D;
        return new Vec3(
                velocity.x * horizontalScale,
                Math.max(-MAXIMUM_VERTICAL_SPEED, Math.min(MAXIMUM_VERTICAL_SPEED, velocity.y)),
                velocity.z * horizontalScale
        );
    }

    private static boolean isPlausible(Vec3 velocity) {
        return isFinite(velocity)
                && Math.hypot(velocity.x, velocity.z) <= MAXIMUM_HORIZONTAL_SPEED
                && Math.abs(velocity.y) <= MAXIMUM_VERTICAL_SPEED;
    }

    private static boolean isFinite(Vec3 vector) {
        return vector != null
                && Double.isFinite(vector.x)
                && Double.isFinite(vector.y)
                && Double.isFinite(vector.z);
    }

    public record Snapshot(Vec3 feetPosition, Vec3 velocity, boolean grounded,
                           boolean confident, int ageTicks) {
        private static final Snapshot EMPTY = new Snapshot(
                Vec3.ZERO, Vec3.ZERO, false, false, Integer.MAX_VALUE
        );

        public Snapshot {
            if (feetPosition == null || velocity == null) {
                throw new IllegalArgumentException("motion vectors must be present");
            }
        }
    }

    /** Stateful pure estimator kept package-visible for deterministic tests. */
    static final class Estimator {
        private final ArrayDeque<Vec3> goalVelocities = new ArrayDeque<>();
        private final ArrayDeque<Vec3> renderedVelocities = new ArrayDeque<>();
        private Vec3 lastGoal;
        private Vec3 lastRendered;
        private long lastGoalSampleTick;
        private long lastRenderedSampleTick;
        private long lastGoalMotionTick = Long.MIN_VALUE;
        private long lastRenderedMotionTick = Long.MIN_VALUE;

        void sample(Vec3 renderedFeet, Vec3 goalFeet, long tick) {
            if (!isFinite(renderedFeet) || !isFinite(goalFeet)) {
                clear(renderedFeet, goalFeet, tick);
                return;
            }

            if (lastRendered != null && tick > lastRenderedSampleTick) {
                Vec3 velocity = renderedFeet.subtract(lastRendered)
                        .scale(1.0D / (tick - lastRenderedSampleTick));
                if (isPlausible(velocity)) {
                    if (velocity.lengthSqr() > POSITION_EPSILON_SQUARED) {
                        if (sharpDirectionChange(renderedVelocities, velocity)) {
                            goalVelocities.clear();
                            renderedVelocities.clear();
                        }
                        append(renderedVelocities, velocity);
                        lastRenderedMotionTick = tick;
                    } else if (renderedFeet.distanceToSqr(goalFeet)
                            <= SETTLED_POSITION_EPSILON_SQUARED) {
                        // An unchanged packet goal alone is not proof of a stop:
                        // interpolation can still be travelling toward it. Once
                        // the rendered entity has actually reached that goal,
                        // however, retaining the old run direction over-leads a
                        // stationary opponent for several combat ticks.
                        goalVelocities.clear();
                        renderedVelocities.clear();
                        lastGoalMotionTick = Long.MIN_VALUE;
                        lastRenderedMotionTick = Long.MIN_VALUE;
                    }
                } else {
                    renderedVelocities.clear();
                    lastRenderedMotionTick = Long.MIN_VALUE;
                }
            }

            boolean goalChanged = lastGoal == null
                    || goalFeet.distanceToSqr(lastGoal) > POSITION_EPSILON_SQUARED;
            if (lastGoal != null && tick > lastGoalSampleTick && goalChanged) {
                Vec3 velocity = goalFeet.subtract(lastGoal)
                        .scale(1.0D / (tick - lastGoalSampleTick));
                if (isPlausible(velocity)) {
                    if (sharpDirectionChange(goalVelocities, velocity)) {
                        goalVelocities.clear();
                        renderedVelocities.clear();
                    }
                    append(goalVelocities, velocity);
                    lastGoalMotionTick = tick;
                } else {
                    // A teleport or burst outside the physical bound must not
                    // contaminate the next combat prediction.
                    goalVelocities.clear();
                    renderedVelocities.clear();
                    lastGoalMotionTick = Long.MIN_VALUE;
                    lastRenderedMotionTick = Long.MIN_VALUE;
                }
            }

            lastRendered = renderedFeet;
            lastRenderedSampleTick = tick;
            if (goalChanged) {
                lastGoal = goalFeet;
                lastGoalSampleTick = tick;
            }
        }

        Snapshot snapshot(Vec3 renderedFeet, Vec3 goalFeet, boolean grounded, long tick) {
            int goalAge = age(tick, lastGoalMotionTick);
            int renderedAge = age(tick, lastRenderedMotionTick);
            boolean goalFresh = !goalVelocities.isEmpty()
                    && goalAge <= MAXIMUM_FRESH_AGE_TICKS;
            boolean renderedFresh = !renderedVelocities.isEmpty()
                    && renderedAge <= MAXIMUM_FRESH_AGE_TICKS;
            if (goalFresh && (!renderedFresh || goalAge <= renderedAge)) {
                return TargetMotionTracker.snapshot(
                        goalFeet,
                        responsiveVelocity(goalVelocities),
                        grounded,
                        true,
                        goalAge
                );
            }

            if (renderedFresh) {
                return TargetMotionTracker.snapshot(
                        goalFeet,
                        responsiveVelocity(renderedVelocities),
                        grounded,
                        true,
                        renderedAge
                );
            }
            if (goalFresh) {
                return TargetMotionTracker.snapshot(
                        goalFeet,
                        responsiveVelocity(goalVelocities),
                        grounded,
                        true,
                        goalAge
                );
            }
            return TargetMotionTracker.snapshot(goalFeet, Vec3.ZERO, grounded, false,
                    Math.min(goalAge, renderedAge));
        }

        private void clear(Vec3 renderedFeet, Vec3 goalFeet, long tick) {
            goalVelocities.clear();
            renderedVelocities.clear();
            lastRendered = isFinite(renderedFeet) ? renderedFeet : null;
            lastGoal = isFinite(goalFeet) ? goalFeet : null;
            lastRenderedSampleTick = tick;
            lastGoalSampleTick = tick;
            lastGoalMotionTick = Long.MIN_VALUE;
            lastRenderedMotionTick = Long.MIN_VALUE;
        }

        private static int age(long tick, long motionTick) {
            if (motionTick == Long.MIN_VALUE || tick < motionTick) {
                return Integer.MAX_VALUE;
            }
            return (int) Math.min(Integer.MAX_VALUE, tick - motionTick);
        }

        private static void append(ArrayDeque<Vec3> history, Vec3 velocity) {
            history.addLast(velocity);
            while (history.size() > HISTORY_SIZE) {
                history.removeFirst();
            }
        }

        private static boolean sharpDirectionChange(ArrayDeque<Vec3> history,
                                                    Vec3 velocity) {
            Vec3 previous = history.peekLast();
            if (previous == null) {
                return false;
            }
            double previousSpeed = Math.hypot(previous.x, previous.z);
            double currentSpeed = Math.hypot(velocity.x, velocity.z);
            if (previousSpeed < DIRECTION_CHANGE_MINIMUM_SPEED
                    || currentSpeed < DIRECTION_CHANGE_MINIMUM_SPEED) {
                return false;
            }
            double cosine = (previous.x * velocity.x + previous.z * velocity.z)
                    / (previousSpeed * currentSpeed);
            return cosine < DIRECTION_CHANGE_MAXIMUM_COSINE;
        }

        private static Vec3 median(ArrayDeque<Vec3> history) {
            List<Double> x = new ArrayList<>(history.size());
            List<Double> y = new ArrayList<>(history.size());
            List<Double> z = new ArrayList<>(history.size());
            for (Vec3 velocity : history) {
                x.add(velocity.x);
                y.add(velocity.y);
                z.add(velocity.z);
            }
            return boundedVelocity(new Vec3(median(x), median(y), median(z)));
        }

        private static Vec3 responsiveVelocity(ArrayDeque<Vec3> history) {
            Vec3 latest = history.peekLast();
            if (latest == null) {
                return Vec3.ZERO;
            }
            Vec3 stable = median(history);
            return boundedVelocity(latest.scale(LATEST_SAMPLE_WEIGHT).add(
                    stable.scale(1.0D - LATEST_SAMPLE_WEIGHT)
            ));
        }

        private static double median(List<Double> values) {
            values.sort(Comparator.naturalOrder());
            int middle = values.size() / 2;
            return values.size() % 2 == 0
                    ? (values.get(middle - 1) + values.get(middle)) * 0.5D
                    : values.get(middle);
        }
    }
}
