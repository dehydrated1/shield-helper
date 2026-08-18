package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.ShieldSequenceController;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Captures every block position retained by vanilla's local prediction. */
@Mixin(BlockStatePredictionHandler.class)
public abstract class BlockStatePredictionHandlerMixin {
    @Inject(method = "startPredicting", at = @At("RETURN"))
    private void shieldhelper$capturePredictionSequence(
            CallbackInfoReturnable<BlockStatePredictionHandler> cir
    ) {
        BlockStatePredictionHandler handler =
                (BlockStatePredictionHandler) (Object) this;
        ShieldSequenceController.onPredictionStarted(
                net.minecraft.client.Minecraft.getInstance().player,
                handler,
                handler.currentSequence()
        );
    }

    @Inject(method = "retainKnownServerState", at = @At("HEAD"))
    private void shieldhelper$captureRetainedPrediction(
            BlockPos position,
            BlockState serverVerifiedState,
            LocalPlayer player,
            CallbackInfo ci
    ) {
        BlockStatePredictionHandler handler =
                (BlockStatePredictionHandler) (Object) this;
        ShieldSequenceController.onPredictedBlockStateRetained(
                player,
                handler,
                handler.currentSequence(),
                position
        );
    }
}
