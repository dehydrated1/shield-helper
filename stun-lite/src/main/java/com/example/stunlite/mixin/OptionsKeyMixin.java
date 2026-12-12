package com.example.stunlite.mixin;

import com.example.stunlite.StunLiteControls;
import java.util.Arrays;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Options.class)
public abstract class OptionsKeyMixin {
    @Shadow @Final @Mutable public KeyMapping[] keyMappings;

    @Inject(method = "load", at = @At("HEAD"))
    private void stunlite$registerToggle(CallbackInfo ci) {
        KeyMapping[] liteKeys = {StunLiteControls.register(), StunLiteControls.settingsKey()};
        for (KeyMapping key : liteKeys) {
            boolean present = false;
            for (KeyMapping existing : keyMappings) {
                if (existing == key) {
                    present = true;
                    break;
                }
            }
            if (!present) {
                keyMappings = Arrays.copyOf(keyMappings, keyMappings.length + 1);
                keyMappings[keyMappings.length - 1] = key;
            }
        }
    }
}
