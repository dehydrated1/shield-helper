package com.example.stunlite;

import java.lang.reflect.Field;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunDebugStatusTest {
    @Test
    void defaultsDistinguishUnknownMeasurementsFromRealZero() {
        StunDebugStatus.Snapshot snapshot = new StunDebugStatus.State().snapshot();

        assertEquals(0, snapshot.tickHeads());
        assertEquals(0, snapshot.tickReturns());
        assertEquals(0, snapshot.inputs());
        assertEquals(0, snapshot.starts());
        assertEquals(0, snapshot.followUps());
        assertEquals("none", snapshot.lastInput());
        assertEquals("none", snapshot.lastStart());
        assertEquals("none", snapshot.lastFollowUp());
        assertFalse(snapshot.hasFollowUp());
        assertEquals(0, snapshot.elapsedNanos());
        assertTrue(Float.isNaN(snapshot.charge()));
        assertEquals(-1, snapshot.logInfoEnabled());
        assertEquals(0, snapshot.failures());
        assertEquals("none", snapshot.lastFailure());
    }

    @Test
    void hooksHaveIndependentCounters() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.tickHead();
        state.tickHead();
        state.tickReturn();
        state.input("entity");
        state.input("block");
        state.input("miss");
        state.start("started");
        state.followUp("sent", 12_345_678, 0.2F);

        StunDebugStatus.Snapshot snapshot = state.snapshot();
        assertEquals(2, snapshot.tickHeads());
        assertEquals(1, snapshot.tickReturns());
        assertEquals(3, snapshot.inputs());
        assertEquals(1, snapshot.starts());
        assertEquals(1, snapshot.followUps());
        assertEquals("miss", snapshot.lastInput());
        assertEquals("started", snapshot.lastStart());
        assertEquals("sent", snapshot.lastFollowUp());
        assertEquals(12_345_678, snapshot.elapsedNanos());
        assertEquals(0.2F, snapshot.charge());
    }

    @Test
    void laterInputAndStartDoNotEraseFollowUpEvidence() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.followUp("deadline", 100_000_001, 0.1F);
        state.input("entity");
        state.start("not_blocking");
        state.tickHead();
        state.tickReturn();

        StunDebugStatus.Snapshot snapshot = state.snapshot();
        assertTrue(snapshot.hasFollowUp());
        assertEquals(1, snapshot.followUps());
        assertEquals("deadline", snapshot.lastFollowUp());
        assertEquals(100_000_001, snapshot.elapsedNanos());
        assertEquals(0.1F, snapshot.charge());
        assertEquals("entity", snapshot.lastInput());
        assertEquals("not_blocking", snapshot.lastStart());
    }

    @Test
    void zeroElapsedFollowUpIsARealMeasurement() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.followUp("sent", 0, 0.0F);

        StunDebugStatus.Snapshot snapshot = state.snapshot();
        assertTrue(snapshot.hasFollowUp());
        assertEquals(0, snapshot.elapsedNanos());
        assertEquals(0.0F, snapshot.charge());
    }

    @Test
    void subsequentFollowUpReplacesOnlyItsOwnEvidence() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.input("entity");
        state.start("started");
        state.followUp("sent", 1_000_000, 0.1F);
        state.followUp("target_lost", 20_000_000, Float.NaN);

        StunDebugStatus.Snapshot snapshot = state.snapshot();
        assertEquals(2, snapshot.followUps());
        assertEquals("target_lost", snapshot.lastFollowUp());
        assertEquals(20_000_000, snapshot.elapsedNanos());
        assertTrue(Float.isNaN(snapshot.charge()));
        assertEquals("entity", snapshot.lastInput());
        assertEquals("started", snapshot.lastStart());
    }

    @Test
    void loggerStateHasUnknownDisabledAndEnabledValues() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        assertEquals(-1, state.snapshot().logInfoEnabled());
        state.loggerInfo(false);
        assertEquals(0, state.snapshot().logInfoEnabled());
        state.loggerInfo(true);
        assertEquals(1, state.snapshot().logInfoEnabled());
        state.loggerInfo(false);
        assertEquals(0, state.snapshot().logInfoEnabled());
    }

    @Test
    void failureKeepsLatestFixedTagAndDoesNotReplaceAttackEvidence() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.input("entity");
        state.start("started");
        state.followUp("sent", 2_000_000, 0.3F);
        state.failure("tick_head");
        state.failure("tick_return");

        StunDebugStatus.Snapshot snapshot = state.snapshot();
        assertEquals(2, snapshot.failures());
        assertEquals("tick_return", snapshot.lastFailure());
        assertEquals("entity", snapshot.lastInput());
        assertEquals("started", snapshot.lastStart());
        assertEquals("sent", snapshot.lastFollowUp());
    }

    @Test
    void snapshotsAreImmutableCopies() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.followUp("sent", 3_000_000, 0.4F);
        StunDebugStatus.Snapshot before = state.snapshot();
        state.followUp("cancelled", 4_000_000, 0.5F);
        state.input("block");
        state.loggerInfo(true);
        state.failure("input");

        assertEquals(1, before.followUps());
        assertEquals("sent", before.lastFollowUp());
        assertEquals(3_000_000, before.elapsedNanos());
        assertEquals(0.4F, before.charge());
        assertEquals(0, before.inputs());
        assertEquals(-1, before.logInfoEnabled());
        assertEquals(0, before.failures());
        assertEquals(2, state.snapshot().followUps());
        assertTrue(StunDebugStatus.Snapshot.class.isRecord());
    }

    @Test
    void isolatedStatesDoNotShareEvents() {
        StunDebugStatus.State first = new StunDebugStatus.State();
        StunDebugStatus.State second = new StunDebugStatus.State();
        first.tickHead();
        first.input("entity");
        first.start("started");
        first.followUp("sent", 1, 1.0F);
        first.loggerInfo(true);
        first.failure("input");

        assertEquals(new StunDebugStatus.State().snapshot(), second.snapshot());
    }

    @Test
    void allCountersSaturateInsteadOfWrapping() throws ReflectiveOperationException {
        StunDebugStatus.State state = new StunDebugStatus.State();
        for (String name : new String[]{"tickHeads", "tickReturns", "inputs", "starts", "followUps", "failures"}) {
            Field field = StunDebugStatus.State.class.getDeclaredField(name);
            field.setAccessible(true);
            field.setLong(state, Long.MAX_VALUE - 1);
        }
        for (int i = 0; i < 3; i++) {
            state.tickHead();
            state.tickReturn();
            state.input("entity");
            state.start("started");
            state.followUp("sent", i, 0.0F);
            state.failure("input");
        }

        StunDebugStatus.Snapshot snapshot = state.snapshot();
        assertEquals(Long.MAX_VALUE, snapshot.tickHeads());
        assertEquals(Long.MAX_VALUE, snapshot.tickReturns());
        assertEquals(Long.MAX_VALUE, snapshot.inputs());
        assertEquals(Long.MAX_VALUE, snapshot.starts());
        assertEquals(Long.MAX_VALUE, snapshot.followUps());
        assertEquals(Long.MAX_VALUE, snapshot.failures());
        assertEquals(2, snapshot.elapsedNanos());
    }

    @Test
    void nullTagsHaveStableFallbacks() {
        StunDebugStatus.State state = new StunDebugStatus.State();
        state.input(null);
        state.start(null);
        state.followUp(null, 0, Float.NaN);
        state.failure(null);

        StunDebugStatus.Snapshot snapshot = state.snapshot();
        assertEquals("none", snapshot.lastInput());
        assertEquals("none", snapshot.lastStart());
        assertEquals("none", snapshot.lastFollowUp());
        assertEquals("none", snapshot.lastFailure());
        assertTrue(snapshot.hasFollowUp());
    }
}
