package com.example.stunlite;

import java.util.function.Predicate;

/** Optional, JDK-only handshake: request ownership, then wait for safe cleanup. */
final class StunLiteOwnership {
    private final Predicate<Boolean> bridge;
    private boolean available;
    private boolean enabled;
    private boolean ready;

    StunLiteOwnership(boolean shieldHelperInstalled, Predicate<Boolean> bridge) {
        this.bridge = bridge;
        this.available = !shieldHelperInstalled || bridge != null;
        this.enabled = !shieldHelperInstalled;
        this.ready = this.enabled;
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean isAvailable() {
        return available;
    }

    boolean canAttack() {
        return enabled && ready;
    }

    boolean toggle() {
        return setEnabled(!enabled);
    }

    boolean setEnabled(boolean enabled) {
        if (!available) {
            return false;
        }
        this.enabled = enabled;
        refresh();
        return true;
    }

    void refresh() {
        ready = false;
        if (!available) {
            return;
        }
        try {
            boolean yielded = bridge == null || bridge.test(enabled);
            ready = enabled && yielded;
        } catch (RuntimeException failure) {
            // A broken/old compatibility provider must never enable two owners.
            enabled = false;
            available = false;
            try {
                if (bridge != null) {
                    bridge.test(false);
                }
            } catch (RuntimeException releaseFailure) {
                if (releaseFailure != failure) {
                    failure.addSuppressed(releaseFailure);
                }
            }
            throw failure;
        }
    }
}
