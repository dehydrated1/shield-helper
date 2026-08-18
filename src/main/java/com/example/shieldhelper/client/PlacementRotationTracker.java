package com.example.shieldhelper.client;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.util.NavigableSet;
import java.util.TreeSet;

/**
 * Conservatively mirrors every rotation baseline Grim may associate with the
 * most recent accepted block-place packet. The client cannot immediately know
 * whether Grim queued or rejected an outbound placement, so both the old and
 * newly attempted baselines remain possible.
 */
final class PlacementRotationTracker {
    private static final int MAX_POSSIBLE_PLACEMENT_BASELINES = 4_096;
    private static Object connection;
    private static float lastYaw;
    private static float lastPitch;
    private static double latestYawStep = Double.NaN;
    private static boolean rotatedSincePlacement;
    private static boolean placementHistoryOverflowed;
    private static final NavigableSet<Double> possiblePlacementYawSteps = new TreeSet<>();

    private PlacementRotationTracker() {
    }

    static void onMovement(LocalPlayer player, ServerboundMovePlayerPacket packet,
                           float previousSentYaw, float previousSentPitch) {
        if (player == null || player.connection == null || packet == null
                || !Float.isFinite(previousSentYaw) || !Float.isFinite(previousSentPitch)) {
            return;
        }
        resetForConnection(player.connection, previousSentYaw, previousSentPitch);
        if (!packet.hasRotation()) {
            return;
        }

        float sentYaw = packet.getYRot(lastYaw);
        float sentPitch = packet.getXRot(lastPitch);
        if (!Float.isFinite(sentYaw) || !Float.isFinite(sentPitch)) {
            return;
        }
        double yawStep = movementYawStep(lastYaw, sentYaw);
        double pitchStep = Math.abs((double) sentPitch - lastPitch);
        if (yawStep > 1.0E-7D || pitchStep > 1.0E-7D) {
            latestYawStep = yawStep;
            rotatedSincePlacement = true;
        }
        lastYaw = sentYaw;
        lastPitch = sentPitch;
    }

    static void onBlockPlacement(LocalPlayer player) {
        if (player == null || player.connection == null) {
            return;
        }
        resetForConnection(player.connection, player.getYRot(), player.getXRot());
        if (!tracksPlacement(player.isPassenger())) {
            // Grim ignores DuplicateRotPlace updates while mounted and keeps both
            // its prior placement baseline and pending rotation state. Mirror that
            // lifecycle so a manual mounted click cannot poison the next web.
            return;
        }
        if (rotatedSincePlacement && Double.isFinite(latestYawStep)) {
            // If Grim accepts the place, this becomes its new baseline. If an
            // immediate place check rejects it, the old baseline and rotated
            // state survive. Retaining both possibilities prevents either branch
            // from permitting a later equal-delta helper placement.
            double candidate = Math.abs(latestYawStep);
            if (!possiblePlacementYawSteps.contains(candidate)
                    && possiblePlacementYawSteps.size()
                    >= MAX_POSSIBLE_PLACEMENT_BASELINES) {
                // Never evict one possible Grim baseline and then accidentally
                // repeat it. Once ambiguity grows beyond the bounded history,
                // retain only Grim's unconditional <=2-degree safe path.
                placementHistoryOverflowed = true;
                possiblePlacementYawSteps.clear();
            } else if (!placementHistoryOverflowed) {
                possiblePlacementYawSteps.add(candidate);
            }
        }
    }

    static boolean isPlacementYawStepSafe(LocalPlayer player, double candidateYawStep,
                                          double mouseStep) {
        if (player == null || player.connection == null || connection != player.connection) {
            return true;
        }
        if (placementHistoryOverflowed) {
            return isUnconditionallySafeYawStep(candidateYawStep);
        }
        return isSafeAgainstPossibleBaselines(
                possiblePlacementYawSteps,
                candidateYawStep,
                mouseStep
        );
    }

    static double latestPublishedYawStep(LocalPlayer player) {
        return player != null && player.connection != null && connection == player.connection
                ? latestYawStep
                : Double.NaN;
    }

    static boolean isSafeAgainstPossibleBaselines(NavigableSet<Double> possibleBaselines,
                                                   double candidateYawStep,
                                                   double mouseStep) {
        if (possibleBaselines == null) {
            return false;
        }
        if (!Double.isFinite(candidateYawStep) || !Double.isFinite(mouseStep)) {
            return false;
        }
        double candidate = Math.abs(candidateYawStep);
        Double lower = possibleBaselines.floor(candidate);
        if (lower != null && !ShieldSequenceController.isPlacementYawStepSafe(
                lower, candidate, mouseStep
        )) {
            return false;
        }
        Double higher = possibleBaselines.ceiling(candidate);
        return higher == null || ShieldSequenceController.isPlacementYawStepSafe(
                higher, candidate, mouseStep
        );
    }

    static double movementYawStep(float previousSentYaw, float sentYaw) {
        return Float.isFinite(previousSentYaw) && Float.isFinite(sentYaw)
                ? Math.abs((double) (sentYaw - previousSentYaw))
                : Double.NaN;
    }

    static boolean tracksPlacement(boolean passenger) {
        return !passenger;
    }

    static boolean isUnconditionallySafeYawStep(double candidateYawStep) {
        return Double.isFinite(candidateYawStep)
                && Math.abs(candidateYawStep) <= 2.0D;
    }

    private static void resetForConnection(Object currentConnection,
                                           float initialYaw, float initialPitch) {
        if (connection == currentConnection) {
            return;
        }
        connection = currentConnection;
        lastYaw = initialYaw;
        lastPitch = initialPitch;
        latestYawStep = Double.NaN;
        rotatedSincePlacement = false;
        placementHistoryOverflowed = false;
        possiblePlacementYawSteps.clear();
    }
}
