package com.example.shieldhelper.client;

import com.example.shieldhelper.ShieldHelperMod;
import com.example.shieldhelper.mixin.ClientInputAccessor;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

import java.util.function.BooleanSupplier;

@Environment(EnvType.CLIENT)
public final class VanillaWebInteraction {
    private static Pending pending;

    private VanillaWebInteraction() {
    }

    public static boolean begin(Minecraft client, LocalPlayer player, Object holder,
                                BooleanSupplier preparation, BooleanSupplier synchronization,
                                BooleanSupplier eligibility, Runnable action, Runnable cancellation) {
        if (client == null || player == null || client.player != player || client.screen != null
                || player.isPassenger() || client.getCameraEntity() != player
                || holder == null || preparation == null || synchronization == null
                || eligibility == null
                || action == null || cancellation == null || pending != null) {
            return false;
        }

        Pending next = new Pending(
                client,
                player,
                holder,
                preparation,
                synchronization,
                eligibility,
                action,
                cancellation
        );
        pending = next;
        return true;
    }

    public static void prepareMovement(LocalPlayer player) {
        Pending current = pending;
        if (current == null || current.player != player) {
            return;
        }
        if (!hasVanillaSyncContext(current) || player.input == null || player.input.keyPresses == null) {
            cancel(current);
            return;
        }

        if (current.inputPrepared) {
            restorePreparedInput(current);
        }

        Input input = player.input.keyPresses;
        ClientInputAccessor inputAccessor = (ClientInputAccessor) player.input;
        Vec2 moveVector = inputAccessor.shieldhelper$getMoveVector();
        float visibleYaw = player.getYRot();
        current.originalInput = input;
        current.originalMoveVector = moveVector;
        current.inputPrepared = true;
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

        if (SilentRotation.ownedBy(current.holder)) {
            RotationMath.CorrectedMovement corrected = RotationMath.correctMovement(
                    input,
                    moveVector,
                    visibleYaw,
                    SilentRotation.targetYaw(current.holder)
            );
            input = corrected.input();
            moveVector = corrected.moveVector();
        }

        player.input.keyPresses = input;
        inputAccessor.shieldhelper$setMoveVector(moveVector);
    }

    public static void beforeMovementPacket(LocalPlayer player) {
        Pending current = pending;
        if (current == null || current.player != player || !current.actionReady) {
            return;
        }

        if (!hasVanillaSyncContext(current) || !movementSynchronized(player)) {
            current.actionReady = false;
            return;
        }

        try {
            if (!current.synchronization.getAsBoolean()) {
                current.actionReady = false;
                return;
            }
            if (!current.eligibility.getAsBoolean()) {
                return;
            }
            current.action.run();
        } catch (RuntimeException exception) {
            cancel(current);
            ShieldHelperMod.LOGGER.warn("Shield Helper vanilla web interaction failed.", exception);
            return;
        }
        clear(current);
    }

    public static void afterMovementPacket(LocalPlayer player) {
        Pending current = pending;
        if (current == null || current.player != player || !current.inputPrepared) {
            return;
        }
        if (!hasVanillaSyncContext(current) || !movementSynchronized(player)) {
            current.actionReady = false;
            return;
        }

        try {
            // 1.21.2+ sends CLIENT_TICK_END immediately after the movement phase.
            // Sending placement, swing, or slot packets here violates vanilla's
            // movement -> tick-end order. Only arm the action; the next tick's
            // beforeMovementPacket hook performs it with the synchronized rotation.
            current.actionReady = current.synchronization.getAsBoolean();
        } catch (RuntimeException exception) {
            cancel(current);
            ShieldHelperMod.LOGGER.warn("Shield Helper failed to arm post-movement web input.", exception);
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

        if (!current.inputPrepared) {
            return;
        }

        try {
            // The action runs on the following tick, after vanilla sends this prepared
            // input but before it sends the following movement packet.
            current.actionReady = movementSynchronized(player)
                    && current.synchronization.getAsBoolean();
        } catch (RuntimeException exception) {
            cancel(current);
            ShieldHelperMod.LOGGER.warn("Shield Helper failed to validate vanilla web input.", exception);
        } finally {
            restorePreparedInput(current);
        }
    }

    public static void stop(Object holder) {
        Pending current = pending;
        if (current != null && current.holder == holder) {
            clear(current);
        }
    }

    public static void invalidateReady(Object holder) {
        Pending current = pending;
        if (current != null && current.holder == holder) {
            current.actionReady = false;
        }
    }

    public static boolean actionReady(Object holder) {
        Pending current = pending;
        return current != null && current.holder == holder && current.actionReady;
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

    private static boolean movementSynchronized(LocalPlayer player) {
        return player.connection != null
                && player.connection.hasClientLoaded()
                && player.getLastSentInput() != null;
    }

    private static void restorePreparedInput(Pending current) {
        if (current.originalInput != null && current.player.input != null) {
            current.player.input.keyPresses = current.originalInput;
        }
        if (current.originalMoveVector != null && current.player.input != null) {
            ((ClientInputAccessor) current.player.input).shieldhelper$setMoveVector(current.originalMoveVector);
        }
        current.originalInput = null;
        current.originalMoveVector = null;
        current.inputPrepared = false;
    }

    private static void clear(Pending expected) {
        if (pending != expected) {
            return;
        }

        pending = null;
        SilentRotation.stop(expected.holder);
        restorePreparedInput(expected);
    }

    private static final class Pending {
        private final Minecraft client;
        private final LocalPlayer player;
        private final Object holder;
        private final BooleanSupplier preparation;
        private final BooleanSupplier synchronization;
        private final BooleanSupplier eligibility;
        private final Runnable action;
        private final Runnable cancellation;
        private Input originalInput;
        private Vec2 originalMoveVector;
        private boolean inputPrepared;
        private boolean actionReady;

        private Pending(Minecraft client, LocalPlayer player, Object holder,
                        BooleanSupplier preparation, BooleanSupplier synchronization,
                        BooleanSupplier eligibility, Runnable action, Runnable cancellation) {
            this.client = client;
            this.player = player;
            this.holder = holder;
            this.preparation = preparation;
            this.synchronization = synchronization;
            this.eligibility = eligibility;
            this.action = action;
            this.cancellation = cancellation;
        }
    }
}
