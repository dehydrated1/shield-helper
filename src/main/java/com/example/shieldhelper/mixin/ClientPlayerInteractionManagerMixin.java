package com.example.shieldhelper.mixin;

import com.example.shieldhelper.client.ShieldSequenceController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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
