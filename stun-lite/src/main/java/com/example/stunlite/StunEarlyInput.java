package com.example.stunlite;

import com.example.stunlite.mixin.KeyMappingAccessor;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.world.phys.HitResult;

/** Read-only permission for the optional early, pre-physics completion path. */
final class StunEarlyInput {
    private StunEarlyInput() {
    }

    static boolean isClear(Minecraft client) {
        try {
            if (client == null || client.options == null || client.mouseHandler == null
                    || client.screen != null || client.getOverlay() != null
                    || client.isPaused() || !client.isWindowActive() || !client.mouseHandler.isMouseGrabbed()) {
                return false;
            }
            Options keys = client.options;
            // Held use can generate another action even without a queued click.
            // Held attack at an entity is fine; mining must keep vanilla priority.
            if (keys.keyUse.isDown() || keys.keyAttack.isDown()
                    && (client.hitResult == null || client.hitResult.getType() != HitResult.Type.ENTITY)) {
                return false;
            }
            if (queued(keys.keyAttack) || queued(keys.keyUse) || queued(keys.keyPickItem)
                    || queued(keys.keyTogglePerspective) || queued(keys.keySmoothCamera)
                    || queued(keys.keyToggleGui) || queued(keys.keyToggleSpectatorShaderEffects)
                    || queued(keys.keySocialInteractions) || queued(keys.keyInventory)
                    || queued(keys.keyAdvancements) || queued(keys.keyQuickActions)
                    || queued(keys.keySwapOffhand) || queued(keys.keyDrop) || queued(keys.keyChat)
                    || queued(keys.keyCommand) || queued(keys.keySpectatorHotbar)) {
                return false;
            }
            for (KeyMapping key : keys.keyHotbarSlots) {
                if (queued(key)) {
                    return false;
                }
            }
            // Walking/sprinting are not competing actions. Their held/queued
            // keys must not disable the early path during ordinary movement.
            return true;
        } catch (RuntimeException ignored) {
            // Unknown input state only loses the optimization; vanilla still runs.
            return false;
        }
    }

    private static boolean queued(KeyMapping key) {
        return !(key instanceof KeyMappingAccessor accessor) || accessor.stunlite$getClickCount() != 0;
    }
}
