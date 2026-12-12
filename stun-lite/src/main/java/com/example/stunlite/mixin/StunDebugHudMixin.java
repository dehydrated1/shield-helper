package com.example.stunlite.mixin;

import com.example.stunlite.StunDebugHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class StunDebugHudMixin {
    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void stunlite$debugHud(GuiGraphicsExtractor extractor, DeltaTracker delta, CallbackInfo ci) {
        StunDebugHud.extract(extractor);
    }
}
