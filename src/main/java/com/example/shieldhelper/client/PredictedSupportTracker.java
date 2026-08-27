package com.example.shieldhelper.client;

import com.example.shieldhelper.mixin.ClientLevelPredictionAccessor;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Tracks locally predicted block changes until the server acknowledges their
 * prediction sequence. A locally solid but unacknowledged block is not a safe
 * support for another generated placement: Grim may still see air there.
 */
final class PredictedSupportTracker {
    private static final int MAX_PENDING_SEQUENCES = 256;

    private static Object connection;
    private static Object level;
    private static Object predictionHandler;
    private static int overflowThroughSequence = -1;
    private static final LinkedHashMap<Integer, Set<BlockPos>> pendingPlacements =
            new LinkedHashMap<>();
    private static final Set<Integer> predictionSequencesAwaitingPacket = new HashSet<>();

    private PredictedSupportTracker() {
    }

    static void captureBeforePrediction(LocalPlayer player, InteractionHand hand,
                                        BlockHitResult hitResult) {
        if (player == null || player.connection == null || hand == null || hitResult == null) {
            return;
        }
        // Reset before vanilla mutates the level so retained positions from a
        // prior world can never leak into this prediction.
        ensureCurrentContext(player);
    }

    static void captureRetainedPosition(LocalPlayer player,
                                        BlockStatePredictionHandler sourceHandler,
                                        int sequence,
                                        BlockPos position) {
        if (player == null || player.connection == null || sourceHandler == null
                || sequence < 0 || position == null
                || !ensureCurrentContext(player, sourceHandler)) {
            return;
        }
        if (!canRecordSequence(sequence)) {
            return;
        }
        // This hook observes the positions vanilla actually retained, including
        // multi-block placements and item-specific remote placement contexts.
        mergeRetainedPosition(pendingPlacements, sequence, position);
    }

    static void markPredictionStarted(LocalPlayer player,
                                      BlockStatePredictionHandler sourceHandler,
                                      int sequence) {
        if (player == null || player.connection == null || sourceHandler == null
                || sequence < 0 || !ensureCurrentContext(player, sourceHandler)) {
            return;
        }
        predictionSequencesAwaitingPacket.add(sequence);
    }

    static void onPlacement(LocalPlayer player, int sequence, BlockHitResult hitResult) {
        if (player == null || player.connection == null || sequence < 0 || hitResult == null
                || !ensureCurrentContext(player)) {
            return;
        }
        if (consumeLocalPrediction(predictionSequencesAwaitingPacket, sequence)) {
            return;
        }
        if (!canRecordSequence(sequence)) {
            return;
        }
        // A raw packet can bypass local prediction entirely. Without retained
        // positions for this action, merge both packet-adjacent cells. Merge is
        // required when this packet reuses a sequence whose failed prediction
        // remains safely retained until the real cumulative acknowledgement.
        mergePlacementFallback(
                pendingPlacements,
                sequence,
                possiblePlacedPositions(hitResult)
        );
    }

    static void acknowledge(LocalPlayer player, int acknowledgedSequence) {
        if (player == null || player.connection == null || acknowledgedSequence < 0
                || !ensureCurrentContext(player)) {
            return;
        }
        discardAcknowledged(pendingPlacements, acknowledgedSequence);
        predictionSequencesAwaitingPacket.removeIf(sequence -> sequence <= acknowledgedSequence);
        if (overflowThroughSequence >= 0 && acknowledgedSequence >= overflowThroughSequence) {
            overflowThroughSequence = -1;
        }
    }

    static void markPredictionUnsent(LocalPlayer player, int sequence) {
        if (player == null || player.connection == null || sequence < 0
                || !ensureCurrentContext(player)) {
            return;
        }
        predictionSequencesAwaitingPacket.remove(sequence);
    }

    static boolean isUnacknowledgedSupport(LocalPlayer player, BlockPos supportPos) {
        if (player == null || player.connection == null || supportPos == null
                || !ensureCurrentContext(player)) {
            return false;
        }
        if (overflowThroughSequence >= 0) {
            return true;
        }
        return pendingPlacements.values().stream().anyMatch(
                positions -> positions.contains(supportPos)
        );
    }

    static BlockPos predictedPlacedPos(BlockHitResult hitResult) {
        BlockPos clickedPos = hitResult.getBlockPos();
        return clickedPos.relative(hitResult.getDirection()).immutable();
    }

    static Set<BlockPos> possiblePlacedPositions(BlockHitResult hitResult) {
        // A raw packet may bypass MultiPlayerGameMode.useItemOn. Without local
        // prediction evidence, either adjacent packet cell could have been
        // populated by an external prediction path.
        return Set.of(
                hitResult.getBlockPos().immutable(),
                predictedPlacedPos(hitResult)
        );
    }

    static void mergeRetainedPosition(Map<Integer, Set<BlockPos>> pending,
                                      int sequence,
                                      BlockPos position) {
        if (pending == null || sequence < 0 || position == null) {
            return;
        }
        pending.computeIfAbsent(sequence, ignored -> new HashSet<>())
                .add(position.immutable());
    }

    static void mergePlacementFallback(Map<Integer, Set<BlockPos>> pending,
                                       int sequence,
                                       Set<BlockPos> fallbackPositions) {
        if (pending == null || sequence < 0 || fallbackPositions == null) {
            return;
        }
        pending.computeIfAbsent(sequence, ignored -> new HashSet<>())
                .addAll(fallbackPositions);
    }

    static boolean consumeLocalPrediction(Set<Integer> predictionSequences,
                                          int sequence) {
        return predictionSequences != null && predictionSequences.remove(sequence);
    }

    static void discardAcknowledged(Map<Integer, ?> pending,
                                    int acknowledgedSequence) {
        if (pending == null) {
            return;
        }
        pending.keySet().removeIf(sequence -> sequence <= acknowledgedSequence);
    }

    static Set<BlockPos> pendingPositions(Map<Integer, Set<BlockPos>> pending) {
        if (pending == null) {
            return Set.of();
        }
        Set<BlockPos> positions = new HashSet<>();
        pending.values().forEach(positions::addAll);
        return positions;
    }

    static void reset() {
        connection = null;
        level = null;
        predictionHandler = null;
        overflowThroughSequence = -1;
        pendingPlacements.clear();
        predictionSequencesAwaitingPacket.clear();
    }

    static boolean samePredictionContext(Object storedConnection,
                                         Object storedLevel,
                                         Object storedHandler,
                                         Object currentConnection,
                                         Object currentLevel,
                                         Object currentHandler) {
        return storedConnection == currentConnection
                && storedLevel == currentLevel
                && storedHandler == currentHandler;
    }

    private static boolean canRecordSequence(int sequence) {
        if (pendingPlacements.size() < MAX_PENDING_SEQUENCES
                || pendingPlacements.containsKey(sequence)) {
            return true;
        }
        // Never evict unresolved uncertainty. A cumulative acknowledgement
        // will clear this fail-closed state once it covers every omitted ID.
        overflowThroughSequence = Math.max(overflowThroughSequence, sequence);
        return false;
    }

    private static boolean ensureCurrentContext(LocalPlayer player) {
        if (player == null || player.connection == null || player.level() == null) {
            return false;
        }
        BlockStatePredictionHandler currentHandler =
                ((ClientLevelPredictionAccessor) player.level())
                        .shieldhelper$getBlockStatePredictionHandler();
        return ensureCurrentContext(player, currentHandler);
    }

    private static boolean ensureCurrentContext(LocalPlayer player,
                                                BlockStatePredictionHandler currentHandler) {
        if (player == null || player.connection == null || player.level() == null
                || currentHandler == null) {
            return false;
        }
        BlockStatePredictionHandler levelHandler =
                ((ClientLevelPredictionAccessor) player.level())
                        .shieldhelper$getBlockStatePredictionHandler();
        resetForContext(player.connection, player.level(), levelHandler);
        return currentHandler == levelHandler;
    }

    private static void resetForContext(Object currentConnection,
                                        Object currentLevel,
                                        Object currentHandler) {
        if (samePredictionContext(
                connection,
                level,
                predictionHandler,
                currentConnection,
                currentLevel,
                currentHandler
        )) {
            return;
        }
        connection = currentConnection;
        level = currentLevel;
        predictionHandler = currentHandler;
        overflowThroughSequence = -1;
        pendingPlacements.clear();
        predictionSequencesAwaitingPacket.clear();
    }
}
