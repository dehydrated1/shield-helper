package com.example.stunlite;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class StunLiteConfigTest {
    @TempDir
    Path directory;

    @Test
    void missingFileUsesSmartDefaultsWithoutWritingAtStartup() {
        Path path = directory.resolve("stun-lite.json");
        StunLiteConfig config = StunLiteConfig.load(path);
        assertNull(config.enabled);
        assertTrue(config.doubleClick);
        assertTrue(config.statusNotifications);
        assertFalse(config.debugSecondHit);
        assertEquals(0, config.swapBackDelayTicks);
        assertEquals(0, config.secondHitDelayMillis);
        assertFalse(Files.exists(path));
    }

    @Test
    void explicitChoicesRoundTripWithoutDependingOnFabricLoader() {
        Path path = directory.resolve("nested/stun-lite.json");
        StunLiteConfig config = new StunLiteConfig();
        config.enabled = false;
        config.doubleClick = false;
        config.statusNotifications = false;
        config.debugSecondHit = true;
        config.swapBackDelayTicks = 3;
        config.secondHitDelayMillis = 37;
        assertTrue(StunLiteConfig.save(path, config));
        StunLiteConfig loaded = StunLiteConfig.load(path);
        assertEquals(Boolean.FALSE, loaded.enabled);
        assertFalse(loaded.doubleClick);
        assertFalse(loaded.statusNotifications);
        assertTrue(loaded.debugSecondHit);
        assertEquals(3, loaded.swapBackDelayTicks);
        assertEquals(37, loaded.secondHitDelayMillis);
        loaded.enabled = true;
        assertTrue(StunLiteConfig.save(path, loaded));
        assertEquals(Boolean.TRUE, StunLiteConfig.load(path).enabled);
    }

    @Test
    void nullEnabledChoiceRoundTripsAsASmartDefault() {
        Path path = directory.resolve("stun-lite.json");
        assertTrue(StunLiteConfig.save(path, new StunLiteConfig()));
        assertNull(StunLiteConfig.load(path).enabled);
    }

    @Test
    void olderPartialObjectsRetainNewFieldDefaults() throws IOException {
        Path path = directory.resolve("stun-lite.json");
        Files.writeString(path, "{\"enabled\":true}");
        StunLiteConfig loaded = StunLiteConfig.load(path);
        assertEquals(Boolean.TRUE, loaded.enabled);
        assertTrue(loaded.doubleClick);
        assertTrue(loaded.statusNotifications);
        assertFalse(loaded.debugSecondHit);
        assertEquals(0, loaded.swapBackDelayTicks);
        assertEquals(0, loaded.secondHitDelayMillis);
    }

    @Test
    void oldSwapBackSettingsDefaultToEarliestSecondHitWithoutChangingSavedChoices() throws IOException {
        Path path = directory.resolve("stun-lite.json");
        String oldJson = "{\"enabled\":false,\"doubleClick\":true,\"statusNotifications\":false,\"swapBackDelayTicks\":4}";
        Files.writeString(path, oldJson);
        StunLiteConfig loaded = StunLiteConfig.load(path);
        assertEquals(0, loaded.secondHitDelayMillis);
        assertEquals(4, loaded.swapBackDelayTicks);
        assertEquals(Boolean.FALSE, loaded.enabled);
        assertTrue(loaded.doubleClick);
        assertFalse(loaded.statusNotifications);
        assertFalse(loaded.debugSecondHit);
        assertEquals(oldJson, Files.readString(path), "Loading old settings must not rewrite them.");
        loaded.secondHitDelayMillis = 50;
        assertTrue(StunLiteConfig.save(path, loaded));
        StunLiteConfig migrated = StunLiteConfig.load(path);
        assertEquals(50, migrated.secondHitDelayMillis);
        assertEquals(4, migrated.swapBackDelayTicks);
    }

    @Test
    void doubleClickModeRoundTripsBothIndependentTimingChoices() {
        Path path = directory.resolve("stun-lite.json");
        StunLiteConfig config = new StunLiteConfig();
        config.swapBackDelayTicks = 3;
        config.secondHitDelayMillis = 27;
        for (boolean doubleClick : new boolean[]{false, true, false}) {
            config.doubleClick = doubleClick;
            assertTrue(StunLiteConfig.save(path, config));
            config = StunLiteConfig.load(path);
            assertEquals(doubleClick, config.doubleClick);
            assertEquals(3, config.swapBackDelayTicks);
            assertEquals(27, config.secondHitDelayMillis);
        }
    }

    @Test
    void hitDebugRoundTripsOffAndOnWithoutChangingCombatOrMessageSettings() throws IOException {
        Path path = directory.resolve("stun-lite.json");
        StunLiteConfig config = new StunLiteConfig();
        config.enabled = true;
        config.doubleClick = true;
        config.statusNotifications = false;
        config.swapBackDelayTicks = 3;
        config.secondHitDelayMillis = 27;
        for (boolean debug : new boolean[]{false, true, false}) {
            config.debugSecondHit = debug;
            assertTrue(StunLiteConfig.save(path, config));
            assertTrue(Files.readString(path).contains("\"debugSecondHit\": " + debug));
            config = StunLiteConfig.load(path);
            assertEquals(debug, config.debugSecondHit);
            assertEquals(Boolean.TRUE, config.enabled);
            assertTrue(config.doubleClick);
            assertFalse(config.statusNotifications);
            assertEquals(3, config.swapBackDelayTicks);
            assertEquals(27, config.secondHitDelayMillis);
        }
    }

    @Test
    void preDebugConfigMigratesToOffWithoutRewritingOrChangingItsTarget() throws IOException {
        Path path = directory.resolve("stun-lite.json");
        String oldJson = "{\"enabled\":true,\"doubleClick\":true,\"statusNotifications\":false,"
                + "\"swapBackDelayTicks\":2,\"secondHitDelayMillis\":19}";
        Files.writeString(path, oldJson);
        StunLiteConfig config = StunLiteConfig.load(path);
        assertFalse(config.debugSecondHit);
        assertEquals(oldJson, Files.readString(path));
        assertEquals(19, config.secondHitDelayMillis);
        config.debugSecondHit = true;
        assertTrue(StunLiteConfig.save(path, config));
        StunLiteConfig migrated = StunLiteConfig.load(path);
        assertTrue(migrated.debugSecondHit);
        assertEquals(19, migrated.secondHitDelayMillis);
        assertEquals(2, migrated.swapBackDelayTicks);
        assertTrue(migrated.doubleClick);
        assertFalse(migrated.statusNotifications);
    }

    @Test
    void everySecondHitTargetMillisecondRoundTrips() {
        Path path = directory.resolve("stun-lite.json");
        StunLiteConfig config = new StunLiteConfig();
        for (int millis = 0; millis <= StunLiteConfig.MAX_SECOND_HIT_DELAY_MILLIS; millis++) {
            config.secondHitDelayMillis = millis;
            assertTrue(StunLiteConfig.save(path, config));
            assertEquals(millis, StunLiteConfig.load(path).secondHitDelayMillis);
        }
    }

    @Test
    void loadClampsDelayAndNextSavePersistsTheCorrection() throws IOException {
        Path path = directory.resolve("stun-lite.json");
        Files.writeString(path, "{\"swapBackDelayTicks\":2147483647}");
        StunLiteConfig loaded = StunLiteConfig.load(path);
        assertEquals(4, loaded.swapBackDelayTicks);
        assertTrue(StunLiteConfig.save(path, loaded));
        assertTrue(Files.readString(path).contains("\"swapBackDelayTicks\": 4"));
        Files.writeString(path, "{\"swapBackDelayTicks\":-2147483648}");
        assertEquals(0, StunLiteConfig.load(path).swapBackDelayTicks);
    }

    @Test
    void saveAlsoClampsUnsanitizedUiValues() {
        Path path = directory.resolve("stun-lite.json");
        StunLiteConfig config = new StunLiteConfig();
        config.swapBackDelayTicks = -1;
        assertTrue(StunLiteConfig.save(path, config));
        assertEquals(0, config.swapBackDelayTicks);
        config.swapBackDelayTicks = 5;
        assertTrue(StunLiteConfig.save(path, config));
        assertEquals(4, StunLiteConfig.load(path).swapBackDelayTicks);
    }

    @Test
    void loadClampsSecondHitTargetAndNextSavePersistsTheCorrection() throws IOException {
        Path path = directory.resolve("stun-lite.json");
        Files.writeString(path, "{\"secondHitDelayMillis\":2147483647}");
        StunLiteConfig loaded = StunLiteConfig.load(path);
        assertEquals(50, loaded.secondHitDelayMillis);
        assertTrue(StunLiteConfig.save(path, loaded));
        assertTrue(Files.readString(path).contains("\"secondHitDelayMillis\": 50"));
        Files.writeString(path, "{\"secondHitDelayMillis\":-2147483648}");
        assertEquals(0, StunLiteConfig.load(path).secondHitDelayMillis);
    }

    @Test
    void saveClampsSecondHitTargetWithoutChangingSwapBackTicks() {
        Path path = directory.resolve("stun-lite.json");
        StunLiteConfig config = new StunLiteConfig();
        config.swapBackDelayTicks = 3;
        config.secondHitDelayMillis = -1;
        assertTrue(StunLiteConfig.save(path, config));
        assertEquals(0, config.secondHitDelayMillis);
        config.secondHitDelayMillis = 51;
        assertTrue(StunLiteConfig.save(path, config));
        StunLiteConfig loaded = StunLiteConfig.load(path);
        assertEquals(50, loaded.secondHitDelayMillis);
        assertEquals(3, loaded.swapBackDelayTicks);
    }

    @Test
    void malformedJsonIsPreservedBeforeDefaultsCanReplaceIt() throws IOException {
        Path path = directory.resolve("stun-lite.json");
        Files.writeString(path, "{not valid json");
        StunLiteConfig defaults = StunLiteConfig.load(path);
        assertNull(defaults.enabled);
        assertEquals("{not valid json", Files.readString(directory.resolve("stun-lite.json.broken")));
        assertFalse(Files.exists(path));
        assertTrue(StunLiteConfig.save(path, defaults));
        assertTrue(StunLiteConfig.load(path).doubleClick);
    }

    @Test
    void emptyAndNullFilesArePreservedInsteadOfSilentlyOverwritten() throws IOException {
        for (String invalid : new String[]{"", "null", "[]", "{\"swapBackDelayTicks\": []}",
                "{\"secondHitDelayMillis\": []}", "{\"debugSecondHit\": []}"}) {
            Path path = directory.resolve("stun-lite.json");
            Files.writeString(path, invalid);
            StunLiteConfig config = StunLiteConfig.load(path);
            assertNull(config.enabled);
            assertFalse(Files.exists(path));
        }
        assertEquals("", Files.readString(directory.resolve("stun-lite.json.broken")));
        assertEquals("null", Files.readString(directory.resolve("stun-lite.json.broken.1")));
        assertEquals("[]", Files.readString(directory.resolve("stun-lite.json.broken.2")));
    }

    @Test
    void brokenBackupCollisionsNeverOverwritePreviousBackups() throws IOException {
        Path path = directory.resolve("stun-lite.json");
        Files.writeString(directory.resolve("stun-lite.json.broken"), "first backup");
        Files.writeString(directory.resolve("stun-lite.json.broken.1"), "second backup");
        Files.writeString(path, "{third malformed");
        StunLiteConfig.load(path);
        assertEquals("first backup", Files.readString(directory.resolve("stun-lite.json.broken")));
        assertEquals("second backup", Files.readString(directory.resolve("stun-lite.json.broken.1")));
        assertEquals("{third malformed", Files.readString(directory.resolve("stun-lite.json.broken.2")));
    }

    @Test
    void unchangedLoadedOrSavedSettingsSkipTheWriteEntirely() {
        Path path = directory.resolve("stun-lite.json");
        StunLiteConfig config = new StunLiteConfig();
        assertTrue(StunLiteConfig.save(path, config));
        assertTrue(StunLiteConfig.save(path, config, (from, to) -> fail("Unchanged settings must not be rewritten.")));
        StunLiteConfig loaded = StunLiteConfig.load(path);
        assertTrue(StunLiteConfig.save(path, loaded, (from, to) -> fail("Loading does not make settings dirty.")));
    }

    @Test
    void failedAtomicReplacementKeepsPreviousConfigAndCleansTemporaryFile() throws IOException {
        Path path = directory.resolve("stun-lite.json");
        StunLiteConfig config = new StunLiteConfig();
        assertTrue(StunLiteConfig.save(path, config));
        String original = Files.readString(path);
        config.doubleClick = false;
        assertFalse(StunLiteConfig.save(path, config, (from, to) -> {
            assertEquals(directory, from.getParent());
            assertTrue(Files.readString(from).contains("\"doubleClick\": false"));
            throw new IOException("Simulated replace failure");
        }));
        assertFalse(StunLiteConfig.lastSaveSucceeded());
        assertEquals(original, Files.readString(path));
        try (var files = Files.list(directory)) {
            assertEquals(1, files.count(), "A failed save must not leave temporary files.");
        }
        assertTrue(StunLiteConfig.save(path, config), "A failed write must remain dirty so the user can retry.");
        assertTrue(StunLiteConfig.lastSaveSucceeded());
        assertFalse(StunLiteConfig.load(path).doubleClick);
    }

    @Test
    void directoryAtConfigPathIsNeverMovedOrDeletedAsACorruptConfig() throws IOException {
        Path path = Files.createDirectory(directory.resolve("stun-lite.json"));
        Path marker = path.resolve("keep.txt");
        Files.writeString(marker, "user data");
        StunLiteConfig defaults = StunLiteConfig.load(path);
        assertFalse(StunLiteConfig.save(path, defaults));
        assertTrue(Files.isDirectory(path));
        assertEquals("user data", Files.readString(marker));
        assertFalse(Files.exists(directory.resolve("stun-lite.json.broken")));
    }
}
