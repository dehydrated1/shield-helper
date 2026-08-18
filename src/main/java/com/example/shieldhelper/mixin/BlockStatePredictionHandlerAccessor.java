package com.example.shieldhelper.mixin;

import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockStatePredictionHandler.class)
public interface BlockStatePredictionHandlerAccessor {
    @Accessor("currentSequenceNr")
    int shieldhelper$getCurrentSequenceNumber();

    @Accessor("currentSequenceNr")
    void shieldhelper$setCurrentSequenceNumber(int sequence);
}
