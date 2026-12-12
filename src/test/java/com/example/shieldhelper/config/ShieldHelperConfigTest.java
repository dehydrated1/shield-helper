package com.example.shieldhelper.config;

import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.Test;

import java.io.StringReader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ShieldHelperConfigTest {
    @Test
    void manualHitPriorityDefaultsOnAndResetRestoresIt() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        assertTrue(config.prioritizeManualHits);

        config.prioritizeManualHits = false;
        config.reset();
        assertTrue(config.prioritizeManualHits);
    }

    @Test
    void missingManualHitPriorityReceivesDefaultWithoutChangingExistingDelays() {
        ShieldHelperConfig config = ShieldHelperConfig.deserialize(new StringReader("""
                {"configVersion": 31, "firstAttackMinDelayMillis": 15, "firstAttackMaxDelayMillis": 35}
                """));
        config.migrate();
        config.clamp();

        assertTrue(config.prioritizeManualHits);
        assertEquals(15, config.firstAttackMinDelayMillis);
        assertEquals(35, config.firstAttackMaxDelayMillis);
    }

    @Test
    void serializedManualHitPriorityPreservesExplicitChoices() {
        for (boolean enabled : new boolean[]{false, true}) {
            ShieldHelperConfig config = ShieldHelperConfig.deserialize(new StringReader("""
                    {"configVersion": 31, "prioritizeManualHits": %s}
                    """.formatted(enabled)));
            config.migrate();
            config.clamp();
            assertEquals(enabled, config.prioritizeManualHits);
        }
    }

    @Test
    void sneakOnDisableDefaultsToSmartForNewExistingAndResetConfigs() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        assertEquals(ShieldHelperConfig.SNEAK_DISABLE_SMART, config.sneakOnDisableMode);

        ShieldHelperConfig existing = ShieldHelperConfig.deserialize(new StringReader("""
                {"configVersion": 31, "stunning": true}
                """));
        existing.migrate();
        existing.clamp();
        assertEquals(ShieldHelperConfig.SNEAK_DISABLE_SMART, existing.sneakOnDisableMode);

        config.sneakOnDisableMode = ShieldHelperConfig.SNEAK_DISABLE_OFF;
        config.reset();
        assertEquals(ShieldHelperConfig.SNEAK_DISABLE_SMART, config.sneakOnDisableMode);
    }

    @Test
    void serializedSneakChoiceSurvivesMigrationAndDoesNotRequireDoubleClick() {
        for (String mode : new String[]{ShieldHelperConfig.SNEAK_DISABLE_OFF,
                ShieldHelperConfig.SNEAK_DISABLE_SMART, ShieldHelperConfig.SNEAK_DISABLE_ALWAYS}) {
            ShieldHelperConfig config = ShieldHelperConfig.deserialize(new StringReader("""
                    {"configVersion": 31, "sneakOnDisableMode": "%s", "stunning": false}
                    """.formatted(mode)));
            config.migrate();
            config.clamp();

            assertEquals(mode, config.sneakOnDisableMode);
            assertFalse(config.stunning);
            assertEquals(31, config.configVersion);
        }
    }

    @Test
    void legacySneakBooleanPreservesExplicitChoicesWhenModeIsAbsent() {
        for (boolean enabled : new boolean[]{false, true}) {
            ShieldHelperConfig config = ShieldHelperConfig.deserialize(new StringReader("""
                    {"configVersion": 31, "sneakOnDisable": %s}
                    """.formatted(enabled)));
            config.migrate();
            config.clamp();

            assertEquals(enabled ? ShieldHelperConfig.SNEAK_DISABLE_ALWAYS
                    : ShieldHelperConfig.SNEAK_DISABLE_OFF, config.sneakOnDisableMode);
        }

        ShieldHelperConfig explicitMode = ShieldHelperConfig.deserialize(new StringReader("""
                {"configVersion": 31, "sneakOnDisableMode": "smart", "sneakOnDisable": false}
                """));
        explicitMode.clamp();
        assertEquals(ShieldHelperConfig.SNEAK_DISABLE_SMART, explicitMode.sneakOnDisableMode);
    }

    @Test
    void sneakModeCyclesOffSmartAlwaysAndNormalizesMalformedValues() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.sneakOnDisableMode = ShieldHelperConfig.SNEAK_DISABLE_OFF;
        config.cycleSneakOnDisableMode();
        assertEquals(ShieldHelperConfig.SNEAK_DISABLE_SMART, config.sneakOnDisableMode);
        config.cycleSneakOnDisableMode();
        assertEquals(ShieldHelperConfig.SNEAK_DISABLE_ALWAYS, config.sneakOnDisableMode);
        config.cycleSneakOnDisableMode();
        assertEquals(ShieldHelperConfig.SNEAK_DISABLE_OFF, config.sneakOnDisableMode);

        for (String value : new String[]{"invalid", null}) {
            config.sneakOnDisableMode = value;
            config.clamp();
            assertEquals(ShieldHelperConfig.SNEAK_DISABLE_SMART, config.sneakOnDisableMode);
        }
    }

    @Test
    void missingSerializedVersionRunsTheMigrationLadder() {
        ShieldHelperConfig config = ShieldHelperConfig.deserialize(new StringReader("""
                {
                  "stunning": true,
                  "stunWeb": true,
                  "doubleStunWeb": true,
                  "swapDelayMillis": 25
                }
                """));

        assertEquals(0, config.configVersion);
        config.migrate();

        assertEquals(31, config.configVersion);
        assertFalse(config.stunWeb);
        assertFalse(config.doubleStunWeb);
        assertEquals(25, config.swapMinDelayMillis);
        assertEquals(25, config.swapMaxDelayMillis);
    }

    @Test
    void explicitSerializedVersionIsPreservedBeforeMigration() {
        ShieldHelperConfig config = ShieldHelperConfig.deserialize(new StringReader("""
                {"configVersion": 30, "postWebBlock": true}
                """));

        assertEquals(30, config.configVersion);
        config.migrate();

        assertEquals(31, config.configVersion);
        assertFalse(config.postWebBlock);
    }

    @Test
    void disableDistanceAdjustsByTenthsAndClamps() {
        ShieldHelperConfig config = new ShieldHelperConfig();

        config.disableDistanceBlocks = 3.0D;
        config.adjustDisableDistanceTenths(1);
        assertEquals(3.1D, config.disableDistanceBlocks);

        config.adjustDisableDistanceTenths(-20);
        assertEquals(ShieldHelperConfig.MIN_DISABLE_DISTANCE_BLOCKS, config.disableDistanceBlocks);

        config.adjustDisableDistanceTenths(30);
        assertEquals(ShieldHelperConfig.MAX_DISABLE_DISTANCE_BLOCKS, config.disableDistanceBlocks);
    }

    @Test
    void trustedServersMatchPortsExactly() {
        ShieldHelperConfig config = new ShieldHelperConfig();

        config.toggleTrustedServer("Example.com:25565");

        assertTrue(config.isTrustedServer("example.com:25565"));
        assertFalse(config.isTrustedServer("example.com:25566"));
        assertFalse(config.isTrustedServer("example.com"));
    }

    @Test
    void trustedServersAreNormalizedAndDeduplicated() {
        ShieldHelperConfig config = new ShieldHelperConfig();

        config.toggleTrustedServer(" Example.COM:25565 ");
        config.toggleTrustedServer("example.com:25565");

        assertFalse(config.isTrustedServer("example.com:25565"));
        assertEquals(0, config.trustedServers.size());
    }

    @Test
    void toggleKeyUsesCanonicalNameAndRejectsUnsupportedCodes() {
        ShieldHelperConfig config = new ShieldHelperConfig();

        assertTrue(config.setToggleKey(InputConstants.KEY_A));
        assertEquals(InputConstants.KEY_A, config.toggleKeyCode);
        assertEquals("key.keyboard.a", config.toggleKeyName);

        assertFalse(config.setToggleKey(-1));
        assertEquals(InputConstants.KEY_A, config.toggleKeyCode);
        assertEquals("key.keyboard.a", config.toggleKeyName);

        assertFalse(config.setToggleKey(200));
        assertEquals(InputConstants.KEY_A, config.toggleKeyCode);
    }

    @Test
    void clampRepairsMalformedOrMismatchedToggleKeyData() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.toggleKeyCode = InputConstants.KEY_B;
        config.toggleKeyName = "not-a-key";

        config.clamp();

        assertEquals(InputConstants.KEY_B, config.toggleKeyCode);
        assertEquals("key.keyboard.b", config.toggleKeyName);

        config.toggleKeyCode = Integer.MAX_VALUE;
        config.toggleKeyName = "key.keyboard.c";
        config.clamp();

        assertEquals(ShieldHelperConfig.DEFAULT_TOGGLE_KEY_CODE, config.toggleKeyCode);
        assertEquals(ShieldHelperConfig.DEFAULT_TOGGLE_KEY_NAME, config.toggleKeyName);

        config.toggleKeyCode = 100;
        config.clamp();
        assertEquals(ShieldHelperConfig.DEFAULT_TOGGLE_KEY_CODE, config.toggleKeyCode);
    }

    @Test
    void delayValuesAreClampedAndQuantizedToUiSteps() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.blatantMode = true;
        config.swapMinDelayMillis = 52;
        config.swapMaxDelayMillis = 104;
        config.firstAttackMinDelayMillis = 3;
        config.firstAttackMaxDelayMillis = 249;
        config.stunningMinDelayMillis = 2;
        config.stunningMaxDelayMillis = 249;
        config.stunWebMinDelayMillis = 101;
        config.stunWebMaxDelayMillis = 251;
        config.secondWebMinDelayMillis = 2;
        config.secondWebMaxDelayMillis = 249;
        config.switchBackMinDelayMillis = -1;
        config.switchBackMaxDelayMillis = 52;

        config.clamp();

        assertEquals(50, config.swapMinDelayMillis);
        assertEquals(105, config.swapMaxDelayMillis);
        assertEquals(5, config.firstAttackMinDelayMillis);
        assertEquals(250, config.firstAttackMaxDelayMillis);
        assertEquals(0, config.stunningMinDelayMillis);
        assertEquals(ShieldHelperConfig.MAX_STUN_DOUBLE_CLICK_DELAY_MILLIS,
                config.stunningMaxDelayMillis);
        assertEquals(100, config.stunWebMinDelayMillis);
        assertEquals(250, config.stunWebMaxDelayMillis);
        assertEquals(0, config.secondWebMinDelayMillis);
        assertEquals(250, config.secondWebMaxDelayMillis);
        assertEquals(0, config.switchBackMinDelayMillis);
        assertEquals(50, config.switchBackMaxDelayMillis);
    }

    @Test
    void normalModeKeepsEveryDelaySliderFree() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.blatantMode = false;
        config.swapMinDelayMillis = 0;
        config.swapMaxDelayMillis = 0;
        config.firstAttackMinDelayMillis = 0;
        config.firstAttackMaxDelayMillis = 0;
        config.stunningMinDelayMillis = 0;
        config.stunningMaxDelayMillis = 0;
        config.stunWebMinDelayMillis = 0;
        config.stunWebMaxDelayMillis = 0;
        config.secondWebMinDelayMillis = 0;
        config.secondWebMaxDelayMillis = 0;
        config.switchBackMinDelayMillis = 0;
        config.switchBackMaxDelayMillis = 0;

        config.clamp();

        assertEquals(0, config.swapMinDelayMillis);
        assertEquals(0, config.swapMaxDelayMillis);
        assertEquals(0, config.firstAttackMinDelayMillis);
        assertEquals(0, config.firstAttackMaxDelayMillis);
        assertEquals(0, config.stunningMinDelayMillis);
        assertEquals(0, config.stunningMaxDelayMillis);
        assertEquals(0, config.stunWebMinDelayMillis);
        assertEquals(0, config.stunWebMaxDelayMillis);
        assertEquals(0, config.secondWebMinDelayMillis);
        assertEquals(0, config.secondWebMaxDelayMillis);
        assertEquals(0, config.switchBackMinDelayMillis);
        assertEquals(0, config.switchBackMaxDelayMillis);
    }

    @Test
    void malformedDelayRangesCollapseAtTheirMinimum() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.swapMinDelayMillis = 150;
        config.swapMaxDelayMillis = 25;
        config.stunWebMinDelayMillis = 200;
        config.stunWebMaxDelayMillis = 50;

        config.clamp();

        assertEquals(150, config.swapMinDelayMillis);
        assertEquals(150, config.swapMaxDelayMillis);
        assertEquals(200, config.stunWebMinDelayMillis);
        assertEquals(200, config.stunWebMaxDelayMillis);
    }

    @Test
    void stunDoubleClickRangeCannotExceedFiftyMilliseconds() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.stunningMinDelayMillis = 75;
        config.stunningMaxDelayMillis = 250;

        config.clamp();

        assertEquals(50, config.stunningMinDelayMillis);
        assertEquals(50, config.stunningMaxDelayMillis);
    }

    @Test
    void doubleWebDependsOnStunWebAndKeepsItsDelayFree() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.stunning = true;
        config.stunWeb = true;
        config.doubleStunWebMode = ShieldHelperConfig.DOUBLE_WEB_SMART;
        config.secondWebMinDelayMillis = 2;
        config.secondWebMaxDelayMillis = 249;

        config.clamp();

        assertTrue(config.isSmartDoubleWeb());
        assertTrue(config.doubleStunWeb);
        assertEquals(0, config.secondWebMinDelayMillis);
        assertEquals(250, config.secondWebMaxDelayMillis);

        config.stunWeb = false;
        config.clamp();

        assertEquals(ShieldHelperConfig.DOUBLE_WEB_OFF, config.doubleStunWebMode);
        assertFalse(config.doubleStunWeb);
    }

    @Test
    void postWebBlockIsOptInAndDependsOnDoubleWeb() {
        ShieldHelperConfig config = new ShieldHelperConfig();

        assertFalse(config.postWebBlock);
        assertFalse(config.isPostWebBlockEnabled());

        config.stunning = true;
        config.stunWeb = true;
        config.doubleStunWebMode = ShieldHelperConfig.DOUBLE_WEB_SMART;
        config.postWebBlock = true;
        config.clamp();

        assertTrue(config.postWebBlock);
        assertTrue(config.isPostWebBlockEnabled());

        config.doubleStunWebMode = ShieldHelperConfig.DOUBLE_WEB_ALWAYS;
        config.clamp();
        assertTrue(config.isPostWebBlockEnabled());

        config.doubleStunWebMode = ShieldHelperConfig.DOUBLE_WEB_OFF;
        config.clamp();

        assertFalse(config.postWebBlock);
        assertFalse(config.isPostWebBlockEnabled());

        config.postWebBlock = true;
        config.reset();
        assertFalse(config.postWebBlock);
    }

    @Test
    void versionTwentySixMigratesEnabledDoubleWebToSmart() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.configVersion = 26;
        config.doubleStunWeb = true;
        config.secondWebDelayMillis = 175;
        config.minimumWebReserve = 16;

        config.migrate();

        assertEquals(31, config.configVersion);
        assertEquals(ShieldHelperConfig.DOUBLE_WEB_SMART, config.doubleStunWebMode);
        assertTrue(config.doubleStunWeb);
        assertEquals(175, config.secondWebMinDelayMillis);
        assertEquals(175, config.secondWebMaxDelayMillis);
        assertEquals(2, config.minimumWebReserve);
        assertEquals(ShieldHelperConfig.PING_COMPENSATION_OFF, config.pingCompensationMode);
    }

    @Test
    void doubleWebModeCyclesOffSmartAlwaysAndBackOff() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.stunning = true;
        config.stunWeb = true;

        config.cycleDoubleWebMode();
        assertEquals(ShieldHelperConfig.DOUBLE_WEB_SMART, config.doubleStunWebMode);
        assertTrue(config.doubleStunWeb);

        config.cycleDoubleWebMode();
        assertEquals(ShieldHelperConfig.DOUBLE_WEB_ALWAYS, config.doubleStunWebMode);
        assertTrue(config.doubleStunWeb);

        config.cycleDoubleWebMode();
        assertEquals(ShieldHelperConfig.DOUBLE_WEB_OFF, config.doubleStunWebMode);
        assertFalse(config.doubleStunWeb);
    }

    @Test
    void invalidDoubleWebModeAndReserveAreClamped() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.stunning = true;
        config.stunWeb = true;
        config.doubleStunWebMode = "invalid";
        config.postWebBlock = true;
        config.minimumWebReserve = 17;

        config.clamp();

        assertEquals(ShieldHelperConfig.DOUBLE_WEB_OFF, config.doubleStunWebMode);
        assertFalse(config.doubleStunWeb);
        assertFalse(config.postWebBlock);
        assertEquals(ShieldHelperConfig.MAXIMUM_WEB_RESERVE, config.minimumWebReserve);

        config.minimumWebReserve = -1;
        config.clamp();
        assertEquals(0, config.minimumWebReserve);
    }

    @Test
    void superBlatantModeForcesStunningAndIsExclusiveWithBlatantMode() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.stunning = false;
        config.blatantMode = true;

        config.cycleSuperBlatantMode();

        assertTrue(config.superBlatantMode);
        assertTrue(config.stunning);
        assertFalse(config.blatantMode);

        config.cycleBlatantMode();

        assertTrue(config.blatantMode);
        assertFalse(config.superBlatantMode);

        config.superBlatantMode = true;
        config.blatantMode = true;
        config.stunning = false;
        config.stunWeb = true;
        config.doubleStunWebMode = ShieldHelperConfig.DOUBLE_WEB_SMART;
        config.clamp();

        assertTrue(config.superBlatantMode);
        assertFalse(config.blatantMode);
        assertTrue(config.stunning);
        assertTrue(config.stunWeb);
        assertEquals(ShieldHelperConfig.DOUBLE_WEB_SMART, config.doubleStunWebMode);
        assertTrue(config.doubleStunWeb);

        config.reset();
        assertFalse(config.superBlatantMode);
        assertFalse(config.doubleStunWeb);
        assertEquals(ShieldHelperConfig.DOUBLE_WEB_OFF, config.doubleStunWebMode);
        assertEquals(2, config.minimumWebReserve);
        assertEquals(0, config.secondWebMinDelayMillis);
        assertEquals(0, config.secondWebMaxDelayMillis);
    }

    @Test
    void newAndResetConfigsDefaultToDisabledPingCompensation() {
        ShieldHelperConfig config = new ShieldHelperConfig();

        assertEquals(ShieldHelperConfig.PING_COMPENSATION_OFF, config.pingCompensationMode);
        assertEquals(ShieldHelperConfig.DEFAULT_MANUAL_PING_MILLIS, config.manualPingMillis);
        assertEquals(ShieldHelperConfig.DEFAULT_PREDICTION_LEAD_CAP_TICKS, config.predictionLeadCapTicks);

        config.pingCompensationMode = ShieldHelperConfig.PING_COMPENSATION_MANUAL;
        config.manualPingMillis = ShieldHelperConfig.MAX_MANUAL_PING_MILLIS;
        config.predictionLeadCapTicks = ShieldHelperConfig.MAX_PREDICTION_LEAD_CAP_TICKS;
        config.reset();

        assertEquals(ShieldHelperConfig.PING_COMPENSATION_OFF, config.pingCompensationMode);
        assertEquals(ShieldHelperConfig.DEFAULT_MANUAL_PING_MILLIS, config.manualPingMillis);
        assertEquals(ShieldHelperConfig.DEFAULT_PREDICTION_LEAD_CAP_TICKS, config.predictionLeadCapTicks);
    }

    @Test
    void versionTwentySevenMigrationPreservesOldLatencyBehavior() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.configVersion = 27;
        config.pingCompensationMode = ShieldHelperConfig.PING_COMPENSATION_MANUAL;
        config.manualPingMillis = 400;
        config.predictionLeadCapTicks = 6;

        config.migrate();

        assertEquals(31, config.configVersion);
        assertEquals(ShieldHelperConfig.PING_COMPENSATION_OFF, config.pingCompensationMode);
        assertEquals(ShieldHelperConfig.DEFAULT_MANUAL_PING_MILLIS, config.manualPingMillis);
        assertEquals(ShieldHelperConfig.DEFAULT_PREDICTION_LEAD_CAP_TICKS, config.predictionLeadCapTicks);
    }

    @Test
    void versionTwentyEightMigratesEachFixedDelayToAClosedRange() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.configVersion = 28;
        config.swapDelayMillis = 15;
        config.firstAttackDelayMillis = 65;
        config.stunningMinDelayMillis = 35;
        config.stunningMaxDelayMillis = 90;
        config.stunWebDelayMillis = 115;
        config.secondWebDelayMillis = 25;
        config.switchBackDelayMillis = 70;

        config.migrate();

        assertEquals(31, config.configVersion);
        assertEquals(15, config.swapMinDelayMillis);
        assertEquals(15, config.swapMaxDelayMillis);
        assertEquals(65, config.firstAttackMinDelayMillis);
        assertEquals(65, config.firstAttackMaxDelayMillis);
        assertEquals(35, config.stunningMinDelayMillis);
        assertEquals(90, config.stunningMaxDelayMillis);
        assertEquals(115, config.stunWebMinDelayMillis);
        assertEquals(115, config.stunWebMaxDelayMillis);
        assertEquals(25, config.secondWebMinDelayMillis);
        assertEquals(25, config.secondWebMaxDelayMillis);
        assertEquals(70, config.switchBackMinDelayMillis);
        assertEquals(70, config.switchBackMaxDelayMillis);
    }

    @Test
    void versionTwentyNineMigrationDisablesAutomaticAndManualPingCompensation() {
        for (String oldMode : new String[]{
                ShieldHelperConfig.PING_COMPENSATION_AUTO,
                ShieldHelperConfig.PING_COMPENSATION_MANUAL
        }) {
            ShieldHelperConfig config = new ShieldHelperConfig();
            config.configVersion = 29;
            config.pingCompensationMode = oldMode;
            config.manualPingMillis = 400;
            config.predictionLeadCapTicks = 6;

            config.migrate();

            assertEquals(31, config.configVersion);
            assertEquals(ShieldHelperConfig.PING_COMPENSATION_OFF, config.pingCompensationMode);
            assertEquals(400, config.manualPingMillis);
            assertEquals(6, config.predictionLeadCapTicks);
        }
    }

    @Test
    void versionThirtyPreservesExplicitPingCompensationOptIn() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.configVersion = 30;
        config.pingCompensationMode = ShieldHelperConfig.PING_COMPENSATION_MANUAL;

        config.migrate();

        assertEquals(31, config.configVersion);
        assertEquals(ShieldHelperConfig.PING_COMPENSATION_MANUAL, config.pingCompensationMode);
    }

    @Test
    void versionThirtyMigrationDisablesPostWebBlockUntilExplicitlyEnabled() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.configVersion = 30;
        config.stunning = true;
        config.stunWeb = true;
        config.doubleStunWebMode = ShieldHelperConfig.DOUBLE_WEB_SMART;
        config.postWebBlock = true;

        config.migrate();

        assertEquals(31, config.configVersion);
        assertFalse(config.postWebBlock);
    }

    @Test
    void currentVersionPreservesAnExplicitPostWebBlockChoice() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.configVersion = 31;
        config.stunning = true;
        config.stunWeb = true;
        config.doubleStunWebMode = ShieldHelperConfig.DOUBLE_WEB_ALWAYS;
        config.postWebBlock = true;

        config.migrate();

        assertEquals(31, config.configVersion);
        assertTrue(config.postWebBlock);
        assertTrue(config.isPostWebBlockEnabled());
    }

    @Test
    void rangeMidpointsRemainAvailableToOlderConfigVersions() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.swapMinDelayMillis = 20;
        config.swapMaxDelayMillis = 80;
        config.firstAttackMinDelayMillis = 40;
        config.firstAttackMaxDelayMillis = 70;
        config.stunWebMinDelayMillis = 80;
        config.stunWebMaxDelayMillis = 140;
        config.secondWebMinDelayMillis = 10;
        config.secondWebMaxDelayMillis = 30;
        config.switchBackMinDelayMillis = 30;
        config.switchBackMaxDelayMillis = 90;

        config.clamp();

        assertEquals(50, config.swapDelayMillis);
        assertEquals(55, config.firstAttackDelayMillis);
        assertEquals(110, config.stunWebDelayMillis);
        assertEquals(20, config.secondWebDelayMillis);
        assertEquals(60, config.switchBackDelayMillis);
    }

    @Test
    void pingCompensationCyclesOffAutoManualAndBackOff() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.pingCompensationMode = ShieldHelperConfig.PING_COMPENSATION_OFF;

        config.cyclePingCompensationMode();
        assertEquals(ShieldHelperConfig.PING_COMPENSATION_AUTO, config.pingCompensationMode);
        assertTrue(config.isPingCompensationEnabled());
        assertFalse(config.isManualPingCompensation());

        config.cyclePingCompensationMode();
        assertEquals(ShieldHelperConfig.PING_COMPENSATION_MANUAL, config.pingCompensationMode);
        assertTrue(config.isManualPingCompensation());

        config.cyclePingCompensationMode();
        assertEquals(ShieldHelperConfig.PING_COMPENSATION_OFF, config.pingCompensationMode);
        assertFalse(config.isPingCompensationEnabled());
    }

    @Test
    void pingSettingsAreValidatedQuantizedAndBounded() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.pingCompensationMode = "invalid";
        config.manualPingMillis = 64;
        config.predictionLeadCapTicks = 99;

        config.clamp();

        assertEquals(ShieldHelperConfig.PING_COMPENSATION_OFF, config.pingCompensationMode);
        assertEquals(75, config.manualPingMillis);
        assertEquals(ShieldHelperConfig.MAX_PREDICTION_LEAD_CAP_TICKS, config.predictionLeadCapTicks);

        config.manualPingMillis = Integer.MAX_VALUE;
        config.predictionLeadCapTicks = Integer.MIN_VALUE;
        config.clamp();

        assertEquals(ShieldHelperConfig.MAX_MANUAL_PING_MILLIS, config.manualPingMillis);
        assertEquals(ShieldHelperConfig.MIN_PREDICTION_LEAD_CAP_TICKS, config.predictionLeadCapTicks);
    }

    @Test
    void effectiveCompensationPingUsesSelectedModeAndSafeBounds() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.pingCompensationMode = ShieldHelperConfig.PING_COMPENSATION_OFF;
        assertEquals(0, config.compensationPingMillis(275));

        config.pingCompensationMode = ShieldHelperConfig.PING_COMPENSATION_AUTO;
        assertEquals(0, config.compensationPingMillis(-1));
        assertEquals(275, config.compensationPingMillis(275));
        assertEquals(ShieldHelperConfig.MAX_MANUAL_PING_MILLIS, config.compensationPingMillis(900));

        config.pingCompensationMode = ShieldHelperConfig.PING_COMPENSATION_MANUAL;
        config.manualPingMillis = 289;
        assertEquals(300, config.compensationPingMillis(20));
        config.manualPingMillis = Integer.MAX_VALUE;
        assertEquals(ShieldHelperConfig.MAX_MANUAL_PING_MILLIS, config.compensationPingMillis(20));
    }
}
