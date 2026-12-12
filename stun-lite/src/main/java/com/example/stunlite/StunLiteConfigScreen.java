package com.example.stunlite;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.ControlsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** A single small page; runtime ownership changes remain in the tick dispatcher. */
public final class StunLiteConfigScreen extends Screen {
    private static final int CONTROL_WIDTH = 240;
    private static final int CONTROL_HEIGHT = 20;
    private static final int ROW_SPACING = 24;
    private static final int SPLIT_BUTTON_GAP = 4;
    private static final int MAX_SWAP_BACK_DELAY_TICKS = StunLiteConfig.MAX_SWAP_BACK_DELAY_TICKS;
    private static final int MAX_SECOND_HIT_DELAY_MILLIS = StunLiteConfig.MAX_SECOND_HIT_DELAY_MILLIS;

    private final Screen parent;
    private final StunLiteConfig config;
    private Button enabledButton;
    private Button doubleClickButton;
    private Button notificationsButton;
    private Button debugSecondHitButton;
    private TimingSlider timingSlider;
    private boolean saveFailed;

    public StunLiteConfigScreen(Screen parent) {
        super(Component.translatable("stun-lite.config.title"));
        this.parent = parent;
        this.config = StunLiteConfig.get();
    }

    @Override
    protected void init() {
        int controlWidth = Math.min(CONTROL_WIDTH, Math.max(120, this.width - 32));
        int x = (this.width - controlWidth) / 2;
        int y = controlsTopForHeight(this.height);

        this.enabledButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
            StunLiteControls.requestEnabled(!StunLiteControls.isEnabled());
            updateLabels();
        }).bounds(x, y, controlWidth, CONTROL_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("stun-lite.config.enabled.tooltip")))
                .build());

        this.doubleClickButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
            this.config.doubleClick = !this.config.doubleClick;
            this.saveFailed = !StunLiteConfig.save();
            updateLabels();
        }).bounds(x, y + ROW_SPACING, controlWidth, CONTROL_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("stun-lite.config.double_click.tooltip")))
                .build());

        int halfWidth = (controlWidth - SPLIT_BUTTON_GAP) / 2;
        this.notificationsButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
            this.config.statusNotifications = !this.config.statusNotifications;
            this.saveFailed = !StunLiteConfig.save();
            updateLabels();
        }).bounds(x, y + ROW_SPACING * 2, halfWidth, CONTROL_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("stun-lite.config.notifications.tooltip")))
                .build());

        this.debugSecondHitButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
            this.config.debugSecondHit = !this.config.debugSecondHit;
            this.saveFailed = !StunLiteConfig.save();
            updateLabels();
        }).bounds(x + halfWidth + SPLIT_BUTTON_GAP, y + ROW_SPACING * 2,
                controlWidth - halfWidth - SPLIT_BUTTON_GAP, CONTROL_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("stun-lite.config.debug_second_hit.tooltip")))
                .build());

        this.timingSlider = addRenderableWidget(new TimingSlider(x, y + ROW_SPACING * 3,
                controlWidth, this.config, () -> this.saveFailed = !StunLiteConfig.save()));

        addRenderableWidget(Button.builder(Component.translatable("stun-lite.config.keybinds"), button -> {
            if (this.minecraft != null) {
                this.minecraft.setScreen(new ControlsScreen(this, this.minecraft.options));
            }
        }).bounds(x, y + ROW_SPACING * 4, controlWidth, CONTROL_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("stun-lite.config.keybinds.tooltip")))
                .build());

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(x, this.height - 28, controlWidth, CONTROL_HEIGHT).build());
        updateLabels();
    }

    @Override
    public void tick() {
        // The enable request is applied safely at Minecraft.tick HEAD, not from
        // a GUI callback. Reflect the resulting state without rebuilding focus.
        this.saveFailed = !StunLiteConfig.lastSaveSucceeded();
        updateLabels();
    }

    private void updateLabels() {
        if (this.enabledButton == null) {
            return;
        }
        this.enabledButton.setMessage(Component.translatable("stun-lite.config.enabled",
                stateText(StunLiteControls.isEnabled())));
        this.enabledButton.active = StunLiteControls.isAvailable();
        this.doubleClickButton.setMessage(Component.translatable("stun-lite.config.double_click",
                stateText(this.config.doubleClick)));
        this.notificationsButton.setMessage(Component.translatable("stun-lite.config.notifications",
                stateText(this.config.statusNotifications)));
        this.debugSecondHitButton.setMessage(Component.translatable("stun-lite.config.debug_second_hit",
                stateText(this.config.debugSecondHit)));
        this.timingSlider.refreshMode();
    }

    private static Component stateText(boolean enabled) {
        return Component.translatable(enabled ? "options.on" : "options.off");
    }

    static int controlsTopForHeight(int height) {
        return Math.max(60, height / 2 - 60);
    }

    static int swapBackTicksFromSlider(double value) {
        if (!Double.isFinite(value)) {
            return 0;
        }
        return (int) Math.round(Math.clamp(value, 0.0D, 1.0D) * MAX_SWAP_BACK_DELAY_TICKS);
    }

    static double swapBackSliderFromTicks(int ticks) {
        return Math.clamp(ticks, 0, MAX_SWAP_BACK_DELAY_TICKS) / (double) MAX_SWAP_BACK_DELAY_TICKS;
    }

    static int secondHitMillisFromSlider(double value) {
        if (!Double.isFinite(value)) {
            return 0;
        }
        return (int) Math.round(Math.clamp(value, 0.0D, 1.0D) * MAX_SECOND_HIT_DELAY_MILLIS);
    }

    static double secondHitSliderFromMillis(int millis) {
        return Math.clamp(millis, 0, MAX_SECOND_HIT_DELAY_MILLIS) / (double) MAX_SECOND_HIT_DELAY_MILLIS;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY,
                                   float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        int y = controlsTopForHeight(this.height);
        extractor.centeredText(this.font, this.title, this.width / 2, y - 46, 0xFFFFFF);
        int statusY = y - 28;
        for (var line : this.font.split(StunLiteControls.statusText(), Math.max(120, this.width - 24))) {
            extractor.centeredText(this.font, line, this.width / 2, statusY, 0xB0B0B0);
            statusY += this.font.lineHeight;
        }
        if (this.config.debugSecondHit && !this.saveFailed) {
            var lines = StunDebugHud.footer(StunDebugStatus.snapshot());
            for (int i = 0; i < lines.size(); i++) {
                extractor.centeredText(this.font,
                        this.font.plainSubstrByWidth(lines.get(i), Math.max(1, this.width - 24)),
                        this.width / 2, y + ROW_SPACING * 5 + 2 + i * 12, 0xFFFFFFFF);
            }
            return;
        }
        extractor.centeredText(this.font, Component.translatable(this.saveFailed
                        ? "stun-lite.config.save_failed"
                        : this.config.doubleClick
                                ? "stun-lite.config.timing" : "stun-lite.config.swap_back_timing"),
                this.width / 2, y + ROW_SPACING * 5 + 2, this.saveFailed ? 0xFF7777 : 0xB0B0B0);
        extractor.centeredText(this.font, Component.translatable("stun-lite.config.toggle_key",
                        StunLiteControls.toggleKeyDisplayName()),
                this.width / 2, y + ROW_SPACING * 5 + 14, 0xB0B0B0);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    private static final class TimingSlider extends AbstractSliderButton {
        private final StunLiteConfig config;
        private final Runnable save;
        private boolean doubleClickMode;

        private TimingSlider(int x, int y, int width, StunLiteConfig config, Runnable save) {
            super(x, y, width, CONTROL_HEIGHT, Component.empty(), 0.0D);
            this.config = config;
            this.save = save;
            this.doubleClickMode = !config.doubleClick;
            refreshMode();
        }

        private void refreshMode() {
            if (this.doubleClickMode == this.config.doubleClick) {
                return;
            }
            // Keep the same focused widget and preserve the other mode's saved choice.
            this.doubleClickMode = this.config.doubleClick;
            this.value = this.doubleClickMode
                    ? secondHitSliderFromMillis(this.config.secondHitDelayMillis)
                    : swapBackSliderFromTicks(this.config.swapBackDelayTicks);
            setTooltip(Tooltip.create(Component.translatable(this.doubleClickMode
                    ? "stun-lite.config.second_hit_delay.tooltip" : "stun-lite.config.swap_back_delay.tooltip")));
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            if (this.doubleClickMode) {
                setMessage(Component.translatable("stun-lite.config.second_hit_delay",
                        secondHitMillisFromSlider(this.value)));
                return;
            }
            int ticks = swapBackTicksFromSlider(this.value);
            setMessage(ticks == 0
                    ? Component.translatable("stun-lite.config.swap_back_delay.fastest")
                    : Component.translatable(ticks == 1
                            ? "stun-lite.config.swap_back_delay.one_tick"
                            : "stun-lite.config.swap_back_delay", ticks, ticks * 50));
        }

        @Override
        protected void applyValue() {
            setDelay(this.doubleClickMode ? secondHitMillisFromSlider(this.value)
                    : swapBackTicksFromSlider(this.value));
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (this.canChangeValue && (event.isLeft() || event.isRight())) {
                int current = this.doubleClickMode ? this.config.secondHitDelayMillis : this.config.swapBackDelayTicks;
                setDelay(current + (event.isLeft() ? -1 : 1));
                return true;
            }
            return super.keyPressed(event);
        }

        private void setDelay(int delay) {
            if (this.doubleClickMode) {
                int next = Math.clamp(delay, 0, MAX_SECOND_HIT_DELAY_MILLIS);
                this.value = secondHitSliderFromMillis(next);
                if (this.config.secondHitDelayMillis != next) {
                    this.config.secondHitDelayMillis = next;
                    this.save.run();
                }
            } else {
                int next = Math.clamp(delay, 0, MAX_SWAP_BACK_DELAY_TICKS);
                this.value = swapBackSliderFromTicks(next);
                if (this.config.swapBackDelayTicks != next) {
                    this.config.swapBackDelayTicks = next;
                    this.save.run();
                }
            }
            updateMessage();
        }
    }
}
