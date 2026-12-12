package com.example.stunlite;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Vanilla Controls registration and one optional Loader compatibility lookup. */
public final class StunLiteControls {
    private static final Logger LOGGER = LoggerFactory.getLogger("stun-lite");
    private static final String BRIDGE_ENTRYPOINT = "stun-lite:attack-owner-v1";
    private static KeyMapping toggleKey;
    private static KeyMapping settingsKey;
    private static StunLiteOwnership ownership;
    private static boolean shieldHelperInstalled;
    private static Boolean requestedEnabled;

    private StunLiteControls() {
    }

    public static KeyMapping register() {
        if (toggleKey == null) {
            // Called at Options.load HEAD: vanilla loads/saves this key and shows
            // it in Controls. Do not access Minecraft.options during construction.
            toggleKey = new KeyMapping("key.stun-lite.toggle", InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_J, KeyMapping.Category.GAMEPLAY);
            settingsKey = new KeyMapping("key.stun-lite.settings", InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_UNKNOWN, KeyMapping.Category.GAMEPLAY);
            FabricLoader loader = FabricLoader.getInstance();
            shieldHelperInstalled = loader.isModLoaded("shield-helper");
            ownership = new StunLiteOwnership(shieldHelperInstalled, findBridge(loader));
            // Apply persisted ownership only from the safe tick dispatcher, not
            // while Options or a menu is being constructed.
            requestedEnabled = StunLiteConfig.get().enabled;
        }
        return toggleKey;
    }

    public static KeyMapping settingsKey() {
        register();
        return settingsKey;
    }

    public static Component toggleKeyDisplayName() {
        return register().getTranslatedKeyMessage();
    }

    public static boolean isAvailable() {
        return ownership != null && ownership.isAvailable();
    }

    public static boolean isEnabled() {
        return isAvailable() && (requestedEnabled != null ? requestedEnabled : ownership.isEnabled());
    }

    /** GUI callbacks only enqueue intent; they never restore slots or call the bridge. */
    public static void requestEnabled(boolean enabled) {
        if (!isAvailable()) {
            return;
        }
        requestedEnabled = enabled;
        StunLiteConfig.get().enabled = enabled;
        StunLiteConfig.save();
    }

    public static Component statusText() {
        String message = !isAvailable() ? "stun-lite.message.compatibility_required"
                : !isEnabled() ? "stun-lite.message.off"
                : !canAttack() ? "stun-lite.message.waiting"
                : shieldHelperInstalled ? "stun-lite.message.on_shared" : "stun-lite.message.on";
        return Component.translatable(message);
    }

    @SuppressWarnings("unchecked")
    private static Predicate<Boolean> findBridge(FabricLoader loader) {
        if (!shieldHelperInstalled) {
            return null;
        }
        try {
            for (var provider : loader.getEntrypointContainers(BRIDGE_ENTRYPOINT, Predicate.class)) {
                if (provider.getProvider().getMetadata().getId().equals("shield-helper")) {
                    return (Predicate<Boolean>) provider.getEntrypoint();
                }
            }
        } catch (RuntimeException failure) {
            LOGGER.warn("Stun Lite could not initialize Shield Helper compatibility.", failure);
        }
        return null;
    }

    public static boolean canAttack() {
        return requestedEnabled == null && ownership != null && ownership.canAttack();
    }

    public static void tick(Minecraft client) {
        if (toggleKey == null || ownership == null) {
            return;
        }
        boolean clicked = false;
        while (toggleKey.consumeClick()) {
            clicked = true;
        }
        boolean openSettings = false;
        while (settingsKey.consumeClick()) {
            openSettings = true;
        }
        boolean canToggle = client.player != null && client.level != null
                && client.player.connection.hasClientLoaded()
                && client.screen == null && client.getOverlay() == null;
        try {
            boolean wasReady = ownership.canAttack();
            if (clicked && canToggle) {
                if (!isAvailable()) {
                    notifyPlayer(client, "stun-lite.message.compatibility_required");
                } else {
                    requestEnabled(!isEnabled());
                }
            }
            if (requestedEnabled != null) {
                boolean enabled = requestedEnabled;
                requestedEnabled = null;
                // This runs at Minecraft.tick HEAD, before physics and input.
                // Release Lite's owned weapon before another mod can take over.
                StunLite.cancelPending(client);
                if (!ownership.setEnabled(enabled)) {
                    notifyPlayer(client, "stun-lite.message.compatibility_required");
                } else if (canToggle) {
                    showStatus(client);
                }
            } else {
                ownership.refresh();
                if (!wasReady && ownership.canAttack() && canToggle) {
                    showStatus(client);
                }
            }
        } catch (RuntimeException failure) {
            LOGGER.warn("Stun Lite disabled itself after a compatibility failure.", failure);
            notifyPlayer(client, "stun-lite.message.compatibility_failed");
        }
        if (openSettings && canToggle) {
            client.setScreen(new StunLiteConfigScreen(null));
        }
    }

    private static void showStatus(Minecraft client) {
        if (StunLiteConfig.get().statusNotifications && client.player != null) {
            client.player.sendOverlayMessage(statusText());
        }
    }

    private static void notifyPlayer(Minecraft client, String message) {
        if (client.player != null) {
            client.player.sendOverlayMessage(Component.translatable(message));
        }
    }
}
