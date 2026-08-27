package com.example.shieldhelper.client;

import com.example.shieldhelper.ShieldHelperMod;
import com.example.shieldhelper.config.ShieldHelperConfig;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

@Environment(EnvType.CLIENT)
public final class ShieldHelperRuntime {
    private static final String TOGGLE_KEY_TRANSLATION = "key.shield-helper.toggle";
    private static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(ShieldHelperMod.MOD_ID, "controls")
    );

    public static int triggerCooldownTicks;
    private static KeyMapping toggleKeyMapping;

    private ShieldHelperRuntime() {
    }

    public static void register() {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        toggleKeyMapping = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                TOGGLE_KEY_TRANSLATION,
                InputConstants.Type.KEYSYM,
                config.toggleKeyCode,
                KEY_CATEGORY
        ));
        // Queued movement packets are applied before Minecraft.tick begins. Sample
        // their newest interpolation goals here so a strafe reversal is visible to
        // the local player's pre-physics web action in this same tick.
        ClientTickEvents.START_CLIENT_TICK.register(TargetMotionTracker::tick);
        ClientTickEvents.END_CLIENT_TICK.register(ShieldHelperRuntime::tick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> cancelPendingSequences());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> cancelPendingSequences());
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> cancelPendingSequences());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> cancelPendingSequences());
    }

    public static Component toggleKeyDisplayName() {
        return toggleKeyMapping == null
                ? InputConstants.Type.KEYSYM.getOrCreate(ShieldHelperConfig.get().toggleKeyCode).getDisplayName()
                : toggleKeyMapping.getTranslatedKeyMessage();
    }

    /**
     * Pushes the configured toggle key onto the live key mapping. Rebinding
     * normally happens in vanilla's controls screen, so the config value is only
     * the registration default; a config reset must apply it explicitly or the
     * previous binding stays active while the file claims otherwise.
     */
    public static void applyToggleKeyFromConfig(Minecraft client) {
        if (toggleKeyMapping == null) {
            return;
        }

        toggleKeyMapping.setKey(
                InputConstants.Type.KEYSYM.getOrCreate(ShieldHelperConfig.get().toggleKeyCode)
        );
        KeyMapping.resetMapping();
        if (client != null) {
            client.options.save();
        }
    }

    public static void cancelPendingSequences() {
        triggerCooldownTicks = 0;
        ShieldSequenceController.cancelActive();
        VanillaWebInteraction.cancel();
        SilentRotation.clear();
        LatencyCompensation.reset();
        TargetMotionTracker.reset();
        PredictedSupportTracker.reset();
        PlacementRotationTracker.reset();
    }

    public static void beforePlayerMovement(LocalPlayer player) {
        Minecraft client = Minecraft.getInstance();
        if (player == null || client.player != player) {
            return;
        }

        // This hook runs after AbstractClientPlayer.tick refreshes input but before
        // LocalPlayer sends input and movement. Packet actions dispatched here are
        // therefore part of the upcoming vanilla movement tick.
        ShieldSequenceController.tickActive(client);
    }

    private static void tick(Minecraft client) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        if (config.isPingCompensationEnabled()) {
            LatencyCompensation.tick(client);
        } else {
            // Off is a hard boundary: do not retain or refresh any latency state.
            LatencyCompensation.reset();
        }
        VanillaWebInteraction.cancelIfScreenOpen(client);
        if (triggerCooldownTicks > 0) {
            triggerCooldownTicks--;
        }

        handleMacroToggleHotkey(client, config);
    }

    private static void handleMacroToggleHotkey(Minecraft client, ShieldHelperConfig config) {
        if (toggleKeyMapping == null) {
            return;
        }

        boolean clicked = false;
        while (toggleKeyMapping.consumeClick()) {
            clicked = true;
        }
        if (!clicked || !config.hotkeyToggleEnabled || client.screen != null) {
            return;
        }

        config.enabled = !config.enabled;
        ShieldHelperConfig.save();
        sendMacroStatusMessage(client, config);
    }

    private static void sendMacroStatusMessage(Minecraft client, ShieldHelperConfig config) {
        if (!config.statusNotifications || client.player == null) {
            return;
        }

        if (!config.enabled) {
            client.player.sendOverlayMessage(Component.translatable("shield-helper.message.macro_off"));
            return;
        }

        client.player.sendOverlayMessage(Component.translatable(ShieldHelperSafety.isActionAllowed(client, config)
                ? "shield-helper.message.macro_on"
                : "shield-helper.message.macro_blocked"));
    }
}
