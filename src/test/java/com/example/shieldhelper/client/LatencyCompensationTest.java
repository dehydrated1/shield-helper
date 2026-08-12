package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LatencyCompensationTest {
    @Test
    void smoothsPingAndTracksDeviationWithoutTickNoise() {
        LatencyCompensation.Estimate first = LatencyCompensation.update(null, 100);
        LatencyCompensation.Estimate second = LatencyCompensation.update(first, 200);

        assertEquals(100.0D, first.averageRttMillis(), 0.0001D);
        assertEquals(0.0D, first.jitterMillis(), 0.0001D);
        assertEquals(125.0D, second.averageRttMillis(), 0.0001D);
        assertEquals(25.0D, second.jitterMillis(), 0.0001D);
        assertEquals(2, second.samples());
    }

    @Test
    void derivesBoundedLeadConfirmationAndTimeoutWindows() {
        LatencyCompensation.Profile profile = LatencyCompensation.profile(300, 25, 4);

        assertEquals(3, profile.leadTicks());
        assertEquals(9, profile.confirmationMovements());
        assertEquals(3, profile.stableObservations());
        assertEquals(1_200, profile.timeoutMillis());
    }

    @Test
    void scalesPredictionAcrossTypicalLatencyProfiles() {
        assertEquals(0, LatencyCompensation.profile(50, 0, 6).leadTicks());
        assertEquals(1, LatencyCompensation.profile(100, 0, 6).leadTicks());
        assertEquals(2, LatencyCompensation.profile(200, 0, 6).leadTicks());
        assertEquals(3, LatencyCompensation.profile(300, 0, 6).leadTicks());

        assertEquals(3, LatencyCompensation.profile(50, 0, 6).confirmationMovements());
        assertEquals(4, LatencyCompensation.profile(100, 0, 6).confirmationMovements());
        assertEquals(6, LatencyCompensation.profile(200, 0, 6).confirmationMovements());
        assertEquals(8, LatencyCompensation.profile(300, 0, 6).confirmationMovements());
    }

    @Test
    void disabledProfilePreservesEveryLegacyTimingConstant() {
        LatencyCompensation.Profile profile = LatencyCompensation.profile(0, 200, 6);

        assertEquals(0, profile.leadTicks());
        assertEquals(3, profile.confirmationMovements());
        assertEquals(2, profile.stableObservations());
        assertEquals(1_000, profile.timeoutMillis());
        assertEquals(2, ShieldSequenceController.maximumSecondWebStartAttempts(profile));
        assertFalse(profile.pingMillis() > 0);
    }

    @Test
    void capsExtremeConnectionsAndPrediction() {
        LatencyCompensation.Profile profile = LatencyCompensation.profile(5_000, 5_000, 2);

        assertEquals(2, profile.leadTicks());
        assertEquals(12, profile.confirmationMovements());
        assertEquals(4, profile.stableObservations());
        assertEquals(3_000, profile.timeoutMillis());
        assertTrue(profile.pingMillis() <= 2_000);
    }
}
