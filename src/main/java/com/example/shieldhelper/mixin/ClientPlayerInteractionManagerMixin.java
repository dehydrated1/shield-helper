package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.ShieldSequenceController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class ClientPlayerInteractionManagerMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Unique
    private ShieldSequenceController shieldhelper$controller;

    @Shadow
    public abstract void ensureHasSentCarriedItem();

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void shieldhelper$onAttack(Player player, Entity target, CallbackInfo ci) {
        if (this.shieldhelper$controller().handleAttack(player, target)) {
            ci.cancel();
        }
    }

    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void shieldhelper$capturePlacementBeforePrediction(
            net.minecraft.client.player.LocalPlayer player,
            InteractionHand hand,
            BlockHitResult hitResult,
            CallbackInfoReturnable<InteractionResult> cir
    ) {
        ShieldSequenceController.beforeUseItemOnPrediction(player, hand, hitResult);
    }

    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void shieldhelper$blockDestroyStart(BlockPos pos, Direction direction,
                                                CallbackInfoReturnable<Boolean> cir) {
        if (ShieldSequenceController.blocksManualAttack(this.minecraft)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void shieldhelper$blockDestroyContinue(BlockPos pos, Direction direction,
                                                   CallbackInfoReturnable<Boolean> cir) {
        if (ShieldSequenceController.blocksManualAttack(this.minecraft)) {
            cir.setReturnValue(false);
        }
    }

    @Unique
    private ShieldSequenceController shieldhelper$controller() {
        if (this.shieldhelper$controller == null) {
            this.shieldhelper$controller = new ShieldSequenceController(
                    this.minecraft,
                    (MultiPlayerGameMode) (Object) this,
                    this::ensureHasSentCarriedItem
            );
        }
        return this.shieldhelper$controller;
    }
}
