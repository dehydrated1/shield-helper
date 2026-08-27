package com.example.shieldhelper.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DragonEggBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

public final class WebPlacementPlanner {
    private static final int SHORT_HORIZON_TICKS = 4;
    private static final int MAXIMUM_LATENCY_LEAD_TICKS = 6;
    private static final float PLANNING_MAX_YAW_STEP_DEGREES = 30.0F;
    private static final float PLANNING_MAX_PITCH_STEP_DEGREES = 20.0F;
    private static final double CAPTURE_SCORE_WEIGHT = 1_000.0D;
    private static final double ROTATION_TICK_SCORE_WEIGHT = 10.0D;
    private static final double ROTATION_DELTA_SCORE_WEIGHT = 0.01D;
    private static final double CAPTURE_DELAY_SCORE_WEIGHT = 25.0D;
    private static final int CAPTURE_SCORE_WINDOW_TICKS = 2;
    private static final double CAPTURE_OVERLAP_EPSILON = 1.0E-7D;
    private static final double CELL_EDGE_EPSILON = 1.0E-5D;
    private static final int LANDING_PREDICTION_TICKS = 16;
    private static final int LANDING_GROUND_SEARCH_BLOCKS = 8;
    private static final double PREDICTION_GRAVITY = 0.08D;
    private static final double PREDICTION_VERTICAL_DRAG = 0.98D;
    private static final double PREDICTION_HORIZONTAL_DRAG = 0.91D;
    private static final double BETWEEN_TARGET_TOLERANCE_BLOCKS = 0.75D;
    private static final double MAX_LINE_OFFSET_BLOCKS = 1.25D;
    private static final double[] AGGRESSIVE_FACE_OFFSETS = {0.0D, -0.35D, 0.35D};
    private static final Direction[] PLACEMENT_DIRECTIONS = {
            Direction.UP,
            Direction.NORTH,
            Direction.SOUTH,
            Direction.WEST,
            Direction.EAST,
            Direction.DOWN
    };

    private final Minecraft minecraft;

    public WebPlacementPlanner(Minecraft minecraft) {
        this.minecraft = Objects.requireNonNull(minecraft, "minecraft");
    }

    public Plan findBestPlacement(LocalPlayer player, LivingEntity target) {
        return findBestPlacement(player, target, false);
    }

    public Plan findBestPlacement(LocalPlayer player, LivingEntity target,
                                  boolean aggressiveHitSampling) {
        return findBestPlacement(player, target, aggressiveHitSampling, null);
    }

    public Plan findBestPlacement(LocalPlayer player, LivingEntity target,
                                  boolean aggressiveHitSampling, BlockPos excludedWebPos) {
        return findBestPlacement(
                player,
                target,
                aggressiveHitSampling,
                excludedWebPos,
                excludedWebPos != null
        );
    }

    public Plan findBestPlacement(LocalPlayer player, LivingEntity target,
                                  boolean aggressiveHitSampling, BlockPos excludedWebPos,
                                  boolean includeUpperCandidates) {
        return findBestPlacement(
                player,
                target,
                aggressiveHitSampling,
                excludedWebPos,
                includeUpperCandidates,
                plan -> true
        );
    }

    public Plan findBestPlacement(LocalPlayer player, LivingEntity target,
                                  boolean aggressiveHitSampling, BlockPos excludedWebPos,
                                  boolean includeUpperCandidates,
                                  Predicate<Plan> candidateFilter) {
        return findBestPlacement(
                player,
                target,
                aggressiveHitSampling,
                excludedWebPos,
                includeUpperCandidates,
                candidateFilter,
                0
        );
    }

    public Plan findBestPlacement(LocalPlayer player, LivingEntity target,
                                  boolean aggressiveHitSampling, BlockPos excludedWebPos,
                                  boolean includeUpperCandidates,
                                  Predicate<Plan> candidateFilter,
                                  int latencyLeadTicks) {
        return findBestPlacement(
                player,
                target,
                aggressiveHitSampling,
                excludedWebPos,
                includeUpperCandidates,
                candidateFilter,
                latencyLeadTicks,
                TargetMotionTracker.snapshot(target)
        );
    }

    public Plan findBestPlacement(LocalPlayer player, LivingEntity target,
                                  boolean aggressiveHitSampling, BlockPos excludedWebPos,
                                  boolean includeUpperCandidates,
                                  Predicate<Plan> candidateFilter,
                                  int latencyLeadTicks,
                                  TargetMotionTracker.Snapshot targetMotion) {
        if (player == null || target == null) {
            return null;
        }
        Predicate<Plan> effectiveFilter = candidateFilter == null ? plan -> true : candidateFilter;
        int leadTicks = Math.max(0, Math.min(MAXIMUM_LATENCY_LEAD_TICKS, latencyLeadTicks));

        TargetMotionTracker.Snapshot motion = usableMotion(target, targetMotion);
        Vec3 targetFeet = motion.feetPosition();
        Vec3 targetVelocity = motion.velocity();
        boolean grounded = motion.grounded();
        List<Vec3> trajectory = predictShortHorizon(
                targetFeet,
                targetVelocity,
                grounded,
                SHORT_HORIZON_TICKS + leadTicks + CAPTURE_SCORE_WINDOW_TICKS
        );
        AABB targetBoxAtOrigin = targetBoxAtOrigin(target, targetFeet);
        double targetWidth = targetWidth(target);
        int firstCandidateTick = Math.min(leadTicks, Math.max(0, trajectory.size() - 1));
        List<Vec3> candidateTrajectory = trajectory.subList(firstCandidateTick, trajectory.size());

        Plan bestPlan = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (BlockPos candidatePos : candidateCells(
                candidateTrajectory,
                targetWidth,
                excludedWebPos,
                includeUpperCandidates
        )) {
            Plan plan = findPlacement(
                    player,
                    target,
                    candidatePos,
                    aggressiveHitSampling,
                    effectiveFilter,
                    leadTicks,
                    motion
            );
            if (plan == null) {
                continue;
            }

            int rotationTicks = estimateRotationTicks(
                    player.getYRot(),
                    player.getXRot(),
                    plan.rotation()
            );
            int scoringRotationTicks = aggressiveHitSampling ? 1 : rotationTicks;
            int captureTick = captureTick(
                    trajectory.size(),
                    rotationTicks,
                    aggressiveHitSampling,
                    leadTicks
            );
            CaptureAssessment capture = assessCapture(
                    candidatePos,
                    targetBoxAtOrigin,
                    targetFeet,
                    trajectory,
                    captureTick,
                    Math.min(
                            trajectory.size() - 1,
                            captureTick + CAPTURE_SCORE_WINDOW_TICKS
                    )
            );
            if (!capture.captures()) {
                continue;
            }
            double rotationDelta = RotationMath.deltaDegrees(
                    player.getYRot(),
                    player.getXRot(),
                    plan.rotation()
            );
            double score = candidateScore(
                    capture,
                    scoringRotationTicks,
                    rotationDelta
            );
            if (score < bestScore) {
                bestScore = score;
                bestPlan = plan;
            }
        }
        if (bestPlan != null) {
            return bestPlan;
        }

        BlockPos landingPos = predictLandingWebPos(target, motion);
        Plan landingPlan = landingPos != null
                && !landingPos.equals(BlockPos.containing(targetFeet))
                && !landingPos.equals(excludedWebPos)
                ? findPlacement(
                        player,
                        target,
                        landingPos,
                        aggressiveHitSampling,
                        effectiveFilter,
                        leadTicks,
                        motion
                )
                : null;
        return landingPlan != null && capturesTargetAtOrAfter(
                target,
                landingPlan.webPos(),
                motion,
                leadTicks,
                LANDING_PREDICTION_TICKS
        ) ? landingPlan : null;
    }

    public boolean isPlanValid(LocalPlayer player, LivingEntity target, Plan plan) {
        return isPlanValid(player, target, plan, 0);
    }

    public boolean isPlanValid(LocalPlayer player, LivingEntity target, Plan plan,
                               int latencyLeadTicks) {
        return isPlanValid(
                player,
                target,
                plan,
                latencyLeadTicks,
                TargetMotionTracker.snapshot(target)
        );
    }

    public boolean isPlanValid(LocalPlayer player, LivingEntity target, Plan plan,
                               int latencyLeadTicks,
                               TargetMotionTracker.Snapshot targetMotion) {
        TargetMotionTracker.Snapshot motion = usableMotion(target, targetMotion);
        return player != null && target != null && plan != null
                && isWebBetween(player, target, plan.webPos(), latencyLeadTicks, motion)
                && capturesTargetAtOrAfter(
                target,
                plan.webPos(),
                motion,
                Math.max(0, latencyLeadTicks),
                motion.grounded() ? SHORT_HORIZON_TICKS : LANDING_PREDICTION_TICKS
        )
                && isPlacementPlanValid(player, plan);
    }

    public BlockHitResult exactCameraHit(LocalPlayer player, LivingEntity target, Plan plan) {
        return exactCameraHit(player, target, plan, 0);
    }

    public BlockHitResult exactCameraHit(LocalPlayer player, LivingEntity target, Plan plan,
                                         int latencyLeadTicks) {
        return exactCameraHit(
                player,
                target,
                plan,
                latencyLeadTicks,
                TargetMotionTracker.snapshot(target)
        );
    }

    public BlockHitResult exactCameraHit(LocalPlayer player, LivingEntity target, Plan plan,
                                         int latencyLeadTicks,
                                         TargetMotionTracker.Snapshot targetMotion) {
        if (!isPlanValid(player, target, plan, latencyLeadTicks, targetMotion)) {
            return null;
        }

        return exactCameraPlacementHit(player, plan);
    }

    /**
     * Finds vanilla placement geometry for one already-selected cell. Unlike the
     * web planner, this does not require the cell to overlap the target's path.
     */
    Plan findPlacementAt(LocalPlayer player, BlockPos placementPos,
                         boolean aggressiveHitSampling, Predicate<Plan> candidateFilter) {
        if (player == null || placementPos == null) {
            return null;
        }
        Predicate<Plan> effectiveFilter = candidateFilter == null ? plan -> true : candidateFilter;
        BlockHitResult hitResult = findPlacementHit(
                player,
                placementPos,
                aggressiveHitSampling,
                effectiveFilter
        );
        RotationMath.Rotation rotation = hitResult == null
                ? null
                : RotationMath.toTarget(player.getEyePosition(), hitResult.getLocation());
        return rotation == null ? null : new Plan(placementPos.immutable(), hitResult, rotation);
    }

    boolean isPlacementPlanValid(LocalPlayer player, Plan plan) {
        return player != null && plan != null
                && isValidPlacementHit(player, plan.intendedHit(), plan.webPos())
                && rayReachesPlannedFace(player, plan.intendedHit());
    }

    BlockHitResult exactCameraPlacementHit(LocalPlayer player, Plan plan) {
        if (!isPlacementPlanValid(player, plan) || this.minecraft.level == null) {
            return null;
        }

        double maxDistance = player.blockInteractionRange() - 0.05D;
        if (maxDistance <= 0.0D) {
            return null;
        }

        Vec3 eyePosition = player.getEyePosition();
        Vec3 end = eyePosition.add(player.getViewVector(1.0F).scale(maxDistance));
        BlockHitResult actualHit = this.minecraft.level.clip(new ClipContext(
                eyePosition,
                end,
                placementClipMode(),
                ClipContext.Fluid.NONE,
                player
        ));
        if (!matchesPlannedFace(actualHit, plan.intendedHit())) {
            return null;
        }

        return isValidPlacementHit(player, actualHit, plan.webPos()) ? actualHit : null;
    }

    static boolean isBetween(Vec3 playerFeet, Vec3 targetFeet, BlockPos webPos) {
        if (playerFeet == null || targetFeet == null || webPos == null) {
            return false;
        }

        Vec3 webCenter = Vec3.atCenterOf(webPos);
        double toTargetX = targetFeet.x - playerFeet.x;
        double toTargetZ = targetFeet.z - playerFeet.z;
        double targetDistance = Math.sqrt(toTargetX * toTargetX + toTargetZ * toTargetZ);
        if (targetDistance <= 1.0E-5D) {
            return false;
        }

        double toWebX = webCenter.x - playerFeet.x;
        double toWebZ = webCenter.z - playerFeet.z;
        double projection = (toWebX * toTargetX + toWebZ * toTargetZ) / targetDistance;
        if (projection < -BETWEEN_TARGET_TOLERANCE_BLOCKS || projection > targetDistance + 3.0D) {
            return false;
        }

        double perpendicularX = toWebX - toTargetX / targetDistance * projection;
        double perpendicularZ = toWebZ - toTargetZ / targetDistance * projection;
        return perpendicularX * perpendicularX + perpendicularZ * perpendicularZ
                <= MAX_LINE_OFFSET_BLOCKS * MAX_LINE_OFFSET_BLOCKS;
    }

    private Plan findPlacement(LocalPlayer player, LivingEntity target, BlockPos webPos,
                               boolean aggressiveHitSampling,
                               Predicate<Plan> candidateFilter,
                               int latencyLeadTicks,
                               TargetMotionTracker.Snapshot targetMotion) {
        if (webPos == null || !isWebBetween(
                player,
                target,
                webPos,
                latencyLeadTicks,
                targetMotion
        )) {
            return null;
        }
        return findPlacementAt(player, webPos, aggressiveHitSampling, candidateFilter);
    }

    private BlockHitResult findPlacementHit(LocalPlayer player, BlockPos webPos,
                                            boolean aggressiveHitSampling,
                                            Predicate<Plan> candidateFilter) {
        if (this.minecraft.level == null || player == null || !canPlaceCobwebAt(webPos)) {
            return null;
        }

        BlockHitResult bestHit = null;
        int bestRotationTicks = Integer.MAX_VALUE;
        double bestFaceOffsetSquared = Double.POSITIVE_INFINITY;
        double bestRotationDelta = Double.POSITIVE_INFINITY;
        for (Direction direction : PLACEMENT_DIRECTIONS) {
            BlockPos clickedPos = webPos.relative(direction.getOpposite());
            if (!isLoadedWorldPos(clickedPos)) {
                continue;
            }
            if (PredictedSupportTracker.isUnacknowledgedSupport(player, clickedPos)) {
                continue;
            }

            BlockState clickedState = this.minecraft.level.getBlockState(clickedPos);
            if (!isSafePlacementSupport(clickedPos, clickedState)) {
                continue;
            }

            Vec3 faceCenter = Vec3.atCenterOf(clickedPos).add(
                    direction.getStepX() * 0.5D,
                    direction.getStepY() * 0.5D,
                    direction.getStepZ() * 0.5D
            );
            for (Vec3 hitLocation : faceHitLocations(clickedPos, direction, aggressiveHitSampling)) {
                BlockHitResult hitResult = new BlockHitResult(hitLocation, direction, clickedPos, false);
                if (!isValidPlacementHit(player, hitResult, webPos)
                        || !rayReachesPlannedFace(player, hitResult)) {
                    continue;
                }

                RotationMath.Rotation rotation = RotationMath.toTarget(player.getEyePosition(), hitLocation);
                Plan candidate = rotation == null
                        ? null
                        : new Plan(webPos.immutable(), hitResult, rotation);
                if (candidate == null || !candidateFilter.test(candidate)) {
                    continue;
                }
                int rotationTicks = estimateRotationTicks(player.getYRot(), player.getXRot(), rotation);
                double faceOffsetSquared = hitLocation.distanceToSqr(faceCenter);
                double rotationDelta = RotationMath.deltaDegrees(player.getYRot(), player.getXRot(), rotation);
                if (rotationTicks < bestRotationTicks
                        || rotationTicks == bestRotationTicks
                        && (faceOffsetSquared < bestFaceOffsetSquared
                        || faceOffsetSquared == bestFaceOffsetSquared
                        && rotationDelta < bestRotationDelta)) {
                    bestRotationTicks = rotationTicks;
                    bestFaceOffsetSquared = faceOffsetSquared;
                    bestRotationDelta = rotationDelta;
                    bestHit = hitResult;
                }
            }
        }

        return bestHit;
    }

    static List<Vec3> faceHitLocations(BlockPos clickedPos, Direction direction,
                                       boolean aggressiveHitSampling) {
        if (clickedPos == null || direction == null) {
            return List.of();
        }

        Vec3 faceCenter = Vec3.atCenterOf(clickedPos).add(
                direction.getStepX() * 0.5D,
                direction.getStepY() * 0.5D,
                direction.getStepZ() * 0.5D
        );
        if (!aggressiveHitSampling) {
            return List.of(faceCenter);
        }

        List<Vec3> locations = new ArrayList<>(9);
        for (double firstOffset : AGGRESSIVE_FACE_OFFSETS) {
            for (double secondOffset : AGGRESSIVE_FACE_OFFSETS) {
                Vec3 location = switch (direction.getAxis()) {
                    case X -> faceCenter.add(0.0D, firstOffset, secondOffset);
                    case Y -> faceCenter.add(firstOffset, 0.0D, secondOffset);
                    case Z -> faceCenter.add(firstOffset, secondOffset, 0.0D);
                };
                locations.add(location);
            }
        }
        return List.copyOf(locations);
    }

    private BlockPos predictLandingWebPos(LivingEntity target,
                                          TargetMotionTracker.Snapshot targetMotion) {
        if (this.minecraft.level == null) {
            return null;
        }

        TargetMotionTracker.Snapshot motion = usableMotion(target, targetMotion);
        Vec3 position = motion.feetPosition();
        Vec3 velocity = motion.velocity();
        for (int tick = 1; tick <= LANDING_PREDICTION_TICKS; tick++) {
            position = position.add(velocity);
            if (velocity.y <= 0.0D) {
                BlockPos landingPos = findLandingWebCandidate(BlockPos.containing(position));
                if (landingPos != null) {
                    return landingPos.immutable();
                }
            }

            velocity = new Vec3(
                    velocity.x * PREDICTION_HORIZONTAL_DRAG,
                    (velocity.y - PREDICTION_GRAVITY) * PREDICTION_VERTICAL_DRAG,
                    velocity.z * PREDICTION_HORIZONTAL_DRAG
            );
        }

        return findNearestLandingWebCandidate(BlockPos.containing(position));
    }

    private BlockPos findNearestLandingWebCandidate(BlockPos startPos) {
        for (int blocksBelow = 0; blocksBelow <= LANDING_GROUND_SEARCH_BLOCKS; blocksBelow++) {
            BlockPos landingPos = findLandingWebCandidate(startPos.below(blocksBelow));
            if (landingPos != null) {
                return landingPos.immutable();
            }
        }
        return null;
    }

    private BlockPos findLandingWebCandidate(BlockPos feetPos) {
        BlockPos landingPos = normalizeLandingWebPos(feetPos);
        return landingPos != null ? landingPos : normalizeLandingWebPos(feetPos.above());
    }

    private BlockPos normalizeLandingWebPos(BlockPos webPos) {
        return isLoadedWorldPos(webPos) && canPlaceCobwebAt(webPos) && isLandingSupport(webPos.below())
                ? webPos
                : null;
    }

    private boolean isLandingSupport(BlockPos pos) {
        if (!isLoadedWorldPos(pos)) {
            return false;
        }
        BlockState state = this.minecraft.level.getBlockState(pos);
        return !state.isAir() && !state.canBeReplaced();
    }

    private boolean isLoadedWorldPos(BlockPos pos) {
        return this.minecraft.level != null && pos != null
                && this.minecraft.level.isInWorldBounds(pos)
                && this.minecraft.level.isLoaded(pos);
    }

    private boolean canPlaceCobwebAt(BlockPos webPos) {
        LocalPlayer player = this.minecraft.player;
        if (this.minecraft.level == null || player == null || webPos == null || !isLoadedWorldPos(webPos)
                || !this.minecraft.level.mayInteract(player, webPos)) {
            return false;
        }

        BlockState placementState = this.minecraft.level.getBlockState(webPos);
        return isUsableWebDestination(
                placementState,
                PredictedSupportTracker.isUnacknowledgedSupport(player, webPos)
        ) && placementCellAvoidsPlayer(webPos, player.getBoundingBox());
    }

    private boolean isValidPlacementHit(LocalPlayer player, BlockHitResult hitResult, BlockPos webPos) {
        if (player == null || hitResult == null || !canPlaceCobwebAt(webPos)
                || PredictedSupportTracker.isUnacknowledgedSupport(
                player,
                hitResult.getBlockPos()
        )) {
            return false;
        }
        BlockPos supportPos = hitResult.getBlockPos();
        if (!isLoadedWorldPos(supportPos)
                || !isSafePlacementSupport(
                supportPos,
                this.minecraft.level.getBlockState(supportPos)
        )) {
            return false;
        }
        BlockPos expectedPlacementPos = expectedPlacementPos(hitResult);
        return webPos.equals(expectedPlacementPos) && isReachableBlockHit(player, hitResult);
    }

    private BlockPos expectedPlacementPos(BlockHitResult hitResult) {
        if (this.minecraft.level == null || hitResult == null) {
            return null;
        }

        BlockPos clickedPos = hitResult.getBlockPos();
        if (!isLoadedWorldPos(clickedPos)) {
            return null;
        }

        BlockState clickedState = this.minecraft.level.getBlockState(clickedPos);
        return clickedState.canBeReplaced() ? clickedPos : clickedPos.relative(hitResult.getDirection());
    }

    private boolean isReachableBlockHit(LocalPlayer player, BlockHitResult hitResult) {
        if (player == null || hitResult == null) {
            return false;
        }
        double maxDistance = player.blockInteractionRange() - 0.05D;
        return maxDistance > 0.0D
                && player.getEyePosition().distanceToSqr(hitResult.getLocation()) <= maxDistance * maxDistance;
    }

    private boolean isWebBetween(LocalPlayer player, LivingEntity target, BlockPos webPos,
                                 int latencyLeadTicks,
                                 TargetMotionTracker.Snapshot targetMotion) {
        if (player == null || target == null) {
            return false;
        }

        TargetMotionTracker.Snapshot motion = usableMotion(target, targetMotion);
        Vec3 playerFeet = feetPosition(player);
        Vec3 targetFeet = motion.feetPosition();
        if (isBetween(playerFeet, targetFeet, webPos)) {
            return true;
        }

        int leadTicks = Math.max(
                0,
                Math.min(MAXIMUM_LATENCY_LEAD_TICKS, latencyLeadTicks)
        );
        List<Vec3> trajectory = predictShortHorizon(
                targetFeet,
                motion.velocity(),
                motion.grounded(),
                motion.grounded()
                        ? validationHorizonTicks(leadTicks)
                        : Math.max(
                                validationHorizonTicks(leadTicks),
                                leadTicks + LANDING_PREDICTION_TICKS
                        )
        );
        for (int tick = 1; tick < trajectory.size(); tick++) {
            if (isBetween(playerFeet, trajectory.get(tick), webPos)) {
                return true;
            }
        }
        return false;
    }

    static int validationHorizonTicks(int latencyLeadTicks) {
        int leadTicks = Math.max(
                0,
                Math.min(MAXIMUM_LATENCY_LEAD_TICKS, latencyLeadTicks)
        );
        return SHORT_HORIZON_TICKS + leadTicks;
    }

    private static boolean capturesTargetAtOrAfter(
            LivingEntity target,
            BlockPos webPos,
            TargetMotionTracker.Snapshot targetMotion,
            int arrivalLeadTicks,
            int futureHorizonTicks
    ) {
        if (target == null || webPos == null) {
            return false;
        }
        TargetMotionTracker.Snapshot motion = usableMotion(target, targetMotion);
        int arrivalTick = Math.max(0, Math.min(MAXIMUM_LATENCY_LEAD_TICKS, arrivalLeadTicks));
        int predictionTicks = arrivalTick + Math.max(0, futureHorizonTicks);
        List<Vec3> trajectory = predictShortHorizon(
                motion.feetPosition(),
                motion.velocity(),
                motion.grounded(),
                predictionTicks
        );
        return assessCapture(
                webPos,
                targetBoxAtOrigin(target, motion.feetPosition()),
                motion.feetPosition(),
                trajectory,
                arrivalTick,
                trajectory.size() - 1
        ).captures();
    }

    static CaptureAssessment assessCapture(BlockPos webPos, AABB targetBoxAtOrigin,
                                            Vec3 trajectoryOrigin, List<Vec3> trajectory,
                                            int firstTick, int lastTick) {
        if (webPos == null || !isFinite(targetBoxAtOrigin) || !isFinite(trajectoryOrigin)
                || trajectory == null || trajectory.isEmpty()) {
            return CaptureAssessment.NONE;
        }

        int first = Math.max(0, firstTick);
        int last = Math.min(trajectory.size() - 1, lastTick);
        if (first > last) {
            return CaptureAssessment.NONE;
        }

        AABB webBox = new AABB(webPos);
        double quality = 0.0D;
        int firstCapture = Integer.MAX_VALUE;
        for (int tick = first; tick <= last; tick++) {
            Vec3 predictedFeet = trajectory.get(tick);
            if (!isFinite(predictedFeet)) {
                continue;
            }
            AABB predictedBox = targetBoxAtOrigin.move(predictedFeet.subtract(trajectoryOrigin));
            double strength = overlapStrength(webBox, predictedBox);
            if (strength <= 0.0D) {
                continue;
            }
            if (firstCapture == Integer.MAX_VALUE) {
                firstCapture = tick;
            }
            double timingWeight = 1.0D / (1.0D + (tick - first) * 0.5D);
            quality += strength * timingWeight;
        }
        return firstCapture == Integer.MAX_VALUE
                ? CaptureAssessment.NONE
                : new CaptureAssessment(true, quality, firstCapture - first);
    }

    private static double overlapStrength(AABB first, AABB second) {
        double xOverlap = intervalOverlap(first.minX, first.maxX, second.minX, second.maxX);
        double yOverlap = intervalOverlap(first.minY, first.maxY, second.minY, second.maxY);
        double zOverlap = intervalOverlap(first.minZ, first.maxZ, second.minZ, second.maxZ);
        if (xOverlap <= CAPTURE_OVERLAP_EPSILON
                || yOverlap <= CAPTURE_OVERLAP_EPSILON
                || zOverlap <= CAPTURE_OVERLAP_EPSILON) {
            return 0.0D;
        }

        double targetWidth = Math.max(CAPTURE_OVERLAP_EPSILON, second.maxX - second.minX);
        double targetDepth = Math.max(CAPTURE_OVERLAP_EPSILON, second.maxZ - second.minZ);
        double verticalScale = Math.min(1.0D, yOverlap);
        return Math.min(1.0D, xOverlap / targetWidth)
                * Math.min(1.0D, zOverlap / targetDepth)
                * verticalScale;
    }

    private static double intervalOverlap(double firstMinimum, double firstMaximum,
                                          double secondMinimum, double secondMaximum) {
        return Math.max(0.0D,
                Math.min(firstMaximum, secondMaximum) - Math.max(firstMinimum, secondMinimum));
    }

    static List<Vec3> predictShortHorizon(Vec3 feetPosition, Vec3 initialVelocity,
                                          boolean grounded, int ticks) {
        if (feetPosition == null || initialVelocity == null || ticks < 0
                || !isFinite(feetPosition) || !isFinite(initialVelocity)) {
            return List.of();
        }

        List<Vec3> trajectory = new ArrayList<>(ticks + 1);
        Vec3 position = feetPosition;
        Vec3 velocity = initialVelocity;
        trajectory.add(position);
        for (int tick = 1; tick <= ticks; tick++) {
            position = position.add(velocity);
            if (grounded) {
                position = new Vec3(position.x, feetPosition.y, position.z);
            }
            trajectory.add(position);

            velocity = new Vec3(
                    grounded ? velocity.x : velocity.x * PREDICTION_HORIZONTAL_DRAG,
                    grounded ? 0.0D : (velocity.y - PREDICTION_GRAVITY) * PREDICTION_VERTICAL_DRAG,
                    grounded ? velocity.z : velocity.z * PREDICTION_HORIZONTAL_DRAG
            );
        }
        return List.copyOf(trajectory);
    }

    static int captureTick(int trajectorySize, int rotationTicks,
                           boolean aggressiveHitSampling, int latencyLeadTicks) {
        if (trajectorySize <= 0) {
            return 0;
        }
        int baseTicks = aggressiveHitSampling ? 1 : Math.max(1, rotationTicks);
        long desired = (long) Math.max(0, latencyLeadTicks) + baseTicks;
        return (int) Math.min(trajectorySize - 1L, desired);
    }

    static List<BlockPos> candidateCells(List<Vec3> trajectory, double targetWidth) {
        return candidateCells(trajectory, targetWidth, null);
    }

    static List<BlockPos> candidateCells(List<Vec3> trajectory, double targetWidth,
                                         BlockPos excludedWebPos) {
        return candidateCells(trajectory, targetWidth, excludedWebPos, excludedWebPos != null);
    }

    static List<BlockPos> candidateCells(List<Vec3> trajectory, double targetWidth,
                                         BlockPos excludedWebPos, boolean includeUpperCandidates) {
        if (trajectory == null || trajectory.isEmpty() || !Double.isFinite(targetWidth)) {
            return List.of();
        }

        double halfWidth = Math.max(0.0D, targetWidth * 0.5D);
        Set<BlockPos> candidates = new LinkedHashSet<>();
        for (Vec3 feet : trajectory) {
            if (!isFinite(feet)) {
                continue;
            }

            int minimumX = floor(feet.x - halfWidth + CELL_EDGE_EPSILON);
            int maximumX = floor(feet.x + halfWidth - CELL_EDGE_EPSILON);
            int minimumZ = floor(feet.z - halfWidth + CELL_EDGE_EPSILON);
            int maximumZ = floor(feet.z + halfWidth - CELL_EDGE_EPSILON);
            int y = floor(feet.y + CELL_EDGE_EPSILON);
            for (int x = minimumX; x <= maximumX; x++) {
                for (int z = minimumZ; z <= maximumZ; z++) {
                    BlockPos candidate = new BlockPos(x, y, z);
                    if (!candidate.equals(excludedWebPos)) {
                        candidates.add(candidate);
                    }
                    if (includeUpperCandidates) {
                        // A successful feet web gives the recovery pass a natural
                        // support block for a vertical double-web. Lead cells still
                        // compete normally, so moving targets prefer interception.
                        BlockPos upperCandidate = candidate.above();
                        if (!upperCandidate.equals(excludedWebPos)) {
                            candidates.add(upperCandidate);
                        }
                    }
                }
            }
        }
        return List.copyOf(candidates);
    }

    static int estimateRotationTicks(float currentYaw, float currentPitch,
                                     RotationMath.Rotation targetRotation) {
        if (targetRotation == null) {
            return Integer.MAX_VALUE;
        }

        double yawDelta = Math.abs(RotationMath.wrapDegrees(targetRotation.yaw() - currentYaw));
        double pitchDelta = Math.abs(targetRotation.pitch() - currentPitch);
        int yawTicks = (int) Math.ceil(yawDelta / PLANNING_MAX_YAW_STEP_DEGREES);
        int pitchTicks = (int) Math.ceil(pitchDelta / PLANNING_MAX_PITCH_STEP_DEGREES);
        return Math.max(yawTicks, pitchTicks);
    }

    static double candidateScore(BlockPos webPos, Vec3 predictedFeet, double targetWidth,
                                 int rotationTicks, double rotationDelta) {
        if (webPos == null || predictedFeet == null || !isFinite(predictedFeet)
                || !Double.isFinite(targetWidth) || !Double.isFinite(rotationDelta)) {
            return Double.POSITIVE_INFINITY;
        }

        double captureCost = captureDistanceSquared(webPos, predictedFeet, targetWidth);
        return captureCost * CAPTURE_SCORE_WEIGHT
                + Math.max(0, rotationTicks) * ROTATION_TICK_SCORE_WEIGHT
                + Math.max(0.0D, rotationDelta) * ROTATION_DELTA_SCORE_WEIGHT;
    }

    static double candidateScore(CaptureAssessment capture, int rotationTicks,
                                 double rotationDelta) {
        if (capture == null || !capture.captures() || !Double.isFinite(capture.quality())
                || !Double.isFinite(rotationDelta)) {
            return Double.POSITIVE_INFINITY;
        }
        return -capture.quality() * CAPTURE_SCORE_WEIGHT
                + Math.max(0, capture.delayTicks()) * CAPTURE_DELAY_SCORE_WEIGHT
                + Math.max(0, rotationTicks) * ROTATION_TICK_SCORE_WEIGHT
                + Math.max(0.0D, rotationDelta) * ROTATION_DELTA_SCORE_WEIGHT;
    }

    private static double captureDistanceSquared(BlockPos webPos, Vec3 feet, double targetWidth) {
        double halfWidth = Math.max(0.0D, targetWidth * 0.5D);
        double xGap = intervalGap(
                webPos.getX(),
                webPos.getX() + 1.0D,
                feet.x - halfWidth,
                feet.x + halfWidth
        );
        double yGap = intervalGap(
                webPos.getY(),
                webPos.getY() + 1.0D,
                feet.y,
                feet.y + 1.0D
        );
        double zGap = intervalGap(
                webPos.getZ(),
                webPos.getZ() + 1.0D,
                feet.z - halfWidth,
                feet.z + halfWidth
        );
        return xGap * xGap + yGap * yGap + zGap * zGap;
    }

    private static double intervalGap(double firstMinimum, double firstMaximum,
                                      double secondMinimum, double secondMaximum) {
        if (firstMaximum < secondMinimum) {
            return secondMinimum - firstMaximum;
        }
        if (secondMaximum < firstMinimum) {
            return firstMinimum - secondMaximum;
        }
        return 0.0D;
    }

    private static double targetWidth(LivingEntity target) {
        return Math.max(
                target.getBoundingBox().maxX - target.getBoundingBox().minX,
                target.getBoundingBox().maxZ - target.getBoundingBox().minZ
        );
    }

    private static TargetMotionTracker.Snapshot usableMotion(
            LivingEntity target,
            TargetMotionTracker.Snapshot targetMotion
    ) {
        if (targetMotion != null && isFinite(targetMotion.feetPosition())
                && isFinite(targetMotion.velocity())) {
            return targetMotion;
        }
        return TargetMotionTracker.snapshot(target);
    }

    private static AABB targetBoxAtOrigin(LivingEntity target, Vec3 originFeet) {
        Vec3 renderedFeet = feetPosition(target);
        return target.getBoundingBox().move(originFeet.subtract(renderedFeet));
    }

    private static boolean isFinite(Vec3 vector) {
        return vector != null
                && Double.isFinite(vector.x)
                && Double.isFinite(vector.y)
                && Double.isFinite(vector.z);
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private boolean rayReachesPlannedFace(LocalPlayer player, BlockHitResult plannedHit) {
        if (this.minecraft.level == null || player == null || plannedHit == null) {
            return false;
        }

        Vec3 eyePosition = player.getEyePosition();
        Vec3 toFace = plannedHit.getLocation().subtract(eyePosition);
        if (toFace.lengthSqr() <= 1.0E-10D) {
            return false;
        }

        Vec3 end = plannedHit.getLocation().add(toFace.normalize().scale(0.01D));
        BlockHitResult actualHit = this.minecraft.level.clip(new ClipContext(
                eyePosition,
                end,
                placementClipMode(),
                ClipContext.Fluid.NONE,
                player
        ));
        return matchesPlannedFace(actualHit, plannedHit);
    }

    static ClipContext.Block placementClipMode() {
        // Minecraft's crosshair block pick uses OUTLINE. In particular, cobweb
        // has an outline but no collider and must remain targetable as Web 2's
        // acknowledged support.
        return ClipContext.Block.OUTLINE;
    }

    static boolean isSafePlacementSupport(BlockState supportState,
                                          boolean hasMenuProvider) {
        return supportState != null
                && !supportState.isAir()
                && !supportState.canBeReplaced()
                && !supportState.hasBlockEntity()
                && !hasMenuProvider
                && !hasDirectUseInteraction(supportState.getBlock());
    }

    static boolean isUsableWebDestination(BlockState destinationState,
                                          boolean unacknowledgedPrediction) {
        return destinationState != null
                && !unacknowledgedPrediction
                && !destinationState.is(Blocks.COBWEB)
                && destinationState.canBeReplaced();
    }

    static boolean placementCellAvoidsPlayer(BlockPos webPos, AABB playerBox) {
        return webPos != null && isFinite(playerBox)
                && !new AABB(webPos).intersects(playerBox);
    }

    private boolean isSafePlacementSupport(BlockPos supportPos,
                                           BlockState supportState) {
        if (!isSafePlacementSupport(supportState, false)
                || this.minecraft.level == null || supportPos == null) {
            return false;
        }
        try {
            return isSafePlacementSupport(
                    supportState,
                    supportState.getMenuProvider(this.minecraft.level, supportPos) != null
            );
        } catch (RuntimeException ignored) {
            // Custom support interaction lookup is not safe to guess through.
            return false;
        }
    }

    private static boolean hasDirectUseInteraction(Block block) {
        // These 26.1.2 blocks can consume the empty-hand phase before BlockItem
        // placement. Menu providers and every block entity are rejected above.
        return block instanceof BellBlock
                || block instanceof ButtonBlock
                || block instanceof CakeBlock
                || block instanceof CandleCakeBlock
                || block instanceof ComposterBlock
                || block instanceof DoorBlock
                || block instanceof DragonEggBlock
                || block instanceof FenceBlock
                || block instanceof FenceGateBlock
                || block instanceof FlowerPotBlock
                || block instanceof LeverBlock
                || block instanceof LightBlock
                || block instanceof NoteBlock
                || block instanceof RedStoneWireBlock
                || block instanceof RepeaterBlock
                || block instanceof RespawnAnchorBlock
                || block instanceof TrapDoorBlock;
    }

    private static boolean matchesPlannedFace(BlockHitResult actualHit, BlockHitResult plannedHit) {
        return actualHit != null && plannedHit != null
                && actualHit.getType() == HitResult.Type.BLOCK
                && actualHit.getBlockPos().equals(plannedHit.getBlockPos())
                && actualHit.getDirection() == plannedHit.getDirection();
    }

    private static Vec3 feetPosition(LivingEntity entity) {
        return new Vec3(entity.getX(), entity.getBoundingBox().minY, entity.getZ());
    }

    private static boolean isFinite(AABB box) {
        return box != null
                && Double.isFinite(box.minX)
                && Double.isFinite(box.minY)
                && Double.isFinite(box.minZ)
                && Double.isFinite(box.maxX)
                && Double.isFinite(box.maxY)
                && Double.isFinite(box.maxZ);
    }

    public record Plan(BlockPos webPos, BlockHitResult intendedHit, RotationMath.Rotation rotation) {
        public Plan {
            Objects.requireNonNull(webPos, "webPos");
            Objects.requireNonNull(intendedHit, "intendedHit");
            Objects.requireNonNull(rotation, "rotation");
        }
    }

    record CaptureAssessment(boolean captures, double quality, int delayTicks) {
        private static final CaptureAssessment NONE = new CaptureAssessment(
                false, 0.0D, Integer.MAX_VALUE
        );
    }
}
