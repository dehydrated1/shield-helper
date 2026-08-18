package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.ShieldSequenceController;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes the client's exact outbound packet stream. */
@Mixin(Connection.class)
public abstract class ClientConnectionOutboundMixin {
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;"
            + "Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("TAIL"))
    private void shieldhelper$captureOutboundState(Packet<?> packet,
                                                    ChannelFutureListener listener,
                                                    boolean flush,
                                                    CallbackInfo ci) {
        ShieldSequenceController.onOutboundPacket((Connection) (Object) this, packet);
    }
}
