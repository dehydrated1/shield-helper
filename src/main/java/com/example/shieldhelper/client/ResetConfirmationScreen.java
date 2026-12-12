package com.example.shieldhelper.client;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;

@Environment(EnvType.CLIENT)
final class ResetConfirmationScreen extends ConfirmScreen {
    private static final int CONFIRM_DELAY_TICKS = 20;
    private int remainingDelayTicks;

    ResetConfirmationScreen(BooleanConsumer callback) {
        super(callback,
                Component.translatable("shield-helper.config.reset.title"),
                Component.translatable("shield-helper.config.reset.warning"),
                Component.translatable("shield-helper.config.reset.confirm"),
                Component.translatable("gui.cancel"));
    }

    @Override
    protected void init() {
        super.init();
        this.remainingDelayTicks = CONFIRM_DELAY_TICKS;
        this.yesButton.active = false;
    }

    @Override
    protected void setInitialFocus() {
        setInitialFocus(this.noButton);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.remainingDelayTicks > 0 && --this.remainingDelayTicks == 0) {
            this.yesButton.active = true;
        }
    }
}
