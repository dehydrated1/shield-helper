package com.example.shieldhelper.mixin;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LocalPlayer.class)
public interface LocalPlayerPacketStateAccessor {
    @Accessor("yRotLast")
    float shieldhelper$getLastSentYaw();

    @Accessor("xRotLast")
    float shieldhelper$getLastSentPitch();
}
