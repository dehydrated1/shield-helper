package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.ShieldSequenceController;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerMixin {
    @Inject(method = "send", at = @At("TAIL"))
    private void shieldhelper$captureOutboundState(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof ServerboundMovePlayerPacket movementPacket) {
            ShieldSequenceController.onOutboundMovement(movementPacket);
        }
        if (packet instanceof ServerboundUseItemOnPacket useItemOnPacket) {
            ShieldSequenceController.onOutboundUseItemOn(useItemOnPacket.getSequence());
        }
    }
}
