package com.example.shieldhelper.config;

import com.example.shieldhelper.ShieldHelperMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public final class ShieldHelperConfig {
    public static final String SAFETY_TRUSTED_SERVERS = "trusted_servers";
    public static final String SNEAK_DISABLE_OFF = "off";
    public static final String SNEAK_DISABLE_SMART = "smart";
    public static final String SNEAK_DISABLE_ALWAYS = "always";
    public static final String DOUBLE_WEB_OFF = "off";
    public static final String DOUBLE_WEB_SMART = "smart";
    public static final String DOUBLE_WEB_ALWAYS = "always";
    public static final String PING_COMPENSATION_OFF = "off";
    public static final String PING_COMPENSATION_AUTO = "auto";
    public static final String PING_COMPENSATION_MANUAL = "manual";
    public static final int DEFAULT_TOGGLE_KEY_CODE = 86;
    public static final String DEFAULT_TOGGLE_KEY_NAME = "key.keyboard.v";
    public static final double MIN_DISABLE_DISTANCE_BLOCKS = 2.0D;
    public static final double MAX_DISABLE_DISTANCE_BLOCKS = 5.0D;
    public static final double DEFAULT_DISABLE_DISTANCE_BLOCKS = 3.0D;
    public static final int MAX_DELAY_MILLIS = 250;
    public static final int MAX_STUN_DOUBLE_CLICK_DELAY_MILLIS = 50;
    public static final int DELAY_STEP_MILLIS = 5;
    public static final int MAXIMUM_WEB_RESERVE = 16;
    public static final int MIN_MANUAL_PING_MILLIS = 50;
    public static final int MAX_MANUAL_PING_MILLIS = 500;
    public static final int MANUAL_PING_STEP_MILLIS = 25;
    public static final int DEFAULT_MANUAL_PING_MILLIS = 150;
    public static final int MIN_PREDICTION_LEAD_CAP_TICKS = 1;
    public static final int MAX_PREDICTION_LEAD_CAP_TICKS = 6;
    public static final int DEFAULT_PREDICTION_LEAD_CAP_TICKS = 4;
    private static final int CURRENT_CONFIG_VERSION = 31;
    private static final int DEFAULT_FIRST_ATTACK_DELAY_MILLIS = 50;
    private static final int DEFAULT_STUN_WEB_DELAY_MILLIS = 100;
    private static final int DEFAULT_SECOND_WEB_DELAY_MILLIS = 0;
    private static final int DEFAULT_MINIMUM_WEB_RESERVE = 2;
    private static final int DEFAULT_SWITCH_BACK_DELAY_MILLIS = 50;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static ShieldHelperConfig instance;

    public int configVersion = CURRENT_CONFIG_VERSION;
    public boolean enabled = true;
    public boolean prioritizeManualHits = true;
    public boolean hotkeyToggleEnabled = true;
    public boolean statusNotifications = false;
    public int toggleKeyCode = DEFAULT_TOGGLE_KEY_CODE;
    public String toggleKeyName = DEFAULT_TOGGLE_KEY_NAME;
    public String serverSafetyMode = SAFETY_TRUSTED_SERVERS;
    public List<String> trustedServers = new ArrayList<>();
    public boolean switchBackAfterAttack = true;
    public String sneakOnDisableMode = SNEAK_DISABLE_SMART;
    public boolean stunning = false;
    public boolean stunWeb = false;
    public String doubleStunWebMode = DOUBLE_WEB_OFF;
    // Serialized for compatibility with v26 configs and downgrades.
    public boolean doubleStunWeb = false;
    public boolean postWebBlock = false;
    public boolean requireAttackCooldown = true;
    public int minimumAttackStrengthPercent = 90;
    public int attackCooldownTicks = 8;
    public double disableDistanceBlocks = DEFAULT_DISABLE_DISTANCE_BLOCKS;
    // Legacy single-value fields are retained for v28 migration and downgrade safety.
    public int swapDelayMillis = 0;
    public int firstAttackDelayMillis = DEFAULT_FIRST_ATTACK_DELAY_MILLIS;
    public int swapMinDelayMillis = 0;
    public int swapMaxDelayMillis = 0;
    public int firstAttackMinDelayMillis = DEFAULT_FIRST_ATTACK_DELAY_MILLIS;
    public int firstAttackMaxDelayMillis = DEFAULT_FIRST_ATTACK_DELAY_MILLIS;
    public int stunningMinDelayMillis = 50;
    public int stunningMaxDelayMillis = 50;
    public int stunWebDelayMillis = DEFAULT_STUN_WEB_DELAY_MILLIS;
    public int stunWebMinDelayMillis = DEFAULT_STUN_WEB_DELAY_MILLIS;
    public int stunWebMaxDelayMillis = DEFAULT_STUN_WEB_DELAY_MILLIS;
    public int secondWebDelayMillis = DEFAULT_SECOND_WEB_DELAY_MILLIS;
    public int secondWebMinDelayMillis = DEFAULT_SECOND_WEB_DELAY_MILLIS;
    public int secondWebMaxDelayMillis = DEFAULT_SECOND_WEB_DELAY_MILLIS;
    public int minimumWebReserve = DEFAULT_MINIMUM_WEB_RESERVE;
    public int switchBackDelayMillis = DEFAULT_SWITCH_BACK_DELAY_MILLIS;
    public int switchBackMinDelayMillis = DEFAULT_SWITCH_BACK_DELAY_MILLIS;
    public int switchBackMaxDelayMillis = DEFAULT_SWITCH_BACK_DELAY_MILLIS;
    public boolean blatantMode = false;
    public boolean superBlatantMode = false;
    public int missPercentage = 0;
    public String pingCompensationMode = PING_COMPENSATION_OFF;
    public int manualPingMillis = DEFAULT_MANUAL_PING_MILLIS;
    public int predictionLeadCapTicks = DEFAULT_PREDICTION_LEAD_CAP_TICKS;

    ShieldHelperConfig() {
    }

    public static ShieldHelperConfig get() {
        if (instance == null) {
            load();
        }

        return instance;
    }

    public static void load() {
        Path configPath = configPath();
        ShieldHelperConfig loadedConfig = null;
        if (Files.exists(configPath)) {
            try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
                loadedConfig = deserialize(reader);
            } catch (IOException | RuntimeException exception) {
                ShieldHelperMod.LOGGER.warn("Failed to load Shield Helper config. Using defaults.", exception);
                preserveBrokenConfig(configPath);
            }
        }

        if (loadedConfig == null) {
            loadedConfig = new ShieldHelperConfig();
        }

        instance = loadedConfig;
        instance.migrate();
        instance.clamp();
        save();
    }

    static ShieldHelperConfig deserialize(Reader reader) {
        JsonElement root = JsonParser.parseReader(reader);
        ShieldHelperConfig loadedConfig = GSON.fromJson(root, ShieldHelperConfig.class);
        if (loadedConfig != null && root != null && root.isJsonObject()
                && !root.getAsJsonObject().has("configVersion")) {
            // Gson runs the field initializer when the key is absent, which would
            // otherwise label an unknown/legacy file as current and skip migration.
            loadedConfig.configVersion = 0;
        }
        if (loadedConfig != null && root != null && root.isJsonObject()
                && !root.getAsJsonObject().has("sneakOnDisableMode")) {
            // Preserve an explicit choice from the original boolean setting, while
            // configs that predate the feature receive the Smart default.
            JsonElement legacySneak = root.getAsJsonObject().get("sneakOnDisable");
            if (legacySneak != null && legacySneak.isJsonPrimitive()
                    && legacySneak.getAsJsonPrimitive().isBoolean()) {
                loadedConfig.sneakOnDisableMode = legacySneak.getAsBoolean()
                        ? SNEAK_DISABLE_ALWAYS : SNEAK_DISABLE_OFF;
            }
        }
        return loadedConfig;
    }

    public static void save() {
        ShieldHelperConfig config = getWithoutLoading();
        if (config == null) {
            return;
        }

        config.clamp();

        try {
            AtomicFileWriter.writeUtf8(configPath(), GSON.toJson(config));
        } catch (IOException exception) {
            ShieldHelperMod.LOGGER.warn("Failed to save Shield Helper config.", exception);
        }
    }

    public void reset() {
        configVersion = CURRENT_CONFIG_VERSION;
        enabled = true;
        prioritizeManualHits = true;
        hotkeyToggleEnabled = true;
        statusNotifications = false;
        toggleKeyCode = DEFAULT_TOGGLE_KEY_CODE;
        toggleKeyName = DEFAULT_TOGGLE_KEY_NAME;
        serverSafetyMode = SAFETY_TRUSTED_SERVERS;
        trustedServers = new ArrayList<>();
        switchBackAfterAttack = true;
        sneakOnDisableMode = SNEAK_DISABLE_SMART;
        stunning = false;
        stunWeb = false;
        doubleStunWebMode = DOUBLE_WEB_OFF;
        doubleStunWeb = false;
        postWebBlock = false;
        requireAttackCooldown = true;
        minimumAttackStrengthPercent = 90;
        attackCooldownTicks = 8;
        disableDistanceBlocks = DEFAULT_DISABLE_DISTANCE_BLOCKS;
        swapDelayMillis = 0;
        firstAttackDelayMillis = DEFAULT_FIRST_ATTACK_DELAY_MILLIS;
        swapMinDelayMillis = 0;
        swapMaxDelayMillis = 0;
        firstAttackMinDelayMillis = DEFAULT_FIRST_ATTACK_DELAY_MILLIS;
        firstAttackMaxDelayMillis = DEFAULT_FIRST_ATTACK_DELAY_MILLIS;
        stunningMinDelayMillis = 50;
        stunningMaxDelayMillis = 50;
        stunWebDelayMillis = DEFAULT_STUN_WEB_DELAY_MILLIS;
        stunWebMinDelayMillis = DEFAULT_STUN_WEB_DELAY_MILLIS;
        stunWebMaxDelayMillis = DEFAULT_STUN_WEB_DELAY_MILLIS;
        secondWebDelayMillis = DEFAULT_SECOND_WEB_DELAY_MILLIS;
        secondWebMinDelayMillis = DEFAULT_SECOND_WEB_DELAY_MILLIS;
        secondWebMaxDelayMillis = DEFAULT_SECOND_WEB_DELAY_MILLIS;
        minimumWebReserve = DEFAULT_MINIMUM_WEB_RESERVE;
        switchBackDelayMillis = DEFAULT_SWITCH_BACK_DELAY_MILLIS;
        switchBackMinDelayMillis = DEFAULT_SWITCH_BACK_DELAY_MILLIS;
        switchBackMaxDelayMillis = DEFAULT_SWITCH_BACK_DELAY_MILLIS;
        blatantMode = false;
        superBlatantMode = false;
        missPercentage = 0;
        pingCompensationMode = PING_COMPENSATION_OFF;
        manualPingMillis = DEFAULT_MANUAL_PING_MILLIS;
        predictionLeadCapTicks = DEFAULT_PREDICTION_LEAD_CAP_TICKS;
    }

    public void normalize() {
        clamp();
    }

    public void cycleSneakOnDisableMode() {
        if (SNEAK_DISABLE_SMART.equals(sneakOnDisableMode)) {
            sneakOnDisableMode = SNEAK_DISABLE_ALWAYS;
        } else if (SNEAK_DISABLE_ALWAYS.equals(sneakOnDisableMode)) {
            sneakOnDisableMode = SNEAK_DISABLE_OFF;
        } else {
            sneakOnDisableMode = SNEAK_DISABLE_SMART;
        }
        clamp();
    }

    public void cycleDoubleWebMode() {
        doubleStunWebMode = switch (doubleStunWebMode) {
            case DOUBLE_WEB_OFF -> DOUBLE_WEB_SMART;
            case DOUBLE_WEB_SMART -> DOUBLE_WEB_ALWAYS;
            default -> DOUBLE_WEB_OFF;
        };
        clamp();
    }

    public boolean isDoubleStunWebEnabled() {
        return !DOUBLE_WEB_OFF.equals(doubleStunWebMode);
    }

    public boolean isSmartDoubleWeb() {
        return DOUBLE_WEB_SMART.equals(doubleStunWebMode);
    }

    public boolean isPostWebBlockEnabled() {
        return postWebBlock && stunWeb && isDoubleStunWebEnabled();
    }

    public void cyclePingCompensationMode() {
        pingCompensationMode = switch (pingCompensationMode) {
            case PING_COMPENSATION_OFF -> PING_COMPENSATION_AUTO;
            case PING_COMPENSATION_AUTO -> PING_COMPENSATION_MANUAL;
            default -> PING_COMPENSATION_OFF;
        };
        clamp();
    }

    public boolean isPingCompensationEnabled() {
        return !PING_COMPENSATION_OFF.equals(pingCompensationMode);
    }

    public boolean isManualPingCompensation() {
        return PING_COMPENSATION_MANUAL.equals(pingCompensationMode);
    }

    /**
     * Resolves the round-trip latency used by compensation without allowing a malformed
     * server reading or config file to produce an unbounded prediction horizon.
     */
    public int compensationPingMillis(int measuredPingMillis) {
        if (!isPingCompensationEnabled()) {
            return 0;
        }

        if (isManualPingCompensation()) {
            return clampStepped(
                    manualPingMillis,
                    MIN_MANUAL_PING_MILLIS,
                    MAX_MANUAL_PING_MILLIS,
                    MANUAL_PING_STEP_MILLIS
            );
        }

        return Math.max(0, Math.min(measuredPingMillis, MAX_MANUAL_PING_MILLIS));
    }

    public void cycleBlatantMode() {
        blatantMode = !blatantMode;
        if (blatantMode) {
            superBlatantMode = false;
        }
        clamp();
    }

    public void cycleSuperBlatantMode() {
        superBlatantMode = !superBlatantMode;
        if (superBlatantMode) {
            blatantMode = false;
            stunning = true;
        }
        clamp();
    }

    public void cycleMissPercentage() {
        missPercentage += 5;
        if (missPercentage > 100) {
            missPercentage = 0;
        }

        clamp();
    }

    public void cycleMinimumAttackStrength() {
        minimumAttackStrengthPercent += 5;
        if (minimumAttackStrengthPercent > 100) {
            minimumAttackStrengthPercent = 50;
        }

        clamp();
    }

    public void cycleAttackCooldownTicks() {
        attackCooldownTicks += 1;
        if (attackCooldownTicks > 20) {
            attackCooldownTicks = 0;
        }

        clamp();
    }

    public void adjustDisableDistanceTenths(int tenthsDelta) {
        int distanceTenths = (int) Math.round(disableDistanceBlocks * 10.0D) + tenthsDelta;
        int minTenths = (int) Math.round(MIN_DISABLE_DISTANCE_BLOCKS * 10.0D);
        int maxTenths = (int) Math.round(MAX_DISABLE_DISTANCE_BLOCKS * 10.0D);
        distanceTenths = Math.max(minTenths, Math.min(maxTenths, distanceTenths));

        disableDistanceBlocks = distanceTenths / 10.0D;
        clamp();
    }

    public boolean setToggleKey(int keyCode) {
        if (!isSupportedToggleKey(keyCode)) {
            return false;
        }

        toggleKeyCode = keyCode;
        toggleKeyName = InputConstants.Type.KEYSYM.getOrCreate(keyCode).getName();
        return true;
    }

    public boolean isTrustedServer(String serverAddress) {
        String normalizedAddress = normalizeServerAddress(serverAddress);
        if (normalizedAddress.isEmpty()) {
            return false;
        }

        for (String trustedServer : trustedServers) {
            if (normalizedAddress.equals(normalizeServerAddress(trustedServer))) {
                return true;
            }
        }

        return false;
    }

    public void toggleTrustedServer(String serverAddress) {
        String normalizedAddress = normalizeServerAddress(serverAddress);
        if (normalizedAddress.isEmpty()) {
            return;
        }

        if (isTrustedServer(normalizedAddress)) {
            trustedServers.removeIf(trustedServer -> normalizedAddress.equals(normalizeServerAddress(trustedServer)));
        } else {
            trustedServers.add(normalizedAddress);
        }

        clamp();
    }

    public static String normalizeServerAddress(String serverAddress) {
        if (serverAddress == null) {
            return "";
        }

        return serverAddress.trim().toLowerCase(Locale.ROOT);
    }

    private static ShieldHelperConfig getWithoutLoading() {
        return instance;
    }

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(ShieldHelperMod.MOD_ID + ".json");
    }

    private static void preserveBrokenConfig(Path configPath) {
        if (!Files.exists(configPath)) {
            return;
        }

        try {
            Path brokenPath = AtomicFileWriter.preserveBroken(configPath);
            ShieldHelperMod.LOGGER.warn("Preserved unreadable Shield Helper config as {}.", brokenPath);
        } catch (IOException backupException) {
            ShieldHelperMod.LOGGER.warn("Failed to preserve unreadable Shield Helper config.", backupException);
        }
    }

    void migrate() {
        if (configVersion < 6) {
            hotkeyToggleEnabled = true;
            toggleKeyCode = DEFAULT_TOGGLE_KEY_CODE;
            toggleKeyName = DEFAULT_TOGGLE_KEY_NAME;
        }

        if (configVersion < 7) {
            trustedServers = new ArrayList<>();
        }

        if (configVersion < 10) {
            serverSafetyMode = SAFETY_TRUSTED_SERVERS;
        }

        if (configVersion < 11) {
            statusNotifications = false;
        }

        if (configVersion < 19) {
            if (stunningMinDelayMillis == 30 && stunningMaxDelayMillis == 50) {
                stunningMinDelayMillis = 50;
                stunningMaxDelayMillis = 50;
            }

            if (switchBackDelayMillis == 0) {
                switchBackDelayMillis = DEFAULT_SWITCH_BACK_DELAY_MILLIS;
            }
        }

        if (configVersion < 20) {
            stunWeb = false;
            stunWebDelayMillis = DEFAULT_STUN_WEB_DELAY_MILLIS;
        }

        if (configVersion < 21) {
            blatantMode = false;
            missPercentage = 0;
        }

        if (configVersion < 22) {
            disableDistanceBlocks = DEFAULT_DISABLE_DISTANCE_BLOCKS;
        }

        if (configVersion < 23) {
            disableDistanceBlocks = roundToTenths(disableDistanceBlocks);
        }

        if (configVersion < 25) {
            superBlatantMode = false;
        }

        if (configVersion < 26) {
            doubleStunWeb = false;
            secondWebDelayMillis = DEFAULT_SECOND_WEB_DELAY_MILLIS;
        }

        if (configVersion < 27) {
            // Existing Double Web users move to the conservative policy. Always
            // remains available from the UI, but migration should stop waste.
            doubleStunWebMode = doubleStunWeb ? DOUBLE_WEB_SMART : DOUBLE_WEB_OFF;
            minimumWebReserve = DEFAULT_MINIMUM_WEB_RESERVE;
        }

        if (configVersion < 28) {
            // Preserve the exact pre-compensation behavior for upgraded users. Latency
            // compensation remains available as an explicit opt-in from its config page.
            pingCompensationMode = PING_COMPENSATION_OFF;
            manualPingMillis = DEFAULT_MANUAL_PING_MILLIS;
            predictionLeadCapTicks = DEFAULT_PREDICTION_LEAD_CAP_TICKS;
        }

        if (configVersion < 29) {
            // Old sliders represented a single target delay. Preserve that exact
            // setting as a closed range; users can widen either end in the UI.
            swapMinDelayMillis = swapDelayMillis;
            swapMaxDelayMillis = swapDelayMillis;
            firstAttackMinDelayMillis = firstAttackDelayMillis;
            firstAttackMaxDelayMillis = firstAttackDelayMillis;
            stunWebMinDelayMillis = stunWebDelayMillis;
            stunWebMaxDelayMillis = stunWebDelayMillis;
            secondWebMinDelayMillis = secondWebDelayMillis;
            secondWebMaxDelayMillis = secondWebDelayMillis;
            switchBackMinDelayMillis = switchBackDelayMillis;
            switchBackMaxDelayMillis = switchBackDelayMillis;
        }

        if (configVersion < 30) {
            // Latency compensation is opt-in. Disable it once for every existing config,
            // including v29 configs that may have persisted Auto or Manual unexpectedly.
            pingCompensationMode = PING_COMPENSATION_OFF;
        }

        if (configVersion < 31) {
            // Placing another block changes inventory and packet behavior, so existing
            // users must explicitly opt in instead of receiving it after an upgrade.
            postWebBlock = false;
        }

        configVersion = CURRENT_CONFIG_VERSION;
    }

    void clamp() {
        if (!SNEAK_DISABLE_OFF.equals(sneakOnDisableMode)
                && !SNEAK_DISABLE_SMART.equals(sneakOnDisableMode)
                && !SNEAK_DISABLE_ALWAYS.equals(sneakOnDisableMode)) {
            sneakOnDisableMode = SNEAK_DISABLE_SMART;
        }

        if (!isSupportedToggleKey(toggleKeyCode)) {
            toggleKeyCode = DEFAULT_TOGGLE_KEY_CODE;
        }
        // Runtime polling uses the numeric key code, so make it the source of truth. This also
        // repairs malformed names and old scancode/code pairs that displayed a different key.
        toggleKeyName = InputConstants.Type.KEYSYM.getOrCreate(toggleKeyCode).getName();

        if (!SAFETY_TRUSTED_SERVERS.equals(serverSafetyMode)) {
            serverSafetyMode = SAFETY_TRUSTED_SERVERS;
        }

        LinkedHashSet<String> normalizedTrustedServers = new LinkedHashSet<>();
        if (trustedServers != null) {
            for (String trustedServer : trustedServers) {
                String normalizedServer = normalizeServerAddress(trustedServer);
                if (!normalizedServer.isEmpty()) {
                    normalizedTrustedServers.add(normalizedServer);
                }
            }
        }
        trustedServers = new ArrayList<>(normalizedTrustedServers);

        if (minimumAttackStrengthPercent < 50) {
            minimumAttackStrengthPercent = 50;
        } else if (minimumAttackStrengthPercent > 100) {
            minimumAttackStrengthPercent = 100;
        }

        if (attackCooldownTicks < 0) {
            attackCooldownTicks = 0;
        } else if (attackCooldownTicks > 20) {
            attackCooldownTicks = 20;
        }

        if (!Double.isFinite(disableDistanceBlocks)) {
            disableDistanceBlocks = DEFAULT_DISABLE_DISTANCE_BLOCKS;
        } else if (disableDistanceBlocks < MIN_DISABLE_DISTANCE_BLOCKS) {
            disableDistanceBlocks = MIN_DISABLE_DISTANCE_BLOCKS;
        } else if (disableDistanceBlocks > MAX_DISABLE_DISTANCE_BLOCKS) {
            disableDistanceBlocks = MAX_DISABLE_DISTANCE_BLOCKS;
        } else {
            disableDistanceBlocks = roundToTenths(disableDistanceBlocks);
        }

        swapMinDelayMillis = clampDelay(swapMinDelayMillis);
        swapMaxDelayMillis = clampDelay(swapMaxDelayMillis);
        firstAttackMinDelayMillis = clampDelay(firstAttackMinDelayMillis);
        firstAttackMaxDelayMillis = clampDelay(firstAttackMaxDelayMillis);
        stunningMinDelayMillis = clampDelay(
                stunningMinDelayMillis,
                MAX_STUN_DOUBLE_CLICK_DELAY_MILLIS
        );
        stunningMaxDelayMillis = clampDelay(
                stunningMaxDelayMillis,
                MAX_STUN_DOUBLE_CLICK_DELAY_MILLIS
        );
        stunWebMinDelayMillis = clampDelay(stunWebMinDelayMillis);
        stunWebMaxDelayMillis = clampDelay(stunWebMaxDelayMillis);
        secondWebMinDelayMillis = clampDelay(secondWebMinDelayMillis);
        secondWebMaxDelayMillis = clampDelay(secondWebMaxDelayMillis);
        switchBackMinDelayMillis = clampDelay(switchBackMinDelayMillis);
        switchBackMaxDelayMillis = clampDelay(switchBackMaxDelayMillis);
        minimumWebReserve = Math.max(0, Math.min(minimumWebReserve, MAXIMUM_WEB_RESERVE));

        swapMaxDelayMillis = atLeastMinimum(swapMinDelayMillis, swapMaxDelayMillis);
        firstAttackMaxDelayMillis = atLeastMinimum(
                firstAttackMinDelayMillis,
                firstAttackMaxDelayMillis
        );
        if (stunningMaxDelayMillis < stunningMinDelayMillis) {
            stunningMaxDelayMillis = stunningMinDelayMillis;
        }
        stunWebMaxDelayMillis = atLeastMinimum(stunWebMinDelayMillis, stunWebMaxDelayMillis);
        secondWebMaxDelayMillis = atLeastMinimum(
                secondWebMinDelayMillis,
                secondWebMaxDelayMillis
        );
        switchBackMaxDelayMillis = atLeastMinimum(
                switchBackMinDelayMillis,
                switchBackMaxDelayMillis
        );

        // Keep a useful value for older versions that only understand one slider.
        swapDelayMillis = rangeMidpoint(swapMinDelayMillis, swapMaxDelayMillis);
        firstAttackDelayMillis = rangeMidpoint(
                firstAttackMinDelayMillis,
                firstAttackMaxDelayMillis
        );
        stunWebDelayMillis = rangeMidpoint(stunWebMinDelayMillis, stunWebMaxDelayMillis);
        secondWebDelayMillis = rangeMidpoint(secondWebMinDelayMillis, secondWebMaxDelayMillis);
        switchBackDelayMillis = rangeMidpoint(
                switchBackMinDelayMillis,
                switchBackMaxDelayMillis
        );

        if (superBlatantMode) {
            blatantMode = false;
            stunning = true;
        }

        if (!stunning) {
            stunWeb = false;
        }

        if (!stunWeb) {
            doubleStunWebMode = DOUBLE_WEB_OFF;
        }

        if (!DOUBLE_WEB_OFF.equals(doubleStunWebMode)
                && !DOUBLE_WEB_SMART.equals(doubleStunWebMode)
                && !DOUBLE_WEB_ALWAYS.equals(doubleStunWebMode)) {
            doubleStunWebMode = DOUBLE_WEB_OFF;
        }
        doubleStunWeb = isDoubleStunWebEnabled();
        if (!doubleStunWeb) {
            postWebBlock = false;
        }

        if (!PING_COMPENSATION_OFF.equals(pingCompensationMode)
                && !PING_COMPENSATION_AUTO.equals(pingCompensationMode)
                && !PING_COMPENSATION_MANUAL.equals(pingCompensationMode)) {
            pingCompensationMode = PING_COMPENSATION_OFF;
        }
        manualPingMillis = clampStepped(
                manualPingMillis,
                MIN_MANUAL_PING_MILLIS,
                MAX_MANUAL_PING_MILLIS,
                MANUAL_PING_STEP_MILLIS
        );
        predictionLeadCapTicks = Math.max(
                MIN_PREDICTION_LEAD_CAP_TICKS,
                Math.min(predictionLeadCapTicks, MAX_PREDICTION_LEAD_CAP_TICKS)
        );

        if (missPercentage < 0) {
            missPercentage = 0;
        } else if (missPercentage > 100) {
            missPercentage = 100;
        }
    }

    private static int clampDelay(int delayMillis) {
        return clampDelay(delayMillis, MAX_DELAY_MILLIS);
    }

    private static int clampDelay(int delayMillis, int maximumDelayMillis) {
        int clampedDelay = Math.max(0, Math.min(delayMillis, maximumDelayMillis));
        return Math.min(maximumDelayMillis,
                ((clampedDelay + DELAY_STEP_MILLIS / 2) / DELAY_STEP_MILLIS) * DELAY_STEP_MILLIS);
    }

    private static int atLeastMinimum(int minimum, int maximum) {
        return Math.max(minimum, maximum);
    }

    private static int rangeMidpoint(int minimum, int maximum) {
        return clampDelay(minimum + (maximum - minimum) / 2);
    }

    private static int clampStepped(int value, int minimum, int maximum, int step) {
        int clamped = Math.max(minimum, Math.min(value, maximum));
        int steps = (clamped - minimum + step / 2) / step;
        return Math.min(maximum, minimum + steps * step);
    }

    private static boolean isSupportedToggleKey(int keyCode) {
        return keyCode == GLFW.GLFW_KEY_SPACE
                || keyCode == GLFW.GLFW_KEY_APOSTROPHE
                || keyCode >= GLFW.GLFW_KEY_COMMA && keyCode <= GLFW.GLFW_KEY_9
                || keyCode == GLFW.GLFW_KEY_SEMICOLON
                || keyCode == GLFW.GLFW_KEY_EQUAL
                || keyCode >= GLFW.GLFW_KEY_A && keyCode <= GLFW.GLFW_KEY_RIGHT_BRACKET
                || keyCode == GLFW.GLFW_KEY_GRAVE_ACCENT
                || keyCode >= GLFW.GLFW_KEY_WORLD_1 && keyCode <= GLFW.GLFW_KEY_WORLD_2
                || keyCode >= GLFW.GLFW_KEY_ESCAPE && keyCode <= GLFW.GLFW_KEY_END
                || keyCode >= GLFW.GLFW_KEY_CAPS_LOCK && keyCode <= GLFW.GLFW_KEY_PAUSE
                || keyCode >= GLFW.GLFW_KEY_F1 && keyCode <= GLFW.GLFW_KEY_F25
                || keyCode >= GLFW.GLFW_KEY_KP_0 && keyCode <= GLFW.GLFW_KEY_KP_EQUAL
                || keyCode >= GLFW.GLFW_KEY_LEFT_SHIFT && keyCode <= GLFW.GLFW_KEY_MENU;
    }

    private static double roundToTenths(double value) {
        return Math.round(value * 10.0D) / 10.0D;
    }
}
