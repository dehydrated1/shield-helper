package com.example.shieldhelper.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.example.shieldhelper.client.ShieldHelperRuntime;
import com.example.shieldhelper.client.ShieldSequenceController;
import com.example.shieldhelper.client.VanillaWebInteraction;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerVanillaWebInteractionMixin {
    @WrapOperation(method = "sendPosition", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;"
                    + "send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void shieldhelper$trackVanillaMovementSend(ClientPacketListener connection,
                                                        Packet<?> packet,
                                                        Operation<Void> original) {
        ShieldSequenceController.beginVanillaMovementSend(packet);
        try {
            original.call(connection, packet);
        } finally {
            ShieldSequenceController.endVanillaMovementSend(packet);
        }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void shieldhelper$runPrePhysicsAttack(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        if (player.connection == null || !player.connection.hasClientLoaded()) {
            // LocalPlayer.tick returns immediately in this state, before every
            // movement/progression hook below. Drop world-bound state here so a
            // level handoff cannot leave manual use blocked indefinitely. The
            // ordinary cancellation path deliberately cannot emit a restore
            // packet while the connection is not ready.
            ShieldHelperRuntime.cancelPendingSequences();
            return;
        }
        ShieldSequenceController.beforePlayerTick(player);
    }

    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/AbstractClientPlayer;tick()V", shift = At.Shift.AFTER))
    private void shieldhelper$runPreMovementActions(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        ShieldHelperRuntime.beforePlayerMovement(player);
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
