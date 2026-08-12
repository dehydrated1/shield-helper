package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StochasticDelayTest {

    @Test
    void rangeSampleAlwaysStaysInsideConfiguredBounds() {
        for (int index = 0; index < 2_000; index++) {
            int sample = StochasticDelay.gaussianRange(35, 85);
            assertTrue(sample >= 35 && sample <= 85);
        }
    }

    @Test
    void equalRangeRetainsLegacyHumanizedBounds() {
        for (int index = 0; index < 100; index++) {
            int sample = StochasticDelay.gaussianRange(50, 50);
            assertTrue(sample >= 25 && sample <= 75);
        }
    }

    @Test
    void zeroRangeNeverProducesANegativeDelay() {
        assertEquals(0, StochasticDelay.gaussianRange(0, 0));
        assertEquals(0, StochasticDelay.gaussianRange(-10, -20));
    }
}
