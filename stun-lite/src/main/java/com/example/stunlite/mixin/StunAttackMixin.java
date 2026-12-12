package com.example.stunlite.mixin;

import com.example.stunlite.StunLite;
import com.example.stunlite.StunDebugStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class StunAttackMixin {
    @Inject(method = "startAttack", at = @At("HEAD"))
    private void stunlite$newAttack(CallbackInfoReturnable<Boolean> ci) {
        StunLite.recordAttackInput((Minecraft) (Object) this);
        StunLite.onManualInput((Minecraft) (Object) this);
    }

    @Inject(method = {"startUseItem", "pickBlockOrEntity"}, at = @At("HEAD"))
    private void stunlite$newUse(CallbackInfo ci) {
        StunLite.onManualInput((Minecraft) (Object) this);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"))
    private void stunlite$mining(boolean attacking, CallbackInfo ci) {
        StunLite.onContinueAttack((Minecraft) (Object) this, attacking);
    }

    @Inject(method = "handleKeybinds", at = @At("RETURN"))
    private void stunlite$afterManualInputs(CallbackInfo ci) {
        StunLite.afterManualInputs((Minecraft) (Object) this);
    }

    @Redirect(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;"
                    + "attack(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)V"))
    private void stunlite$attack(MultiPlayerGameMode gameMode, Player player, Entity target) {
        StunLite.onAttack((Minecraft) (Object) this, gameMode, player, target);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void stunlite$cleanup(CallbackInfo ci) {
        StunDebugStatus.tickHead();
        StunLite.onClientTick((Minecraft) (Object) this);
    }

    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;"
                    + "send(Lnet/minecraft/network/protocol/Packet;)V", shift = At.Shift.AFTER))
    private void stunlite$tickEndSent(CallbackInfo ci) {
        StunLite.afterClientTickEnd((Minecraft) (Object) this);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void stunlite$flushDiagnostics(CallbackInfo ci) {
        StunDebugStatus.tickReturn();
        StunLite.flushDiagnostics();
    }
}
