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

    public static void cancelPendingSequences() {
        triggerCooldownTicks = 0;
        ShieldSequenceController.cancelActive();
        VanillaWebInteraction.cancel();
        SilentRotation.clear();
    }

    private static void tick(Minecraft client) {
        VanillaWebInteraction.cancelIfScreenOpen(client);
        if (triggerCooldownTicks > 0) {
            triggerCooldownTicks--;
        }

        ShieldHelperConfig config = ShieldHelperConfig.get();
        handleMacroToggleHotkey(client, config);
        ShieldSequenceController.tickActive(client);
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
