package com.example.shieldhelper.client;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.util.LinkedHashSet;
import java.util.NavigableSet;
import java.util.TreeSet;

/**
 * Conservatively mirrors every rotation baseline Grim may associate with the
 * most recent accepted block-place packet. The client cannot immediately know
 * whether Grim queued or rejected an outbound placement, so both the old and
 * newly attempted baselines remain possible.
 * <p>
 * History is a bounded sliding window rather than an unbounded set. A baseline
 * older than {@link #MAX_POSSIBLE_PLACEMENT_BASELINES} placements could only
 * still be Grim's retained value if every placement since had been rejected,
 * which does not occur in practice. Evicting the eldest keeps the window from
 * filling, so placement can never be permanently disabled by history growth.
 */
final class PlacementRotationTracker {
    private static final int MAX_POSSIBLE_PLACEMENT_BASELINES = 64;
    private static Object connection;
    private static float lastYaw;
    private static float lastPitch;
    private static double latestYawStep = Double.NaN;
    private static boolean rotatedSincePlacement;
    /** Value-ordered view used for the nearest-baseline queries. */
    private static final NavigableSet<Double> possiblePlacementYawSteps = new TreeSet<>();
    /** Insertion-ordered view used to evict the eldest baseline. */
    private static final LinkedHashSet<Double> placementYawStepHistory = new LinkedHashSet<>();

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
            recordBaseline(
                    placementYawStepHistory,
                    possiblePlacementYawSteps,
                    Math.abs(latestYawStep),
                    MAX_POSSIBLE_PLACEMENT_BASELINES
            );
        }
        // This placement is now the newest baseline Grim can hold. A further
        // placement only introduces another possibility once the player has
        // rotated again, so stop attributing this same delta to every later one.
        rotatedSincePlacement = false;
    }

    /**
     * Records {@code candidate} as a possible Grim baseline, evicting the eldest
     * entry once the window is full. Re-recording a value already present
     * refreshes its recency instead of consuming another slot.
     */
    static void recordBaseline(LinkedHashSet<Double> history,
                               NavigableSet<Double> values,
                               double candidate,
                               int maximumBaselines) {
        if (history == null || values == null || !Double.isFinite(candidate)
                || maximumBaselines <= 0) {
            return;
        }
        history.remove(candidate);
        history.add(candidate);
        values.add(candidate);
        while (history.size() > maximumBaselines) {
            Double eldest = history.iterator().next();
            history.remove(eldest);
            values.remove(eldest);
        }
    }

    static boolean isPlacementYawStepSafe(LocalPlayer player, double candidateYawStep,
                                          double mouseStep) {
        if (player == null || player.connection == null || connection != player.connection) {
            return true;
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

    static void reset() {
        connection = null;
        lastYaw = 0.0F;
        lastPitch = 0.0F;
        latestYawStep = Double.NaN;
        rotatedSincePlacement = false;
        possiblePlacementYawSteps.clear();
        placementYawStepHistory.clear();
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
        possiblePlacementYawSteps.clear();
        placementYawStepHistory.clear();
    }
}
