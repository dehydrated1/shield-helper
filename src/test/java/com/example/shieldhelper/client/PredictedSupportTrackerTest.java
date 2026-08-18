package com.example.shieldhelper.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PredictedSupportTrackerTest {
    @Test
    void recordsTheBlockPredictedOnTheClickedFace() {
        BlockHitResult hit = new BlockHitResult(
                new Vec3(4.5D, 10.0D, 8.5D),
                Direction.UP,
                new BlockPos(4, 9, 8),
                false
        );

        assertEquals(new BlockPos(4, 10, 8),
                PredictedSupportTracker.predictedPlacedPos(hit));
    }

    @Test
    void cumulativeAcknowledgementRetiresOnlyResolvedPredictions() {
        Map<Integer, Set<BlockPos>> pending = new LinkedHashMap<>();
        pending.put(7, Set.of(new BlockPos(1, 2, 3)));
        pending.put(8, Set.of(new BlockPos(2, 2, 3)));
        pending.put(10, Set.of(new BlockPos(3, 2, 3)));

        PredictedSupportTracker.discardAcknowledged(pending, 8);

        assertEquals(Set.of(new BlockPos(3, 2, 3)),
                PredictedSupportTracker.pendingPositions(pending));
    }

    @Test
    void rolledBackSequenceRemainsUntrustedUntilItsReusedIdIsAcknowledged() {
        Map<Integer, Set<BlockPos>> pending = new LinkedHashMap<>();
        pending.put(7, Set.of(new BlockPos(1, 2, 3)));
        PredictedSupportTracker.mergeRetainedPosition(
                pending, 8, new BlockPos(2, 2, 3)
        );
        PredictedSupportTracker.mergeRetainedPosition(
                pending, 8, new BlockPos(3, 2, 3)
        );

        assertEquals(Set.of(
                new BlockPos(1, 2, 3),
                new BlockPos(2, 2, 3),
                new BlockPos(3, 2, 3)
        ), PredictedSupportTracker.pendingPositions(pending));

        PredictedSupportTracker.discardAcknowledged(pending, 8);
        assertTrue(PredictedSupportTracker.pendingPositions(pending).isEmpty());
    }

    @Test
    void rawPacketFallbackCoversBothPacketAdjacentCells() {
        BlockHitResult hit = new BlockHitResult(
                new Vec3(4.5D, 10.0D, 8.5D),
                Direction.UP,
                new BlockPos(4, 9, 8),
                false
        );

        assertEquals(Set.of(new BlockPos(4, 9, 8), new BlockPos(4, 10, 8)),
                PredictedSupportTracker.possiblePlacedPositions(hit));
    }

    @Test
    void retainedPredictionPositionsCoverMultiBlockAndRemotePlacementsExactly() {
        Map<Integer, Set<BlockPos>> pending = new LinkedHashMap<>();
        BlockPos doorLower = new BlockPos(1, 64, 1);
        BlockPos doorUpper = doorLower.above();
        BlockPos remoteScaffolding = new BlockPos(7, 64, 1);

        PredictedSupportTracker.mergeRetainedPosition(pending, 12, doorLower);
        PredictedSupportTracker.mergeRetainedPosition(pending, 12, doorUpper);
        PredictedSupportTracker.mergeRetainedPosition(pending, 12, remoteScaffolding);
        Set<Integer> localPredictions = new HashSet<>(Set.of(12));
        assertTrue(PredictedSupportTracker.consumeLocalPrediction(
                localPredictions, 12
        ));

        assertEquals(Set.of(doorLower, doorUpper, remoteScaffolding), pending.get(12));
    }

    @Test
    void rawReuseOfFailedSequenceMergesFallbackWithRetainedPositions() {
        Map<Integer, Set<BlockPos>> pending = new LinkedHashMap<>();
        BlockPos failedGhost = new BlockPos(1, 64, 1);
        BlockPos rawClicked = new BlockPos(4, 64, 4);
        BlockPos rawAdjacent = rawClicked.above();
        PredictedSupportTracker.mergeRetainedPosition(pending, 12, failedGhost);

        Set<Integer> localPredictions = new HashSet<>(Set.of(12));
        assertTrue(PredictedSupportTracker.consumeLocalPrediction(
                localPredictions, 12
        ));
        assertFalse(PredictedSupportTracker.consumeLocalPrediction(
                localPredictions, 12
        ));
        PredictedSupportTracker.mergePlacementFallback(
                pending,
                12,
                Set.of(rawClicked, rawAdjacent)
        );

        assertEquals(Set.of(failedGhost, rawClicked, rawAdjacent), pending.get(12));
    }

    @Test
    void localPredictionWithNoBlockChangesDoesNotCreateFallbackSupports() {
        Map<Integer, Set<BlockPos>> pending = new LinkedHashMap<>();
        Set<Integer> localPredictions = new HashSet<>(Set.of(15));

        assertTrue(PredictedSupportTracker.consumeLocalPrediction(
                localPredictions, 15
        ));
        assertFalse(pending.containsKey(15));
    }

    @Test
    void changingLevelOrPredictionHandlerInvalidatesTheContext() {
        Object connection = new Object();
        Object level = new Object();
        Object handler = new Object();

        assertTrue(PredictedSupportTracker.samePredictionContext(
                connection, level, handler, connection, level, handler
        ));
        assertFalse(PredictedSupportTracker.samePredictionContext(
                connection, level, handler, connection, new Object(), handler
        ));
        assertFalse(PredictedSupportTracker.samePredictionContext(
                connection, level, handler, connection, level, new Object()
        ));
    }
}
