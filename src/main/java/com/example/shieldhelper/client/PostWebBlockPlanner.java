package com.example.shieldhelper.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** Plans one solid block on the player's side of the latest successful web. */
final class PostWebBlockPlanner {
    private static final double POSITION_EPSILON = 1.0E-5D;
    private static final double PROJECTION_EPSILON = 1.0E-5D;
    private static final double MAXIMUM_LANE_OFFSET_BLOCKS = 1.25D;
    private static final int MAXIMUM_RADIUS = 2;

    private final Minecraft minecraft;
    private final WebPlacementPlanner placementPlanner;

    PostWebBlockPlanner(Minecraft minecraft, WebPlacementPlanner placementPlanner) {
        this.minecraft = Objects.requireNonNull(minecraft, "minecraft");
        this.placementPlanner = Objects.requireNonNull(placementPlanner, "placementPlanner");
    }

    WebPlacementPlanner.Plan findBestPlacement(LocalPlayer player, LivingEntity target,
                                                BlockPos webAnchor,
                                                boolean aggressiveHitSampling,
                                                Predicate<WebPlacementPlanner.Plan> candidateFilter) {
        if (player == null || target == null || webAnchor == null || this.minecraft.level == null) {
            return null;
        }

        Predicate<WebPlacementPlanner.Plan> effectiveFilter = candidateFilter == null
                ? plan -> true
                : candidateFilter;
        for (BlockPos candidate : candidateCells(
                feetPosition(player),
                feetPosition(target),
                webAnchor,
                player.getBoundingBox(),
                target.getBoundingBox()
        )) {
            Predicate<WebPlacementPlanner.Plan> safeFilter = plan -> isSafeSupport(plan)
                    && effectiveFilter.test(plan);
            // Require a top-face floor click so the barrier never depends on the
            // newly predicted web or a side-mounted interactive support.
            WebPlacementPlanner.Plan plan = this.placementPlanner.findPlacementAt(
                    player,
                    candidate,
                    aggressiveHitSampling,
                    candidatePlan -> candidatePlan.intendedHit().getDirection() == Direction.UP
                            && safeFilter.test(candidatePlan)
            );
            if (plan != null) {
                return plan;
            }
        }
        return null;
    }

    boolean isPlanValid(LocalPlayer player, LivingEntity target, BlockPos webAnchor,
                        WebPlacementPlanner.Plan plan) {
        return player != null && target != null && webAnchor != null && plan != null
                && candidateCells(
                feetPosition(player),
                feetPosition(target),
                webAnchor,
                player.getBoundingBox(),
                target.getBoundingBox()
        ).contains(plan.webPos())
                && isSafeSupport(plan)
                && this.placementPlanner.isPlacementPlanValid(player, plan);
    }

    BlockHitResult exactCameraHit(LocalPlayer player, LivingEntity target, BlockPos webAnchor,
                                  WebPlacementPlanner.Plan plan) {
        if (!isPlanValid(player, target, webAnchor, plan)) {
            return null;
        }
        BlockHitResult actualHit = this.placementPlanner.exactCameraPlacementHit(player, plan);
        return actualHit != null && isSafeSupport(actualHit) ? actualHit : null;
    }

    private boolean isSafeSupport(WebPlacementPlanner.Plan plan) {
        return plan != null && isSafeSupport(plan.intendedHit());
    }

    private boolean isSafeSupport(BlockHitResult hitResult) {
        if (hitResult == null || this.minecraft.level == null) {
            return false;
        }
        BlockPos supportPos = hitResult.getBlockPos();
        BlockState supportState = this.minecraft.level.getBlockState(supportPos);
        return hitResult.getDirection() == Direction.UP
                && !supportState.is(Blocks.COBWEB)
                && !supportState.hasBlockEntity()
                && supportState.getMenuProvider(this.minecraft.level, supportPos) == null
                && supportState.isCollisionShapeFullBlock(this.minecraft.level, supportPos)
                && supportState.isFaceSturdy(this.minecraft.level, supportPos, Direction.UP);
    }

    static List<BlockPos> candidateCells(Vec3 playerFeet, Vec3 targetFeet, BlockPos webAnchor,
                                         AABB playerBox, AABB targetBox) {
        if (!isFinite(playerFeet) || !isFinite(targetFeet) || webAnchor == null) {
            return List.of();
        }

        double lineX = targetFeet.x - playerFeet.x;
        double lineZ = targetFeet.z - playerFeet.z;
        double targetDistance = Math.sqrt(lineX * lineX + lineZ * lineZ);
        if (targetDistance <= POSITION_EPSILON) {
            return List.of();
        }
        double unitX = lineX / targetDistance;
        double unitZ = lineZ / targetDistance;
        Vec3 anchorCenter = Vec3.atCenterOf(webAnchor);
        double anchorProjection = projection(playerFeet, anchorCenter, unitX, unitZ);
        double maximumProjection = Math.min(targetDistance, anchorProjection + PROJECTION_EPSILON);
        int candidateY = (int) Math.floor(targetFeet.y + POSITION_EPSILON);

        List<ScoredCell> scored = new ArrayList<>();
        for (int radius = 1; radius <= MAXIMUM_RADIUS; radius++) {
            for (int xOffset = -radius; xOffset <= radius; xOffset++) {
                int zDistance = radius - Math.abs(xOffset);
                addCandidate(
                        scored,
                        playerFeet,
                        unitX,
                        unitZ,
                        webAnchor,
                        candidateY,
                        xOffset,
                        zDistance,
                        radius,
                        maximumProjection,
                        playerBox,
                        targetBox
                );
                if (zDistance != 0) {
                    addCandidate(
                            scored,
                            playerFeet,
                            unitX,
                            unitZ,
                            webAnchor,
                            candidateY,
                            xOffset,
                            -zDistance,
                            radius,
                            maximumProjection,
                            playerBox,
                            targetBox
                    );
                }
            }
        }

        scored.sort(Comparator
                .comparingInt(ScoredCell::radius)
                .thenComparingDouble(ScoredCell::perpendicularDistanceSquared)
                .thenComparing(Comparator.comparingDouble(ScoredCell::projection).reversed())
                .thenComparingInt(cell -> cell.pos().getX())
                .thenComparingInt(cell -> cell.pos().getZ()));
        return scored.stream().map(ScoredCell::pos).toList();
    }

    private static void addCandidate(List<ScoredCell> scored, Vec3 playerFeet,
                                     double unitX, double unitZ, BlockPos webAnchor,
                                     int candidateY, int xOffset, int zOffset, int radius,
                                     double maximumProjection, AABB playerBox, AABB targetBox) {
        BlockPos candidate = new BlockPos(
                webAnchor.getX() + xOffset,
                candidateY,
                webAnchor.getZ() + zOffset
        );
        AABB cellBox = new AABB(candidate);
        if (intersects(cellBox, playerBox) || intersects(cellBox, targetBox)) {
            return;
        }

        Vec3 center = Vec3.atCenterOf(candidate);
        double candidateProjection = projection(playerFeet, center, unitX, unitZ);
        if (candidateProjection <= PROJECTION_EPSILON
                || candidateProjection > maximumProjection) {
            return;
        }
        double relativeX = center.x - playerFeet.x;
        double relativeZ = center.z - playerFeet.z;
        double perpendicularX = relativeX - unitX * candidateProjection;
        double perpendicularZ = relativeZ - unitZ * candidateProjection;
        double perpendicularDistanceSquared = perpendicularX * perpendicularX
                + perpendicularZ * perpendicularZ;
        if (perpendicularDistanceSquared
                > MAXIMUM_LANE_OFFSET_BLOCKS * MAXIMUM_LANE_OFFSET_BLOCKS) {
            return;
        }
        scored.add(new ScoredCell(
                candidate.immutable(),
                radius,
                perpendicularDistanceSquared,
                candidateProjection
        ));
    }

    private static boolean intersects(AABB first, AABB second) {
        return first != null && second != null && first.intersects(second);
    }

    private static double projection(Vec3 origin, Vec3 point, double unitX, double unitZ) {
        return (point.x - origin.x) * unitX + (point.z - origin.z) * unitZ;
    }

    private static Vec3 feetPosition(LivingEntity entity) {
        return new Vec3(entity.getX(), entity.getBoundingBox().minY, entity.getZ());
    }

    private static boolean isFinite(Vec3 value) {
        return value != null && Double.isFinite(value.x)
                && Double.isFinite(value.y) && Double.isFinite(value.z);
    }

    private record ScoredCell(BlockPos pos, int radius,
                              double perpendicularDistanceSquared, double projection) {
    }
}
