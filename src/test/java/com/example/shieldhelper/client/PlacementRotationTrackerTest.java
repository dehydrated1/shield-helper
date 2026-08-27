package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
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
        assertEquals(
                PlacementRotationTracker.movementYawStep(1_000_000.0F, 0.01F),
                PlacementRotationTracker.movementYawStep(1_000_000.0F, 0.02F),
                "Grim subtracts packet yaws as floats before widening the delta"
        );
        assertTrue(Double.isNaN(PlacementRotationTracker.movementYawStep(
                Float.NaN, 10.0F
        )));
    }

    @Test
    void mountedPlacementsDoNotChangeGrimsDuplicateBaseline() {
        assertFalse(PlacementRotationTracker.tracksPlacement(true));
        assertTrue(PlacementRotationTracker.tracksPlacement(false));
    }

    @Test
    void fullHistoryEvictsTheEldestBaselineInsteadOfGivingUp() {
        LinkedHashSet<Double> history = new LinkedHashSet<>();
        TreeSet<Double> values = new TreeSet<>();
        for (int step = 1; step <= 5; step++) {
            PlacementRotationTracker.recordBaseline(history, values, step * 10.0D, 3);
        }

        // The window stays bounded and holds only the newest entries, so a
        // filled history can never disable placement the way an overflow flag did.
        assertEquals(3, history.size());
        assertEquals(3, values.size());
        assertFalse(values.contains(10.0D));
        assertFalse(values.contains(20.0D));
        assertTrue(values.contains(30.0D));
        assertTrue(values.contains(50.0D));

        // An evicted baseline is no longer treated as a possible Grim value.
        assertTrue(PlacementRotationTracker.isSafeAgainstPossibleBaselines(
                values, 10.0D, 0.1D
        ));
        assertFalse(PlacementRotationTracker.isSafeAgainstPossibleBaselines(
                values, 50.0D, 0.1D
        ));
    }

    @Test
    void rerecordingAKnownBaselineRefreshesItWithoutConsumingASlot() {
        LinkedHashSet<Double> history = new LinkedHashSet<>();
        TreeSet<Double> values = new TreeSet<>();
        PlacementRotationTracker.recordBaseline(history, values, 10.0D, 2);
        PlacementRotationTracker.recordBaseline(history, values, 20.0D, 2);
        PlacementRotationTracker.recordBaseline(history, values, 10.0D, 2);
        PlacementRotationTracker.recordBaseline(history, values, 30.0D, 2);

        // 10 was refreshed by its repeat, so 20 is the eldest and is evicted.
        assertEquals(2, values.size());
        assertTrue(values.contains(10.0D));
        assertTrue(values.contains(30.0D));
        assertFalse(values.contains(20.0D));
    }

    @Test
    void malformedBaselinesAreIgnored() {
        LinkedHashSet<Double> history = new LinkedHashSet<>();
        TreeSet<Double> values = new TreeSet<>();
        PlacementRotationTracker.recordBaseline(history, values, Double.NaN, 4);
        PlacementRotationTracker.recordBaseline(history, values, 10.0D, 0);
        PlacementRotationTracker.recordBaseline(null, values, 10.0D, 4);
        PlacementRotationTracker.recordBaseline(history, null, 10.0D, 4);

        assertTrue(values.isEmpty());
        assertTrue(history.isEmpty());
    }
}
