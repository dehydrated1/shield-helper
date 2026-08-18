package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.ShieldSequenceController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftUseItemMixin {
    @Redirect(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;"
                    + "swing(Lnet/minecraft/world/InteractionHand;)V",
            ordinal = 1))
    private void shieldhelper$suppressDeferredAttackSwing(LocalPlayer player,
                                                           InteractionHand hand) {
        if (!ShieldSequenceController.consumeSuppressedOuterAttackSwing(
                (Minecraft) (Object) this
        )) {
            try {
                player.swing(hand);
            } catch (RuntimeException exception) {
                ShieldSequenceController.repairMissingOuterAttackSwing(
                        (Minecraft) (Object) this,
                        player,
                        exception
                );
                throw exception;
            }
        }
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void shieldhelper$blockUseDuringSequence(CallbackInfo callbackInfo) {
        if (ShieldSequenceController.blocksManualUse((Minecraft) (Object) this)) {
            callbackInfo.cancel();
        }
    }

    @Inject(method = "pickBlockOrEntity", at = @At("HEAD"), cancellable = true)
    private void shieldhelper$blockPickDuringSequence(CallbackInfo callbackInfo) {
        if (ShieldSequenceController.blocksManualUse((Minecraft) (Object) this)) {
            callbackInfo.cancel();
        }
    }
}
