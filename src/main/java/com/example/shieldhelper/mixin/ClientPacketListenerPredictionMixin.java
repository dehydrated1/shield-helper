package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.ShieldSequenceController;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerPredictionMixin {
    @Inject(method = "handleBlockChangedAck", at = @At("TAIL"))
    private void shieldhelper$capturePlacementAcknowledgement(
            ClientboundBlockChangedAckPacket packet,
            CallbackInfo ci
    ) {
        ShieldSequenceController.onBlockChangedAck(packet.sequence());
    }
}
