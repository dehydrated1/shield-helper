package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.VanillaWebInteraction;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerVanillaWebInteractionMixin {
    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/AbstractClientPlayer;tick()V", shift = At.Shift.AFTER))
    private void shieldhelper$prepareVanillaWebInput(CallbackInfo ci) {
        VanillaWebInteraction.prepareInput((LocalPlayer) (Object) this);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void shieldhelper$finishVanillaWebInput(CallbackInfo ci) {
        VanillaWebInteraction.afterPlayerTick((LocalPlayer) (Object) this);
    }
}
