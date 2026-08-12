package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.ShieldSequenceController;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftUseItemMixin {
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void shieldhelper$blockUseDuringSequence(CallbackInfo callbackInfo) {
        if (ShieldSequenceController.blocksManualUse((Minecraft) (Object) this)) {
            callbackInfo.cancel();
        }
    }
}
