package com.example.shieldhelper.client;

import com.example.shieldhelper.config.ShieldHelperConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.ControlsScreen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

@Environment(EnvType.CLIENT)
public final class ShieldHelperConfigScreen extends Screen {

    private static final int PAGE_GENERAL = 0;
    private static final int PAGE_CONTROLS = 1;
    private static final int PAGE_DELAYS = 2;
    private static final int PAGE_LATENCY = 3;
    private static final int CONTROL_WIDTH = 220;
    // Keep the full-width controls readable; tabYForHeight makes room for all nine General rows
    // at the 240px minimum GUI-scaled height without overlapping Done/Reset.
    private static final int CONTROL_HEIGHT = 18;
    private static final int CONTROL_SPACING = 18;
    private static final int MAX_OPTION_ROWS = 9;

    private final Screen parent;
    private final ShieldHelperConfig config;

    private int page = PAGE_GENERAL;

    private Button generalPageButton;
    private Button controlsPageButton;
    private Button delaysPageButton;
    private Button latencyPageButton;

    private Button enabledButton;
    private Button prioritizeManualHitsButton;
    private Button hotkeyToggleButton;
    private Button statusNotificationsButton;
    private Button toggleKeyButton;
    private Button disableDistanceMinusButton;
    private Button disableDistanceValueButton;
    private Button disableDistancePlusButton;
    private Button safetyStatusButton;
    private Button trustedServerButton;

    private Button switchBackButton;
    private Button sneakOnDisableButton;
    private Button stunningButton;
    private Button stunWebButton;
    private Button doubleStunWebButton;
    private Button postWebBlockButton;
    private Button cooldownRequirementButton;
    private Button attackStrengthButton;
    private Button triggerCooldownButton;
    private Button blatantModeButton;
    private Button superBlatantModeButton;
    private Button missPercentageButton;
    private Button pingCompensationButton;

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
        clearFocus();
        setDragging(false);
        clearWidgets();
        clearWidgetReferences();

        int x = (this.width - CONTROL_WIDTH) / 2;
        int tabY = tabYForHeight(this.height);
        int tabWidth = (CONTROL_WIDTH - 18) / 4;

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

        latencyPageButton = addRenderableWidget(Button.builder(latencyPageText(), button -> {
            page = PAGE_LATENCY;
            buildWidgets();
        }).bounds(x + (tabWidth + 6) * 3, tabY, tabWidth, CONTROL_HEIGHT).build());

        int y = tabY + CONTROL_SPACING + 4;
        if (page == PAGE_LATENCY) {
            addLatencyControls(x, y);
        } else if (page == PAGE_DELAYS) {
            addDelayControls(x, y);
        } else if (page == PAGE_CONTROLS) {
            addControlControls(x, y);
        } else {
            addGeneralControls(x, y);
        }

        int bottomY = this.height - 28;
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> this.onClose())
                .bounds(x, bottomY, CONTROL_WIDTH / 2 - 2, CONTROL_HEIGHT).build());

        addRenderableWidget(Button.builder(Component.translatable("shield-helper.config.reset"),
                button -> openResetConfirmation())
                .bounds(x + CONTROL_WIDTH / 2 + 2, bottomY, CONTROL_WIDTH / 2 - 2, CONTROL_HEIGHT).build());
    }

    private void openResetConfirmation() {
        if (this.minecraft == null) {
            return;
        }
        this.minecraft.setScreen(new ResetConfirmationScreen(confirmed -> {
            if (confirmed) {
                this.config.reset();
                ShieldHelperConfig.save();
                // Reset the live vanilla binding as well as the stored code.
                ShieldHelperRuntime.applyToggleKeyFromConfig(this.minecraft);
            }
            this.minecraft.setScreen(this);
            buildWidgets();
        }));
    }

    private void clearWidgetReferences() {
        generalPageButton = null;
        controlsPageButton = null;
        delaysPageButton = null;
        latencyPageButton = null;
        enabledButton = null;
        prioritizeManualHitsButton = null;
        hotkeyToggleButton = null;
        statusNotificationsButton = null;
        toggleKeyButton = null;
        disableDistanceMinusButton = null;
        disableDistanceValueButton = null;
        disableDistancePlusButton = null;
        safetyStatusButton = null;
        trustedServerButton = null;
        switchBackButton = null;
        sneakOnDisableButton = null;
        stunningButton = null;
        stunWebButton = null;
        doubleStunWebButton = null;
        postWebBlockButton = null;
        cooldownRequirementButton = null;
        attackStrengthButton = null;
        triggerCooldownButton = null;
        blatantModeButton = null;
        superBlatantModeButton = null;
        missPercentageButton = null;
        pingCompensationButton = null;
    }

    private void addGeneralControls(int x, int y) {
        int offset = 0;

        switchBackButton = addRenderableWidget(Button.builder(switchBackText(), button -> {
            config.switchBackAfterAttack = !config.switchBackAfterAttack;
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        offset++;

        sneakOnDisableButton = addRenderableWidget(Button.builder(sneakOnDisableText(), button -> {
            config.cycleSneakOnDisableMode();
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("shield-helper.config.sneak_on_disable.tooltip")))
                .build());
        offset++;

        stunningButton = addRenderableWidget(Button.builder(stunningText(), button -> {
            config.stunning = !config.stunning;
            if (!config.stunning) {
                config.stunWeb = false;
            }
            ShieldHelperConfig.save();
            buildWidgets();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
        stunningButton.active = stunningButtonActive(config.superBlatantMode);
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

        prioritizeManualHitsButton = addRenderableWidget(Button.builder(prioritizeManualHitsText(), button -> {
            config.prioritizeManualHits = !config.prioritizeManualHits;
            ShieldHelperConfig.save();
            updateButtonLabels();
        }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("shield-helper.config.prioritize_manual_hits.tooltip")))
                .build());
        offset++;

        superBlatantModeButton = addRenderableWidget(Button.builder(superBlatantModeText(), button -> {
            config.cycleSuperBlatantMode();
            ShieldHelperConfig.save();
            buildWidgets();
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
        addDelayRangeControls(x, y,
                "shield-helper.config.swap_delay.min", "shield-helper.config.swap_delay.max",
                () -> config.swapMinDelayMillis, value -> config.swapMinDelayMillis = value,
                () -> config.swapMaxDelayMillis, value -> config.swapMaxDelayMillis = value);

        addDelayRangeControls(x, y + CONTROL_SPACING,
                "shield-helper.config.first_attack_delay.min", "shield-helper.config.first_attack_delay.max",
                () -> config.firstAttackMinDelayMillis, value -> config.firstAttackMinDelayMillis = value,
                () -> config.firstAttackMaxDelayMillis, value -> config.firstAttackMaxDelayMillis = value);

        addDelayRangeControls(
                x,
                y + CONTROL_SPACING * 2,
                ShieldHelperConfig.MAX_STUN_DOUBLE_CLICK_DELAY_MILLIS,
                "shield-helper.config.stunning_delay.min", "shield-helper.config.stunning_delay.max",
                () -> config.stunningMinDelayMillis, value -> config.stunningMinDelayMillis = value,
                () -> config.stunningMaxDelayMillis, value -> config.stunningMaxDelayMillis = value);

        DelaySliderButton[] stunWebDelaySliders = addDelayRangeControls(x, y + CONTROL_SPACING * 3,
                "shield-helper.config.stun_web_delay.min", "shield-helper.config.stun_web_delay.max",
                () -> config.stunWebMinDelayMillis, value -> config.stunWebMinDelayMillis = value,
                () -> config.stunWebMaxDelayMillis, value -> config.stunWebMaxDelayMillis = value);
        setDelayRangeActive(stunWebDelaySliders, config.stunning && config.stunWeb);

        int offset = 4;
        if (config.stunning && config.stunWeb) {
            doubleStunWebButton = addRenderableWidget(Button.builder(doubleStunWebText(), button -> {
                config.cycleDoubleWebMode();
                ShieldHelperConfig.save();
                buildWidgets();
            }).bounds(x, y + CONTROL_SPACING * offset, CONTROL_WIDTH, CONTROL_HEIGHT).build());
            offset++;

            DelaySliderButton[] secondWebDelaySliders = addDelayRangeControls(
                    x, y + CONTROL_SPACING * offset,
                    "shield-helper.config.second_web_delay.min", "shield-helper.config.second_web_delay.max",
                    () -> config.secondWebMinDelayMillis, value -> config.secondWebMinDelayMillis = value,
                    () -> config.secondWebMaxDelayMillis, value -> config.secondWebMaxDelayMillis = value);
            setDelayRangeActive(secondWebDelaySliders, config.isDoubleStunWebEnabled());
            offset++;

            int splitGap = 4;
            int splitWidth = (CONTROL_WIDTH - splitGap) / 2;
            int rowY = y + CONTROL_SPACING * offset;
            WebReserveSliderButton webReserveSlider = addRenderableWidget(
                    new WebReserveSliderButton(x, rowY, splitWidth)
            );
            webReserveSlider.active = config.isSmartDoubleWeb();

            postWebBlockButton = addRenderableWidget(Button.builder(postWebBlockText(), button -> {
                config.postWebBlock = !config.postWebBlock;
                ShieldHelperConfig.save();
                updateButtonLabels();
            }).bounds(x + splitWidth + splitGap, rowY, splitWidth, CONTROL_HEIGHT).build());
            postWebBlockButton.active = config.isDoubleStunWebEnabled();
            offset++;
        }

        addDelayRangeControls(x, y + CONTROL_SPACING * offset,
                "shield-helper.config.switch_back_delay.min", "shield-helper.config.switch_back_delay.max",
                () -> config.switchBackMinDelayMillis, value -> config.switchBackMinDelayMillis = value,
                () -> config.switchBackMaxDelayMillis, value -> config.switchBackMaxDelayMillis = value);
    }

    private DelaySliderButton[] addDelayRangeControls(int x, int y, String minTranslationKey,
                                                       String maxTranslationKey, IntSupplier minGetter,
                                                       IntConsumer minSetter, IntSupplier maxGetter,
                                                       IntConsumer maxSetter) {
        return addDelayRangeControls(
                x, y, ShieldHelperConfig.MAX_DELAY_MILLIS,
                minTranslationKey, maxTranslationKey,
                minGetter, minSetter, maxGetter, maxSetter
        );
    }

    private DelaySliderButton[] addDelayRangeControls(int x, int y, int maximumDelayMillis,
                                                       String minTranslationKey,
                                                       String maxTranslationKey,
                                                       IntSupplier minGetter,
                                                       IntConsumer minSetter,
                                                       IntSupplier maxGetter,
                                                       IntConsumer maxSetter) {
        int splitGap = 4;
        int splitWidth = (CONTROL_WIDTH - splitGap) / 2;
        DelaySliderButton[] sliders = new DelaySliderButton[2];
        sliders[0] = addRenderableWidget(new DelaySliderButton(
                x, y, splitWidth, maximumDelayMillis, minTranslationKey, minGetter, value -> {
            minSetter.accept(value);
            if (maxGetter.getAsInt() < value) {
                maxSetter.accept(value);
                if (sliders[1] != null) {
                    sliders[1].syncFromGetter();
                }
            }
        }));
        sliders[1] = addRenderableWidget(new DelaySliderButton(
                x + splitWidth + splitGap, y, splitWidth, maximumDelayMillis,
                maxTranslationKey, maxGetter, value -> {
            maxSetter.accept(value);
            if (minGetter.getAsInt() > value) {
                minSetter.accept(value);
                sliders[0].syncFromGetter();
            }
        }));
        return sliders;
    }

    private static void setDelayRangeActive(DelaySliderButton[] sliders, boolean active) {
        sliders[0].active = active;
        sliders[1].active = active;
    }

    private void addLatencyControls(int x, int y) {
        pingCompensationButton = addRenderableWidget(Button.builder(pingCompensationText(), button -> {
            config.cyclePingCompensationMode();
            ShieldHelperConfig.save();
            buildWidgets();
        }).bounds(x, y, CONTROL_WIDTH, CONTROL_HEIGHT).build());

        BoundedIntSliderButton manualPingSlider = addRenderableWidget(new BoundedIntSliderButton(
                x,
                y + CONTROL_SPACING,
                "shield-helper.config.manual_ping",
                ShieldHelperConfig.MIN_MANUAL_PING_MILLIS,
                ShieldHelperConfig.MAX_MANUAL_PING_MILLIS,
                ShieldHelperConfig.MANUAL_PING_STEP_MILLIS,
                () -> config.manualPingMillis,
                value -> config.manualPingMillis = value
        ));
        manualPingSlider.active = config.isManualPingCompensation();

        BoundedIntSliderButton predictionLeadCapSlider = addRenderableWidget(new BoundedIntSliderButton(
                x,
                y + CONTROL_SPACING * 2,
                "shield-helper.config.prediction_lead_cap",
                ShieldHelperConfig.MIN_PREDICTION_LEAD_CAP_TICKS,
                ShieldHelperConfig.MAX_PREDICTION_LEAD_CAP_TICKS,
                1,
                () -> config.predictionLeadCapTicks,
                value -> config.predictionLeadCapTicks = value
        ));
        predictionLeadCapSlider.active = config.isPingCompensationEnabled();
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
        if (latencyPageButton != null) {
            latencyPageButton.setMessage(latencyPageText());
        }
        if (enabledButton != null) {
            enabledButton.setMessage(enabledText());
        }
        if (prioritizeManualHitsButton != null) {
            prioritizeManualHitsButton.setMessage(prioritizeManualHitsText());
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
        if (sneakOnDisableButton != null) {
            sneakOnDisableButton.setMessage(sneakOnDisableText());
        }
        if (stunningButton != null) {
            stunningButton.setMessage(stunningText());
            stunningButton.active = stunningButtonActive(config.superBlatantMode);
        }
        if (stunWebButton != null) {
            stunWebButton.setMessage(stunWebText());
        }
        if (doubleStunWebButton != null) {
            doubleStunWebButton.setMessage(doubleStunWebText());
        }
        if (postWebBlockButton != null) {
            postWebBlockButton.setMessage(postWebBlockText());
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
        if (superBlatantModeButton != null) {
            superBlatantModeButton.setMessage(superBlatantModeText());
        }
        if (missPercentageButton != null) {
            missPercentageButton.setMessage(missPercentageText());
        }
        if (pingCompensationButton != null) {
            pingCompensationButton.setMessage(pingCompensationText());
        }
    }

    private Component generalPageText() {
        return pageText(PAGE_GENERAL, "shield-helper.config.page.general");
    }

    static boolean stunningButtonActive(boolean superBlatantMode) {
        return !superBlatantMode;
    }

    private Component controlsPageText() {
        return pageText(PAGE_CONTROLS, "shield-helper.config.page.controls");
    }

    private Component delaysPageText() {
        return pageText(PAGE_DELAYS, "shield-helper.config.page.delays");
    }

    private Component latencyPageText() {
        return pageText(PAGE_LATENCY, "shield-helper.config.page.latency");
    }

    private Component pageText(int targetPage, String translationKey) {
        return Component.translatable(page == targetPage ? translationKey + ".selected" : translationKey);
    }

    private Component enabledText() {
        return Component.translatable("shield-helper.config.macro", stateText(config.enabled));
    }

    private Component prioritizeManualHitsText() {
        return Component.translatable("shield-helper.config.prioritize_manual_hits", stateText(config.prioritizeManualHits));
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

    private Component sneakOnDisableText() {
        return Component.translatable("shield-helper.config.sneak_on_disable",
                Component.translatable("shield-helper.config.sneak_on_disable." + config.sneakOnDisableMode));
    }

    private Component stunningText() {
        return Component.translatable("shield-helper.config.stunning", stateText(config.stunning));
    }

    private Component stunWebText() {
        return Component.translatable("shield-helper.config.stun_web", stateText(config.stunWeb));
    }

    private Component doubleStunWebText() {
        return Component.translatable(
                "shield-helper.config.double_stun_web_mode",
                Component.translatable(
                        "shield-helper.config.double_stun_web_mode." + config.doubleStunWebMode
                )
        );
    }

    private Component postWebBlockText() {
        return Component.translatable(
                "shield-helper.config.post_web_block",
                stateText(config.postWebBlock)
        );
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

    private Component superBlatantModeText() {
        return Component.translatable(
                "shield-helper.config.super_blatant_mode",
                stateText(config.superBlatantMode)
        );
    }

    private Component missPercentageText() {
        return Component.translatable("shield-helper.config.miss_percentage", Component.literal(config.missPercentage + "%"));
    }

    private Component pingCompensationText() {
        Component mode = Component.translatable(
                "shield-helper.config.ping_compensation." + config.pingCompensationMode
        );
        if (ShieldHelperConfig.PING_COMPENSATION_AUTO.equals(config.pingCompensationMode)
                && this.minecraft != null) {
            LatencyCompensation.Snapshot latency = LatencyCompensation.snapshot(this.minecraft);
            if (latency.available()) {
                LatencyCompensation.Profile profile = LatencyCompensation.profile(
                        config.compensationPingMillis(latency.pingMillis()),
                        latency.jitterMillis(),
                        config.predictionLeadCapTicks
                );
                mode = Component.translatable(
                        "shield-helper.config.ping_compensation.auto_live",
                        latency.pingMillis(),
                        latency.jitterMillis(),
                        profile.leadTicks()
                );
            }
        }
        return Component.translatable(
                "shield-helper.config.ping_compensation",
                mode
        );
    }

    private static Component stateText(boolean enabled) {
        return Component.translatable(enabled ? "gui.yes" : "gui.no");
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }

    @Override
    public void removed() {
        // Minecraft invokes removed() for every replacement path and shutdown;
        // slider edits therefore persist once here without writes during drag.
        ShieldHelperConfig.save();
        super.removed();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        boolean handled = super.mouseClicked(event, doubleClick);
        clearDetachedFocus();
        return handled;
    }

    private void clearDetachedFocus() {
        if (detachedFocus(children(), getFocused())) {
            clearFocus();
            setDragging(false);
        }
    }

    static boolean detachedFocus(List<?> children, Object focused) {
        return focused != null && !children.contains(focused);
    }

    static int tabYForHeight(int screenHeight) {
        int bottomY = screenHeight - 28;
        int optionHeight = MAX_OPTION_ROWS * CONTROL_SPACING;
        return Math.min(40, bottomY - 4 - optionHeight - CONTROL_SPACING - 4);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        // 26.1 replaced the immediate-mode GuiGraphics render pass with a render-state extractor.
        // The screen background is drawn by extractRenderStateWithTooltipAndSubtitles, so this only
        // needs to add the title on top of the widgets that super extracts.
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        extractor.centeredText(this.font, this.title, this.width / 2,
                tabYForHeight(this.height) - 20, 0xFFFFFF);
    }

    private static final class DelaySliderButton extends AbstractSliderButton {
        private final String translationKey;
        private final int maximumDelayMillis;
        private final IntSupplier getter;
        private final IntConsumer setter;

        private DelaySliderButton(int x, int y, String translationKey, IntSupplier getter, IntConsumer setter) {
            this(x, y, CONTROL_WIDTH, ShieldHelperConfig.MAX_DELAY_MILLIS,
                    translationKey, getter, setter);
        }

        private DelaySliderButton(int x, int y, int width, int maximumDelayMillis,
                                  String translationKey,
                                  IntSupplier getter, IntConsumer setter) {
            super(x, y, width, CONTROL_HEIGHT, Component.empty(),
                    valueToSlider(getter.getAsInt(), maximumDelayMillis));
            this.translationKey = translationKey;
            this.maximumDelayMillis = maximumDelayMillis;
            this.getter = getter;
            this.setter = setter;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.translatable(
                    translationKey,
                    sliderToValue(this.value, this.maximumDelayMillis)
            ));
        }

        @Override
        protected void applyValue() {
            setter.accept(sliderToValue(this.value, this.maximumDelayMillis));
            ShieldHelperConfig.get().normalize();
            syncFromGetter();
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (this.canChangeValue && (event.isLeft() || event.isRight())) {
                int direction = event.isLeft() ? -1 : 1;
                int nextValue = Math.max(0, Math.min(this.maximumDelayMillis,
                        getter.getAsInt() + direction * ShieldHelperConfig.DELAY_STEP_MILLIS));
                setter.accept(nextValue);
                ShieldHelperConfig.get().normalize();
                syncFromGetter();
                return true;
            }

            return super.keyPressed(event);
        }

        private void syncFromGetter() {
            this.value = valueToSlider(getter.getAsInt(), this.maximumDelayMillis);
            updateMessage();
        }

        private static int sliderToValue(double value, int maximumDelayMillis) {
            int steps = (int) Math.round(value * maximumDelayMillis
                    / ShieldHelperConfig.DELAY_STEP_MILLIS);
            return Math.min(maximumDelayMillis,
                    steps * ShieldHelperConfig.DELAY_STEP_MILLIS);
        }

        private static double valueToSlider(int valueMillis, int maximumDelayMillis) {
            if (valueMillis <= 0) {
                return 0.0D;
            }

            return Math.min(valueMillis, maximumDelayMillis)
                    / (double) maximumDelayMillis;
        }
    }

    private static final class BoundedIntSliderButton extends AbstractSliderButton {
        private final String translationKey;
        private final int minimum;
        private final int maximum;
        private final int step;
        private final IntSupplier getter;
        private final IntConsumer setter;

        private BoundedIntSliderButton(int x, int y, String translationKey,
                                       int minimum, int maximum, int step,
                                       IntSupplier getter, IntConsumer setter) {
            super(
                    x,
                    y,
                    CONTROL_WIDTH,
                    CONTROL_HEIGHT,
                    Component.empty(),
                    valueToSlider(getter.getAsInt(), minimum, maximum)
            );
            this.translationKey = translationKey;
            this.minimum = minimum;
            this.maximum = maximum;
            this.step = step;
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
                setter.accept(Math.max(minimum, Math.min(maximum, getter.getAsInt() + direction * step)));
                ShieldHelperConfig.get().normalize();
                syncFromGetter();
                return true;
            }

            return super.keyPressed(event);
        }

        private void syncFromGetter() {
            this.value = valueToSlider(getter.getAsInt(), minimum, maximum);
            updateMessage();
        }

        private int sliderToValue(double value) {
            int stepCount = (int) Math.round(value * (maximum - minimum) / step);
            return Math.max(minimum, Math.min(maximum, minimum + stepCount * step));
        }

        private static double valueToSlider(int value, int minimum, int maximum) {
            int clamped = Math.max(minimum, Math.min(value, maximum));
            return (clamped - minimum) / (double) (maximum - minimum);
        }
    }

    private static final class WebReserveSliderButton extends AbstractSliderButton {
        private WebReserveSliderButton(int x, int y, int width) {
            super(
                    x,
                    y,
                    width,
                    CONTROL_HEIGHT,
                    Component.empty(),
                    valueToSlider(ShieldHelperConfig.get().minimumWebReserve)
            );
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.translatable(
                    "shield-helper.config.minimum_web_reserve",
                    sliderToValue(this.value)
            ));
        }

        @Override
        protected void applyValue() {
            ShieldHelperConfig config = ShieldHelperConfig.get();
            config.minimumWebReserve = sliderToValue(this.value);
            config.normalize();
            syncFromConfig();
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (this.canChangeValue && (event.isLeft() || event.isRight())) {
                int direction = event.isLeft() ? -1 : 1;
                ShieldHelperConfig config = ShieldHelperConfig.get();
                config.minimumWebReserve = Math.max(
                        0,
                        Math.min(
                                ShieldHelperConfig.MAXIMUM_WEB_RESERVE,
                                config.minimumWebReserve + direction
                        )
                );
                config.normalize();
                syncFromConfig();
                return true;
            }
            return super.keyPressed(event);
        }

        private void syncFromConfig() {
            this.value = valueToSlider(ShieldHelperConfig.get().minimumWebReserve);
            updateMessage();
        }

        private static int sliderToValue(double value) {
            return Math.max(
                    0,
                    Math.min(
                            ShieldHelperConfig.MAXIMUM_WEB_RESERVE,
                            (int) Math.round(value * ShieldHelperConfig.MAXIMUM_WEB_RESERVE)
                    )
            );
        }

        private static double valueToSlider(int reserve) {
            return Math.max(0, Math.min(reserve, ShieldHelperConfig.MAXIMUM_WEB_RESERVE))
                    / (double) ShieldHelperConfig.MAXIMUM_WEB_RESERVE;
        }
    }
}
