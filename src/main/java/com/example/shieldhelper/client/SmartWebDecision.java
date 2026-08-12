package com.example.shieldhelper.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class SmartWebDecision {
    private static final double CENTER_MARGIN_BLOCKS = 0.08D;
    private static final double SECURE_CURRENT_HORIZONTAL_RATIO = 0.60D;
    private static final double SECURE_CURRENT_VERTICAL_OVERLAP = 0.35D;
    private static final double SLOWED_HORIZONTAL_SPEED = 0.08D;
    private static final double SLOWED_VERTICAL_SPEED = 0.12D;
    private static final double PREDICTED_HORIZONTAL_RATIO = 0.55D;
    private static final double PREDICTED_VERTICAL_OVERLAP = 0.25D;
    private static final double ESCAPE_HORIZONTAL_RATIO = 0.35D;
    private static final double HIGH_PREDICTED_HORIZONTAL_RATIO = 0.80D;
    private static final double JUMP_ESCAPE_SPEED = 0.18D;
    private static final double WEB_HORIZONTAL_DAMPING = 0.25D;
    private static final double WEB_VERTICAL_DAMPING = 0.05D;
    private static final double OUTWARD_EPSILON = 1.0E-4D;

    private SmartWebDecision() {
    }

    static Action decide(AABB targetBox, Vec3 velocity, BlockPos firstWebPos,
                         boolean firstWebConfirmed, int websRemaining,
                         int minimumReserve) {
        int availableWebs = Math.max(0, websRemaining);
        int reserve = Math.max(0, minimumReserve);
        if (!firstWebConfirmed) {
            // The confirmation grace has elapsed without a web. Recovery is
            // still worthwhile at the reserve because Web 1 was not consumed.
            // The controller performs a bounded inventory retry if prediction
            // temporarily reports zero webs.
            return Action.SPEND_RECOVERY;
        }

        Assessment assessment = assess(targetBox, velocity, firstWebPos);
        if (assessment.secure()) {
            return Action.SKIP_SECURE;
        }
        return availableWebs > reserve
                ? Action.SPEND_ESCAPE
                : Action.HOLD_RESERVE;
    }

    static Assessment assess(AABB targetBox, Vec3 velocity, BlockPos webPos) {
        if (!isFinite(targetBox) || !isFinite(velocity) || webPos == null) {
            return Assessment.insecure();
        }

        AABB webBox = new AABB(
                webPos.getX(),
                webPos.getY(),
                webPos.getZ(),
                webPos.getX() + 1.0D,
                webPos.getY() + 1.0D,
                webPos.getZ() + 1.0D
        );
        double currentXRatio = horizontalOverlapRatio(
                targetBox.minX,
                targetBox.maxX,
                webBox.minX,
                webBox.maxX
        );
        double currentZRatio = horizontalOverlapRatio(
                targetBox.minZ,
                targetBox.maxZ,
                webBox.minZ,
                webBox.maxZ
        );
        double currentHorizontalRatio = Math.min(currentXRatio, currentZRatio);
        double currentVerticalOverlap = verticalOverlap(targetBox, webBox);
        boolean centered = targetBox.minX - webBox.minX >= CENTER_MARGIN_BLOCKS
                && webBox.maxX - targetBox.maxX >= CENTER_MARGIN_BLOCKS
                && targetBox.minZ - webBox.minZ >= CENTER_MARGIN_BLOCKS
                && webBox.maxZ - targetBox.maxZ >= CENTER_MARGIN_BLOCKS;
        boolean slowed = Math.hypot(velocity.x, velocity.z) <= SLOWED_HORIZONTAL_SPEED
                && Math.abs(velocity.y) <= SLOWED_VERTICAL_SPEED;

        AABB tickOneBox = targetBox.move(velocity.x, velocity.y, velocity.z);
        AABB tickTwoBox = tickOneBox.move(
                velocity.x * WEB_HORIZONTAL_DAMPING,
                velocity.y * WEB_VERTICAL_DAMPING,
                velocity.z * WEB_HORIZONTAL_DAMPING
        );
        double predictedXRatio = Math.min(
                horizontalOverlapRatio(tickOneBox.minX, tickOneBox.maxX, webBox.minX, webBox.maxX),
                horizontalOverlapRatio(tickTwoBox.minX, tickTwoBox.maxX, webBox.minX, webBox.maxX)
        );
        double predictedZRatio = Math.min(
                horizontalOverlapRatio(tickOneBox.minZ, tickOneBox.maxZ, webBox.minZ, webBox.maxZ),
                horizontalOverlapRatio(tickTwoBox.minZ, tickTwoBox.maxZ, webBox.minZ, webBox.maxZ)
        );
        double minimumPredictedHorizontalRatio = Math.min(predictedXRatio, predictedZRatio);
        double minimumPredictedVerticalOverlap = Math.min(
                verticalOverlap(tickOneBox, webBox),
                verticalOverlap(tickTwoBox, webBox)
        );

        double currentCenterX = (targetBox.minX + targetBox.maxX) * 0.5D
                - (webBox.minX + webBox.maxX) * 0.5D;
        double currentCenterZ = (targetBox.minZ + targetBox.maxZ) * 0.5D
                - (webBox.minZ + webBox.maxZ) * 0.5D;
        double predictedCenterX = currentCenterX + velocity.x * (1.0D + WEB_HORIZONTAL_DAMPING);
        double predictedCenterZ = currentCenterZ + velocity.z * (1.0D + WEB_HORIZONTAL_DAMPING);
        boolean exitingX = predictedXRatio <= 0.0D
                || predictedXRatio < ESCAPE_HORIZONTAL_RATIO
                && predictedXRatio + OUTWARD_EPSILON < currentXRatio
                && velocity.x * predictedCenterX > OUTWARD_EPSILON;
        boolean exitingZ = predictedZRatio <= 0.0D
                || predictedZRatio < ESCAPE_HORIZONTAL_RATIO
                && predictedZRatio + OUTWARD_EPSILON < currentZRatio
                && velocity.z * predictedCenterZ > OUTWARD_EPSILON;
        boolean horizontalExit = exitingX || exitingZ;
        boolean jumpingOut = velocity.y > JUMP_ESCAPE_SPEED
                && minimumPredictedVerticalOverlap < PREDICTED_VERTICAL_OVERLAP;
        boolean predictedTrapped = !horizontalExit && !jumpingOut
                && minimumPredictedHorizontalRatio >= PREDICTED_HORIZONTAL_RATIO
                && minimumPredictedVerticalOverlap >= PREDICTED_VERTICAL_OVERLAP;
        boolean secure = currentHorizontalRatio >= SECURE_CURRENT_HORIZONTAL_RATIO
                && currentVerticalOverlap >= SECURE_CURRENT_VERTICAL_OVERLAP
                && predictedTrapped
                && (centered || slowed
                || minimumPredictedHorizontalRatio >= HIGH_PREDICTED_HORIZONTAL_RATIO);
        return new Assessment(
                secure,
                centered,
                slowed,
                predictedTrapped,
                horizontalExit,
                jumpingOut,
                currentHorizontalRatio,
                minimumPredictedHorizontalRatio
        );
    }

    private static double horizontalOverlapRatio(double targetMin, double targetMax,
                                                 double webMin, double webMax) {
        double targetWidth = targetMax - targetMin;
        if (targetWidth <= 0.0D) {
            return 0.0D;
        }
        return overlap(targetMin, targetMax, webMin, webMax) / targetWidth;
    }

    private static double verticalOverlap(AABB targetBox, AABB webBox) {
        return overlap(targetBox.minY, targetBox.maxY, webBox.minY, webBox.maxY);
    }

    private static double overlap(double firstMin, double firstMax,
                                  double secondMin, double secondMax) {
        return Math.max(0.0D, Math.min(firstMax, secondMax) - Math.max(firstMin, secondMin));
    }

    private static boolean isFinite(AABB box) {
        return box != null
                && Double.isFinite(box.minX) && Double.isFinite(box.minY)
                && Double.isFinite(box.minZ) && Double.isFinite(box.maxX)
                && Double.isFinite(box.maxY) && Double.isFinite(box.maxZ);
    }

    private static boolean isFinite(Vec3 vector) {
        return vector != null
                && Double.isFinite(vector.x)
                && Double.isFinite(vector.y)
                && Double.isFinite(vector.z);
    }

    enum Action {
        SKIP_SECURE,
        SPEND_ESCAPE,
        SPEND_RECOVERY,
        HOLD_RESERVE
    }

    record Assessment(boolean secure, boolean centered, boolean slowed,
                      boolean predictedTrapped, boolean horizontalExit,
                      boolean jumpingOut, double currentHorizontalRatio,
                      double minimumPredictedHorizontalRatio) {
        private static Assessment insecure() {
            return new Assessment(false, false, false, false, false, false, 0.0D, 0.0D);
        }
    }
}
