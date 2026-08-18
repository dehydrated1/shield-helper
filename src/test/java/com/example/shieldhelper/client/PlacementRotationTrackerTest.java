package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PlacementRotationTrackerTest {
    @Test
    void rejectedAndAcceptedPlacementsBothRemainPossibleBaselines() {
        TreeSet<Double> possible = new TreeSet<>();
        possible.add(6.0D);
        possible.add(8.0D);

        assertFalse(PlacementRotationTracker.isSafeAgainstPossibleBaselines(
                possible, 6.0D, 0.1D
        ));
        assertFalse(PlacementRotationTracker.isSafeAgainstPossibleBaselines(
                possible, 8.0D, 0.1D
        ));
        assertTrue(PlacementRotationTracker.isSafeAgainstPossibleBaselines(
                possible, 10.0D, 0.1D
        ));
        assertTrue(PlacementRotationTracker.isSafeAgainstPossibleBaselines(
                possible, 2.0D, 0.1D
        ));
    }

    @Test
    void outboundMovementUsesTheExactRawPacketYawDelta() {
        assertEquals(8.0D, PlacementRotationTracker.movementYawStep(10.0F, 18.0F));
        assertEquals(340.0D, PlacementRotationTracker.movementYawStep(170.0F, -170.0F));
        assertTrue(Double.isNaN(PlacementRotationTracker.movementYawStep(
                Float.NaN, 10.0F
        )));
    }

    @Test
    void mountedPlacementsDoNotChangeGrimsDuplicateBaseline() {
        assertFalse(PlacementRotationTracker.tracksPlacement(true));
        assertTrue(PlacementRotationTracker.tracksPlacement(false));
    }
}
