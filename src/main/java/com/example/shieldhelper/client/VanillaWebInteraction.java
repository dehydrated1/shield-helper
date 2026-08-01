package com.example.shieldhelper.client;

import com.example.shieldhelper.ShieldHelperMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;

import java.util.function.BooleanSupplier;

@Environment(EnvType.CLIENT)
public final class VanillaWebInteraction {
    private static Pending pending;

    private VanillaWebInteraction() {
    }

    public static boolean begin(Minecraft client, LocalPlayer player, Object holder, BooleanSupplier preparation,
                                Runnable action, Runnable cancellation) {
        if (client == null || player == null || client.player != player || client.screen != null
                || player.isPassenger() || client.getCameraEntity() != player
                || holder == null || preparation == null || action == null || cancellation == null || pending != null) {
            return false;
        }

        Pending next = new Pending(client, player, holder, preparation, action, cancellation);
        pending = next;
        return true;
    }

    public static void prepareInput(LocalPlayer player) {
        Pending current = pending;
        if (current == null || current.player != player) {
            return;
        }
        if (!hasVanillaSyncContext(current) || player.input == null || player.input.keyPresses == null) {
            cancel(current);
            return;
        }

        try {
            if (!current.preparation.getAsBoolean()) {
                cancel(current);
                return;
            }
        } catch (RuntimeException exception) {
            cancel(current);
            ShieldHelperMod.LOGGER.warn("Shield Helper failed to prepare vanilla web input.", exception);
            return;
        }

        // This runs after vanilla refreshes KeyboardInput but before LocalPlayer compares it with
        // lastSentInput, so vanilla owns the input packet and its synchronization cache.
        Input input = player.input.keyPresses;
        current.originalInput = input;
        current.inputPrepared = true;
        if (!input.shift()) {
            player.input.keyPresses = new Input(
                    input.forward(),
                    input.backward(),
                    input.left(),
                    input.right(),
                    input.jump(),
                    true,
                    input.sprint()
            );
        }
    }

    public static void afterPlayerTick(LocalPlayer player) {
        Pending current = pending;
        if (current == null || current.player != player) {
            return;
        }

        if (!hasVanillaSyncContext(current)) {
            cancel(current);
            return;
        }

        boolean inputSynchronized = current.inputPrepared
                && player.connection != null
                && player.connection.hasClientLoaded()
                && player.getLastSentInput() != null
                && player.getLastSentInput().shift();
        if (!inputSynchronized) {
            return;
        }

        // LocalPlayer has now sent both input and position/rotation through its normal tick path.
        try {
            current.action.run();
        } finally {
            clear(current);
        }
    }

    public static void stop(Object holder) {
        Pending current = pending;
        if (current != null && current.holder == holder) {
            clear(current);
        }
    }

    public static void cancel() {
        Pending current = pending;
        if (current != null) {
            cancel(current);
        }
    }

    public static void cancelIfScreenOpen(Minecraft client) {
        Pending current = pending;
        if (current != null && current.client == client && client.screen != null) {
            cancel(current);
        }
    }

    private static void cancel(Pending current) {
        if (pending != current) {
            return;
        }
        clear(current);
        current.cancellation.run();
    }

    private static boolean hasVanillaSyncContext(Pending current) {
        return current.client.player == current.player
                && current.client.screen == null
                && !current.player.isPassenger()
                && current.client.getCameraEntity() == current.player;
    }

    private static void clear(Pending expected) {
        if (pending != expected) {
            return;
        }

        pending = null;
        SilentRotation.stop(expected.holder);
        if (expected.originalInput != null && expected.player.input != null) {
            expected.player.input.keyPresses = expected.originalInput;
        }
    }

    private static final class Pending {
        private final Minecraft client;
        private final LocalPlayer player;
        private final Object holder;
        private final BooleanSupplier preparation;
        private final Runnable action;
        private final Runnable cancellation;
        private Input originalInput;
        private boolean inputPrepared;

        private Pending(Minecraft client, LocalPlayer player, Object holder, BooleanSupplier preparation,
                        Runnable action, Runnable cancellation) {
            this.client = client;
            this.player = player;
            this.holder = holder;
            this.preparation = preparation;
            this.action = action;
            this.cancellation = cancellation;
        }
    }
}
