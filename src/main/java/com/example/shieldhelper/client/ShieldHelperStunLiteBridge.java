package com.example.shieldhelper.client;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Optional Fabric entrypoint protocol: {@code stun-lite:attack-owner-v1}.
 * Call on the client thread at Minecraft.tick HEAD, before either mod attacks.
 */
public final class ShieldHelperStunLiteBridge implements Predicate<Boolean> {
    private static volatile boolean requested;
    private final BooleanSupplier yieldAction;

    public ShieldHelperStunLiteBridge() {
        this(ShieldSequenceController::yieldForStunLite);
    }

    ShieldHelperStunLiteBridge(BooleanSupplier yieldAction) {
        this.yieldAction = Objects.requireNonNull(yieldAction, "yieldAction");
    }

    @Override
    public boolean test(Boolean request) {
        // Suspension takes effect before cleanup runs, even when that cleanup
        // needs another vanilla movement boundary. Never alter the user's config.
        requested = Boolean.TRUE.equals(request);
        return !requested || this.yieldAction.getAsBoolean();
    }

    public static boolean isRequested() {
        return requested;
    }
}
