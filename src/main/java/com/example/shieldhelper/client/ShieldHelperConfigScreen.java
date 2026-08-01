package com.example.shieldhelper.client;

import com.example.shieldhelper.config.ShieldHelperConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.ControlsScreen;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

@Environment(EnvType.CLIENT)
public final class ShieldHelperConfigScreen extends Screen {

    private static final int PAGE_GENERAL = 0;
    private static final int PAGE_CONTROLS = 1;
    private static final int PAGE_DELAYS = 2;
    private static final int CONTROL_WIDTH = 220;
    // Rows are 18px (not 20) so the General page's maximum of 8 option rows plus the tab row and
    // the Done/Reset row all fit above the 240px minimum GUI-scaled height without overlapping.
    private static final int CONTROL_HEIGHT = 18;
    private static final int CONTROL_SPACING = 18;

    private final Screen parent;
    private final ShieldHelperConfig config;

    private int page = PAGE_GENERAL;

    private Button generalPageButton;
    private Button controlsPageButton;
    private Button delaysPageButton;

    private Button enabledButton;
    private Button hotkeyToggleButton;
    private Button statusNotificationsButton;
    private Button toggleKeyButton;
    private Button disableDistanceMinusButton;
    private Button disableDistanceValueButton;
    private Button disableDistancePlusButton;
    private Button safetyStatusButton;
    private Button trustedServerButton;

    private Button switchBackButton;
    private Button stunningButton;
    private Button stunWebButton;
    private Button cooldownRequirementButton;
    private Button attackStrengthButton;
    private Button triggerCooldownButton;
    private Button blatantModeButton;
    private Button missPercentageButton;
    private DelaySliderButton stunningMinDelaySlider;
    private DelaySliderButton stunningMaxDelaySlider;

    public ShieldHelperConfigScreen(Screen parent) {
        super(Component.translatable("shield-helper.config.title"));
        this.parent = parent;
        this.config = ShieldHelperConfig.get();
    }

    @Override
    protected void init() {
        buildWidgets();
    }

    private void buildWidgets() {
        clearWidgets();
        clearWidgetReferences();

        int x = (this.width - CONTROL_WIDTH) / 2;
        int tabY = 40;
        int tabWidth = (CONTROL_WIDTH - 12) / 3;

        generalPageButton = addRenderableWidget(Button.builder(generalPageText(), button -> {
            page = PAGE_GENERAL;
            buildWidgets();
        }).bounds(x, tabY, tabWidth, CONTROL_HEIGHT).build());

        controlsPageButton = addRenderableWidget(Button.builder(controlsPageText(), button -> {
            page = PAGE_CONTROLS;
            buildWidgets();
        }).bounds(x + tabWidth + 6, tabY, tabWidth, CONTROL_HEIGHT).build());

        delaysPageButton = addRenderableWidget(Button.builder(delaysPageText(), button -> {
            page = PAGE_DELAYS;
            buildWidgets();
        }).bounds(x + (tabWidth + 6) * 2, tabY, tabWidth, CONTROL_HEIGHT).build());

        int y = tabY + CONTROL_SPACING + 4;
        if (page == PAGE_DELAYS) {
            addDelayControls(x, y);
        } else if (page == PAGE_CONTROLS) {
            addControlControls(x, y);
        } else {
            addGeneralControls(x, y);
        }

        int bottomY = this.height - 28;
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> this.onClose())
                .bounds(x, bottomY, CONTROL_WIDTH / 2 - 2, CONTROL_HEIGHT).build());

        addRenderableWidget(Button.builder(Component.translatable("shield-helper.config.reset"), button -> {
            config.reset();
            ShieldHelperConfig.save();
            buildWidgets();
        }).bounds(x + CONTROL_WIDTH / 2 + 2, bottomY, CONTROL_WIDTH / 2 - 2, CONTROL_HEIGHT).build());
    }

    private void clearWidgetReferences() {
        generalPageButton = null;
        controlsPageButton = null;
        delaysPageButton = null;
        enabledButton = null;
        hotkeyToggleButton = null;
        statusNotificationsButton = null;
        toggleKeyButton = null;
        disableDistanceMinusButton = null;
        disableDistanceValueButton = null;
        disableDistancePlusButton = null;
        safetyStatusButton = null;
        trustedServerButton = null;
        switchBackButton = null;
        stunningButton = null;
        stunWebButton = null;
        cooldownRequirementButton = null;
        attackStrengthButton = null;
        triggerCooldownButton = null;
        blatantModeButton = null;
        missPercentageButton = null;
        stunningMinDelaySlider = null;
        stunningMaxDelaySlider = null;
    }

    private void addGeneralControls(int x, int y) {
        int offset = 0;

        switchBackButton = addRenderableWidget(Button.builder(switchBackText(), button -> {
            config.switchBackAfterAttack = !config.switchBackAfterAttack;
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        stunningButton = addRenderableWidget(Button.builder(stunningText(), button -> {
            config.stunning = !config.stunning;
            if (!config.stunning) {
                config.stunWeb = false;
            }
            ShieldHelperConfig.save();
            buildWidgets();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        if (config.stunning) {
            stunWebButton = addRenderableWidget(Button.builder(stunWebText(), button -> {
                config.stunWeb = !config.stunWeb;
                ShieldHelperConfig.save();
                buildWidgets();
            }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
            offset++;
        }

        cooldownRequirementButton = addRenderableWidget(Button.builder(cooldownRequirementText(), button -> {
            config.requireAttackCooldown = !config.requireAttackCooldown;
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        attackStrengthButton = addRenderableWidget(Button.builder(attackStrengthText(), button -> {
            config.cycleMinimumAttackStrength();
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        triggerCooldownButton = addRenderableWidget(Button.builder(triggerCooldownText(), button -> {
            config.cycleAttackCooldownTicks();
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        blatantModeButton = addRenderableWidget(Button.builder(blatantModeText(), button -> {
            config.cycleBlatantMode();
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        missPercentageButton = addRenderableWidget(Button.builder(missPercentageText(), button -> {
            config.cycleMissPercentage();
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
    }

    private void addControlControls(int x, int y) {
        int offset = 0;

        enabledButton = addRenderableWidget(Button.builder(enabledText(), button -> {
            config.enabled = !config.enabled;
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        hotkeyToggleButton = addRenderableWidget(Button.builder(hotkeyToggleText(), button -> {
            config.hotkeyToggleEnabled = !config.hotkeyToggleEnabled;
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        statusNotificationsButton = addRenderableWidget(Button.builder(statusNotificationsText(), button -> {
            config.statusNotifications = !config.statusNotifications;
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        toggleKeyButton = addRenderableWidget(Button.builder(toggleKeyText(), button -> {
            if (this.minecraft != null) {
                ShieldHelperConfig.save();
                this.minecraft.setScreen(new ControlsScreen(this, this.minecraft.options));
            }
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        disableDistanceMinusButton = addRenderableWidget(Button.builder(Component.literal("-"), button -> {
            config.adjustDisableDistanceTenths(-1);
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, 28, CONTROL_HEIGHT).build());

        disableDistanceValueButton = addRenderableWidget(Button.builder(disableDistanceText(), button -> {
        }).bounds(x + 32, y + CONTROL_SPACING * offset, CONTROL_WIDTH - 64, CONTROL_HEIGHT).build());
        disableDistanceValueButton.active = false;

        disableDistancePlusButton = addRenderableWidget(Button.builder(Component.literal("+"), button -> {
            config.adjustDisableDistanceTenths(1);
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x + CONTROL_WIDTH - 28, y + CONTROL_SPACING * offset, 28, CONTROL_HEIGHT).build());
        updateDisableDistanceButtons();
        offset++;

        safetyStatusButton = addRenderableWidget(Button.builder(safetyStatusText(), button -> {
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        safetyStatusButton.active = false;
        offset++;

        trustedServerButton = addRenderableWidget(Button.builder(trustedServerText(), button -> {
            String address = ShieldHelperSafety.getCurrentServerAddress(this.minecraft);
            if (!address.isEmpty()) {
                config.toggleTrustedServer(address);
                ShieldHelperConfig.save();
                updateButtonLabels();
            }
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        trustedServerButton.active = ShieldHelperSafety.canTrustCurrentServer(this.minecraft);
    }

    private void addDelayControls(int x, int y) {
        addRenderableWidget(new DelaySliderButton(x, y, "shield-helper.config.swap_delay",
                () -> config.swapDelayMillis, value -> config.swapDelayMillis = value));

        addRenderableWidget(new DelaySliderButton(x, y + CONTROL_SPACING, "shield-helper.config.first_attack_delay",
                () -> config.firstAttackDelayMillis, value -> config.firstAttackDelayMillis = value));

        stunningMinDelaySlider = addRenderableWidget(new DelaySliderButton(x, y + CONTROL_SPACING * 2, "shield-helper.config.stunning_min_delay",
                () -> config.stunningMinDelayMillis, value -> {
            config.stunningMinDelayMillis = value;
            if (config.stunningMaxDelayMillis < value) {
                config.stunningMaxDelayMillis = value;
                if (stunningMaxDelaySlider != null) {
                    stunningMaxDelaySlider.syncFromGetter();
                }
            }
        }));

        stunningMaxDelaySlider = addRenderableWidget(new DelaySliderButton(x, y + CONTROL_SPACING * 3, "shield-helper.config.stunning_max_delay",
                () -> config.stunningMaxDelayMillis, value -> {
            config.stunningMaxDelayMillis = value;
            if (config.stunningMinDelayMillis > value) {
                config.stunningMinDelayMillis = value;
                if (stunningMinDelaySlider != null) {
                    stunningMinDelaySlider.syncFromGetter();
                }
            }
        }));

        DelaySliderButton stunWebDelaySlider = addRenderableWidget(new DelaySliderButton(x, y + CONTROL_SPACING * 4,
                "shield-helper.config.stun_web_delay", () -> config.stunWebDelayMillis, value -> config.stunWebDelayMillis = value));
        stunWebDelaySlider.active = config.stunning && config.stunWeb;

        addRenderableWidget(new DelaySliderButton(x, y + CONTROL_SPACING * 5, "shield-helper.config.switch_back_delay",
                () -> config.switchBackDelayMillis, value -> config.switchBackDelayMillis = value));
    }

    private void updateButtonLabels() {
        if (generalPageButton != null) {
            generalPageButton.setMessage(generalPageText());
        }
        if (controlsPageButton != null) {
            controlsPageButton.setMessage(controlsPageText());
        }
        if (delaysPageButton != null) {
            delaysPageButton.setMessage(delaysPageText());
        }
        if (enabledButton != null) {
            enabledButton.setMessage(enabledText());
        }
        if (hotkeyToggleButton != null) {
            hotkeyToggleButton.setMessage(hotkeyToggleText());
        }
        if (statusNotificationsButton != null) {
            statusNotificationsButton.setMessage(statusNotificationsText());
        }
        if (toggleKeyButton != null) {
            toggleKeyButton.setMessage(toggleKeyText());
        }
        if (disableDistanceValueButton != null) {
            disableDistanceValueButton.setMessage(disableDistanceText());
        }
        if (disableDistanceMinusButton != null || disableDistancePlusButton != null) {
            updateDisableDistanceButtons();
        }
        if (safetyStatusButton != null) {
            safetyStatusButton.setMessage(safetyStatusText());
        }
        if (trustedServerButton != null) {
            trustedServerButton.setMessage(trustedServerText());
            trustedServerButton.active = ShieldHelperSafety.canTrustCurrentServer(this.minecraft);
        }
        if (switchBackButton != null) {
            switchBackButton.setMessage(switchBackText());
        }
        if (stunningButton != null) {
            stunningButton.setMessage(stunningText());
        }
        if (stunWebButton != null) {
            stunWebButton.setMessage(stunWebText());
        }
        if (cooldownRequirementButton != null) {
            cooldownRequirementButton.setMessage(cooldownRequirementText());
        }
        if (attackStrengthButton != null) {
            attackStrengthButton.setMessage(attackStrengthText());
        }
        if (triggerCooldownButton != null) {
            triggerCooldownButton.setMessage(triggerCooldownText());
        }
        if (blatantModeButton != null) {
            blatantModeButton.setMessage(blatantModeText());
        }
        if (missPercentageButton != null) {
            missPercentageButton.setMessage(missPercentageText());
        }
    }

    private Component generalPageText() {
        return pageText(PAGE_GENERAL, "shield-helper.config.page.general");
    }

    private Component controlsPageText() {
        return pageText(PAGE_CONTROLS, "shield-helper.config.page.controls");
    }

    private Component delaysPageText() {
        return pageText(PAGE_DELAYS, "shield-helper.config.page.delays");
    }

    private Component pageText(int targetPage, String translationKey) {
        return Component.translatable(page == targetPage ? translationKey + ".selected" : translationKey);
    }

    private Component enabledText() {
        return Component.translatable("shield-helper.config.macro", stateText(config.enabled));
    }

    private Component hotkeyToggleText() {
        return Component.translatable("shield-helper.config.hotkey_toggle", stateText(config.hotkeyToggleEnabled));
    }

    private Component statusNotificationsText() {
        return Component.translatable("shield-helper.config.status_notifications", stateText(config.statusNotifications));
    }

    private Component toggleKeyText() {
        return Component.translatable("shield-helper.config.toggle_key",
                ShieldHelperRuntime.toggleKeyDisplayName());
    }

    private Component disableDistanceText() {
        return Component.translatable("shield-helper.config.disable_distance",
                String.format(Locale.ROOT, "%.1f", config.disableDistanceBlocks));
    }

    private void updateDisableDistanceButtons() {
        if (disableDistanceMinusButton != null) {
            disableDistanceMinusButton.active = config.disableDistanceBlocks > ShieldHelperConfig.MIN_DISABLE_DISTANCE_BLOCKS;
        }
        if (disableDistancePlusButton != null) {
            disableDistancePlusButton.active = config.disableDistanceBlocks < ShieldHelperConfig.MAX_DISABLE_DISTANCE_BLOCKS;
        }
    }

    private Component safetyStatusText() {
        return Component.translatable("shield-helper.config.safety_status", safetyStatusValueText());
    }

    private Component safetyStatusValueText() {
        return Component.translatable(ShieldHelperSafety.isActionAllowed(this.minecraft, config)
                ? "shield-helper.config.safety_status.allowed"
                : "shield-helper.config.safety_status.blocked");
    }

    private Component trustedServerText() {
        return Component.translatable("shield-helper.config.trusted_server", trustedServerValueText());
    }

    private Component trustedServerValueText() {
        if (!ShieldHelperSafety.canTrustCurrentServer(this.minecraft)) {
            return Component.translatable("shield-helper.config.trusted_server.unavailable");
        }

        return stateText(config.isTrustedServer(ShieldHelperSafety.getCurrentServerAddress(this.minecraft)));
    }

    private Component switchBackText() {
        return Component.translatable("shield-helper.config.switch_back", stateText(config.switchBackAfterAttack));
    }

    private Component stunningText() {
        return Component.translatable("shield-helper.config.stunning", stateText(config.stunning));
    }

    private Component stunWebText() {
        return Component.translatable("shield-helper.config.stun_web", stateText(config.stunWeb));
    }

    private Component cooldownRequirementText() {
        return Component.translatable("shield-helper.config.require_cooldown", stateText(config.requireAttackCooldown));
    }

    private Component attackStrengthText() {
        return Component.translatable("shield-helper.config.attack_strength", Component.literal(config.minimumAttackStrengthPercent + "%"));
    }

    private Component triggerCooldownText() {
        return Component.translatable("shield-helper.config.trigger_cooldown", Component.literal(config.attackCooldownTicks + " ticks"));
    }

    private Component blatantModeText() {
        return Component.translatable("shield-helper.config.blatant_mode", stateText(config.blatantMode));
    }

    private Component missPercentageText() {
        return Component.translatable("shield-helper.config.miss_percentage", Component.literal(config.missPercentage + "%"));
    }

    private static Component stateText(boolean enabled) {
        return Component.translatable(enabled ? "gui.yes" : "gui.no");
    }

    @Override
    public void onClose() {
        ShieldHelperConfig.save();
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        // 26.1 replaced the immediate-mode GuiGraphics render pass with a render-state extractor.
        // The screen background is drawn by extractRenderStateWithTooltipAndSubtitles, so this only
        // needs to add the title on top of the widgets that super extracts.
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        extractor.centeredText(this.font, this.title, this.width / 2, 20, 0xFFFFFF);
    }

    private static final class DelaySliderButton extends AbstractSliderButton {
        private final String translationKey;
        private final IntSupplier getter;
        private final IntConsumer setter;

        private DelaySliderButton(int x, int y, String translationKey, IntSupplier getter, IntConsumer setter) {
            super(x, y, CONTROL_WIDTH, CONTROL_HEIGHT, Component.empty(), valueToSlider(getter.getAsInt()));
            this.translationKey = translationKey;
            this.getter = getter;
            this.setter = setter;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.translatable(translationKey, sliderToValue(this.value)));
        }

        @Override
        protected void applyValue() {
            setter.accept(sliderToValue(this.value));
            ShieldHelperConfig.get().normalize();
            syncFromGetter();
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (this.canChangeValue && (event.isLeft() || event.isRight())) {
                int direction = event.isLeft() ? -1 : 1;
                int nextValue = Math.max(0, Math.min(ShieldHelperConfig.MAX_DELAY_MILLIS,
                        getter.getAsInt() + direction * ShieldHelperConfig.DELAY_STEP_MILLIS));
                setter.accept(nextValue);
                ShieldHelperConfig.get().normalize();
                syncFromGetter();
                return true;
            }

            return super.keyPressed(event);
        }

        private void syncFromGetter() {
            this.value = valueToSlider(getter.getAsInt());
            updateMessage();
        }

        private static int sliderToValue(double value) {
            int steps = (int) Math.round(value * ShieldHelperConfig.MAX_DELAY_MILLIS
                    / ShieldHelperConfig.DELAY_STEP_MILLIS);
            return Math.min(ShieldHelperConfig.MAX_DELAY_MILLIS,
                    steps * ShieldHelperConfig.DELAY_STEP_MILLIS);
        }

        private static double valueToSlider(int valueMillis) {
            if (valueMillis <= 0) {
                return 0.0D;
            }

            return Math.min(valueMillis, ShieldHelperConfig.MAX_DELAY_MILLIS)
                    / (double) ShieldHelperConfig.MAX_DELAY_MILLIS;
        }
    }
}
