package com.example.shieldhelper.config;

import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ShieldHelperConfigTest {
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
        config.swapDelayMillis = 52;
        config.firstAttackDelayMillis = 3;
        config.stunningMinDelayMillis = 2;
        config.stunningMaxDelayMillis = 249;
        config.stunWebDelayMillis = 251;
        config.switchBackDelayMillis = -1;

        config.clamp();

        assertEquals(50, config.swapDelayMillis);
        assertEquals(5, config.firstAttackDelayMillis);
        assertEquals(0, config.stunningMinDelayMillis);
        assertEquals(250, config.stunningMaxDelayMillis);
        assertEquals(250, config.stunWebDelayMillis);
        assertEquals(0, config.switchBackDelayMillis);
    }

    @Test
    void normalModeEnforcesOneTickBetweenAutomatedInteractionSteps() {
        ShieldHelperConfig config = new ShieldHelperConfig();
        config.blatantMode = false;
        config.firstAttackDelayMillis = 0;
        config.stunningMinDelayMillis = 0;
        config.stunningMaxDelayMillis = 0;
        config.stunWebDelayMillis = 0;
        config.switchBackDelayMillis = 0;

        config.clamp();

        assertEquals(ShieldHelperConfig.MIN_LEGIT_STEP_DELAY_MILLIS, config.firstAttackDelayMillis);
        assertEquals(ShieldHelperConfig.MIN_LEGIT_STEP_DELAY_MILLIS, config.stunningMinDelayMillis);
        assertEquals(ShieldHelperConfig.MIN_LEGIT_STEP_DELAY_MILLIS, config.stunningMaxDelayMillis);
        assertEquals(ShieldHelperConfig.MIN_LEGIT_STEP_DELAY_MILLIS, config.stunWebDelayMillis);
        assertEquals(ShieldHelperConfig.MIN_LEGIT_STEP_DELAY_MILLIS, config.switchBackDelayMillis);
    }
}
