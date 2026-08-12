package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.ShieldHelperRuntime;
import com.example.shieldhelper.client.ShieldSequenceController;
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
    private void shieldhelper$runPreMovementActions(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        ShieldHelperRuntime.beforePlayerMovement(player);
    }

    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;sendPosition()V"))
    private void shieldhelper$runBeforeMovementPacket(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        ShieldSequenceController.beforePlayerMovementPacket(player);
        VanillaWebInteraction.beforeMovementPacket(player);
    }

    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;sendPosition()V",
            shift = At.Shift.AFTER))
    private void shieldhelper$runAfterMovementPacket(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        ShieldSequenceController.afterPlayerMovement(player);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void shieldhelper$finishVanillaWebInput(CallbackInfo ci) {
        VanillaWebInteraction.afterPlayerTick((LocalPlayer) (Object) this);
    }
}
