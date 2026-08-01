package com.example.shieldhelper.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

public final class WebPlacementPlanner {
    private static final int LANDING_PREDICTION_TICKS = 16;
    private static final int LANDING_GROUND_SEARCH_BLOCKS = 8;
    private static final double PREDICTION_GRAVITY = 0.08D;
    private static final double PREDICTION_VERTICAL_DRAG = 0.98D;
    private static final double PREDICTION_HORIZONTAL_DRAG = 0.91D;
    private static final double BETWEEN_TARGET_TOLERANCE_BLOCKS = 0.75D;
    private static final double MAX_LINE_OFFSET_BLOCKS = 1.25D;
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
        BlockPos targetFeet = BlockPos.containing(feetPosition(target));
        Plan targetPlan = findPlacement(player, target, targetFeet);
        if (targetPlan != null) {
            return targetPlan;
        }

        BlockPos landingPos = predictLandingWebPos(target);
        return landingPos != null && !landingPos.equals(targetFeet)
                ? findPlacement(player, target, landingPos)
                : null;
    }

    public boolean isPlanValid(LocalPlayer player, LivingEntity target, Plan plan) {
        return player != null && target != null && plan != null
                && isWebBetween(player, target, plan.webPos())
                && isValidPlacementHit(player, plan.intendedHit(), plan.webPos())
                && rayReachesPlannedFace(player, plan.intendedHit());
    }

    public BlockHitResult exactCameraHit(LocalPlayer player, LivingEntity target, Plan plan) {
        if (!isPlanValid(player, target, plan) || this.minecraft.level == null) {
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
                ClipContext.Block.COLLIDER,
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

    private Plan findPlacement(LocalPlayer player, LivingEntity target, BlockPos webPos) {
        if (webPos == null || !isWebBetween(player, target, webPos)) {
            return null;
        }

        BlockHitResult hitResult = findPlacementHit(player, webPos);
        RotationMath.Rotation rotation = hitResult == null
                ? null
                : RotationMath.toTarget(player.getEyePosition(), hitResult.getLocation());
        return rotation == null ? null : new Plan(webPos.immutable(), hitResult, rotation);
    }

    private BlockHitResult findPlacementHit(LocalPlayer player, BlockPos webPos) {
        if (this.minecraft.level == null || player == null || !canPlaceCobwebAt(webPos)) {
            return null;
        }

        BlockHitResult bestHit = null;
        double bestRotationDelta = Double.POSITIVE_INFINITY;
        for (Direction direction : PLACEMENT_DIRECTIONS) {
            BlockPos clickedPos = webPos.relative(direction.getOpposite());
            if (!isLoadedWorldPos(clickedPos)) {
                continue;
            }

            BlockState clickedState = this.minecraft.level.getBlockState(clickedPos);
            if (clickedState.canBeReplaced() || clickedState.isAir()) {
                continue;
            }

            Vec3 hitLocation = Vec3.atCenterOf(clickedPos).add(
                    direction.getStepX() * 0.5D,
                    direction.getStepY() * 0.5D,
                    direction.getStepZ() * 0.5D
            );
            BlockHitResult hitResult = new BlockHitResult(hitLocation, direction, clickedPos, false);
            if (!isValidPlacementHit(player, hitResult, webPos) || !rayReachesPlannedFace(player, hitResult)) {
                continue;
            }

            RotationMath.Rotation rotation = RotationMath.toTarget(player.getEyePosition(), hitLocation);
            double rotationDelta = RotationMath.deltaDegrees(player.getYRot(), player.getXRot(), rotation);
            if (rotationDelta < bestRotationDelta) {
                bestRotationDelta = rotationDelta;
                bestHit = hitResult;
            }
        }

        return bestHit;
    }

    private BlockPos predictLandingWebPos(LivingEntity target) {
        if (this.minecraft.level == null) {
            return null;
        }

        Vec3 position = feetPosition(target);
        Vec3 velocity = target.getDeltaMovement();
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
        return !placementState.is(Blocks.COBWEB) && placementState.canBeReplaced();
    }

    private boolean isValidPlacementHit(LocalPlayer player, BlockHitResult hitResult, BlockPos webPos) {
        if (!canPlaceCobwebAt(webPos)) {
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

    private boolean isWebBetween(LocalPlayer player, LivingEntity target, BlockPos webPos) {
        return player != null && target != null
                && isBetween(feetPosition(player), feetPosition(target), webPos);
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
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                player
        ));
        return matchesPlannedFace(actualHit, plannedHit);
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

    public record Plan(BlockPos webPos, BlockHitResult intendedHit, RotationMath.Rotation rotation) {
        public Plan {
            Objects.requireNonNull(webPos, "webPos");
            Objects.requireNonNull(intendedHit, "intendedHit");
            Objects.requireNonNull(rotation, "rotation");
        }
    }
}
