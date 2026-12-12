package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.SilentRotation;
import com.example.shieldhelper.client.ShieldSequenceController;
import com.example.shieldhelper.client.VanillaWebInteraction;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerSilentRotationMixin {
    @Unique
    private SilentRotation.Snapshot shieldhelper$movementSnapshot;

    @Inject(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/ClientInput;tick()V", shift = At.Shift.AFTER))
    private void shieldhelper$prepareWebMovement(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        ShieldSequenceController.prepareShieldDisableSneak(player);
        ShieldSequenceController.prepareFastStunMovement(player);
        VanillaWebInteraction.prepareMovement(player);
        if (!player.isPassenger()
                && SilentRotation.active() && !SilentRotation.appliedTo(player)) {
            this.shieldhelper$movementSnapshot = SilentRotation.apply(player);
        }
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void shieldhelper$restoreVisibleRotation(CallbackInfo ci) {
        ShieldSequenceController.restoreFastStunMovement((LocalPlayer) (Object) this);
        if (this.shieldhelper$movementSnapshot != null) {
            this.shieldhelper$movementSnapshot.restore((LocalPlayer) (Object) this);
            this.shieldhelper$movementSnapshot = null;
        }
    }
}
