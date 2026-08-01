package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ShieldSequenceControllerTest {
    @Test
    void convertsConfiguredMillisecondsToMonotonicDeadlines() {
        long now = 4_000_000_000L;

        assertEquals(now, ShieldSequenceController.deadline(now, 0));
        assertEquals(now, ShieldSequenceController.deadline(now, -50));
        assertEquals(now + 50_000_000L, ShieldSequenceController.deadline(now, 50));
    }
}
