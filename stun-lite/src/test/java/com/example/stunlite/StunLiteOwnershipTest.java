package com.example.stunlite;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunLiteOwnershipTest {
    @Test
    void standaloneStartsEnabledAndReadyWithoutAnyBridge() {
        var ownership = new StunLiteOwnership(false, null);
        assertTrue(ownership.isAvailable());
        assertTrue(ownership.isEnabled());
        assertTrue(ownership.canAttack());
        ownership.refresh();
        assertTrue(ownership.canAttack());
    }

    @Test
    void standaloneToggleImmediatelyStopsAndResumesAutomation() {
        var ownership = new StunLiteOwnership(false, null);
        assertTrue(ownership.toggle());
        assertFalse(ownership.isEnabled());
        assertFalse(ownership.canAttack());
        assertTrue(ownership.toggle());
        assertTrue(ownership.isEnabled());
        assertTrue(ownership.canAttack());
    }

    @Test
    void fullModInstalledStartsDisabledWithoutStealingAttacks() {
        var requests = new ArrayList<Boolean>();
        var ownership = new StunLiteOwnership(true, request -> {
            requests.add(request);
            return true;
        });
        assertTrue(ownership.isAvailable());
        assertFalse(ownership.isEnabled());
        assertFalse(ownership.canAttack());
        requests.clear();
        ownership.refresh();
        assertEquals(List.of(false), requests);
        assertFalse(ownership.canAttack());
    }

    @Test
    void olderFullModWithoutBridgeLoadsButCannotEnableLite() {
        var ownership = new StunLiteOwnership(true, null);
        assertFalse(ownership.isAvailable());
        assertFalse(ownership.isEnabled());
        assertFalse(ownership.toggle());
        ownership.refresh();
        assertFalse(ownership.isEnabled());
        assertFalse(ownership.canAttack());
    }

    @Test
    void enablingWaitsForTheFullModToFinishItsSafeCleanup() {
        var ready = new AtomicBoolean(false);
        var requests = new ArrayList<Boolean>();
        var ownership = new StunLiteOwnership(true, request -> {
            requests.add(request);
            return ready.get();
        });
        requests.clear();
        assertTrue(ownership.toggle());
        assertTrue(ownership.isEnabled());
        assertFalse(ownership.canAttack());
        assertEquals(List.of(true), requests);
        ready.set(true);
        ownership.refresh();
        assertTrue(ownership.canAttack());
        assertEquals(List.of(true, true), requests);
    }

    @Test
    void disablingReleasesFullModOwnershipImmediately() {
        var requests = new ArrayList<Boolean>();
        var ownership = new StunLiteOwnership(true, request -> {
            requests.add(request);
            return true;
        });
        requests.clear();
        assertTrue(ownership.toggle());
        assertTrue(ownership.canAttack());
        assertTrue(ownership.toggle());
        assertEquals(List.of(true, false), requests);
        assertFalse(ownership.isEnabled());
        assertFalse(ownership.canAttack());
    }

    @Test
    void checkingAttackEligibilityDoesNotPollOrQueueOwnershipRequests() {
        var calls = new AtomicInteger();
        var ownership = new StunLiteOwnership(true, request -> {
            calls.incrementAndGet();
            return false;
        });
        ownership.toggle();
        int callsAfterToggle = calls.get();
        for (int attempt = 0; attempt < 10; attempt++) {
            assertFalse(ownership.canAttack());
        }
        assertEquals(callsAfterToggle, calls.get());
    }

    @Test
    void lostReadinessImmediatelyPreventsAnotherAutomaticAttack() {
        var ready = new AtomicBoolean(true);
        var ownership = new StunLiteOwnership(true, request -> ready.get());
        ownership.toggle();
        assertTrue(ownership.canAttack());
        ready.set(false);
        ownership.refresh();
        assertTrue(ownership.isEnabled());
        assertTrue(ownership.isAvailable());
        assertFalse(ownership.canAttack());
    }

    @Test
    void failedActivationReleasesOwnershipAndPermanentlyFailsClosed() {
        var problem = new IllegalStateException("bridge failed");
        var requests = new ArrayList<Boolean>();
        var ownership = new StunLiteOwnership(true, request -> {
            requests.add(request);
            if (request) {
                throw problem;
            }
            return true;
        });
        requests.clear();
        assertSame(problem, assertThrows(IllegalStateException.class, ownership::toggle));
        assertEquals(List.of(true, false), requests);
        assertFalse(ownership.isEnabled());
        assertFalse(ownership.isAvailable());
        assertFalse(ownership.canAttack());
        ownership.refresh();
        assertFalse(ownership.toggle());
        assertEquals(List.of(true, false), requests);
    }

    @Test
    void failedReleaseStillDisablesLiteAndAttemptsBestEffortCleanup() {
        var problem = new IllegalStateException("release failed");
        var fail = new AtomicBoolean(false);
        var requests = new ArrayList<Boolean>();
        var ownership = new StunLiteOwnership(true, request -> {
            requests.add(request);
            if (fail.get()) {
                throw problem;
            }
            return true;
        });
        ownership.toggle();
        requests.clear();
        fail.set(true);
        assertSame(problem, assertThrows(IllegalStateException.class, ownership::toggle));
        assertEquals(List.of(false, false), requests);
        assertFalse(ownership.isEnabled());
        assertFalse(ownership.isAvailable());
        assertFalse(ownership.canAttack());
        ownership.refresh();
        assertEquals(List.of(false, false), requests);
    }

    @Test
    void settingAnExplicitStandaloneStateIsIdempotentInsteadOfToggling() {
        var ownership = new StunLiteOwnership(false, null);
        assertTrue(ownership.setEnabled(true));
        assertTrue(ownership.setEnabled(true));
        assertTrue(ownership.isEnabled());
        assertTrue(ownership.canAttack());
        assertTrue(ownership.setEnabled(false));
        assertTrue(ownership.setEnabled(false));
        assertFalse(ownership.isEnabled());
        assertFalse(ownership.canAttack());
    }

    @Test
    void repeatedExplicitEnableCanRefreshReadinessWithoutReleasingOwnership() {
        var requests = new ArrayList<Boolean>();
        var ready = new AtomicBoolean(false);
        var ownership = new StunLiteOwnership(true, request -> {
            requests.add(request);
            return ready.get();
        });
        assertTrue(ownership.setEnabled(true));
        assertFalse(ownership.canAttack());
        ready.set(true);
        assertTrue(ownership.setEnabled(true));
        assertTrue(ownership.canAttack());
        assertEquals(List.of(true, true), requests);
        assertTrue(ownership.setEnabled(false));
        assertTrue(ownership.setEnabled(false));
        assertEquals(List.of(true, true, false, false), requests);
        assertFalse(ownership.canAttack());
    }

    @Test
    void unavailableBridgeRejectsEitherExplicitStateWithoutEnablingAutomation() {
        var ownership = new StunLiteOwnership(true, null);
        assertFalse(ownership.setEnabled(true));
        assertFalse(ownership.setEnabled(false));
        assertFalse(ownership.isEnabled());
        assertFalse(ownership.canAttack());
    }
}
