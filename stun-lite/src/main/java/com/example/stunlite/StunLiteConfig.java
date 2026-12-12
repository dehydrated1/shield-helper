package com.example.stunlite;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Small, lazy settings file; unchanged settings never rewrite it. */
public final class StunLiteConfig {
    public static final int MAX_SWAP_BACK_DELAY_TICKS = 4;
    public static final int MAX_SECOND_HIT_DELAY_MILLIS = 50;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
            .serializeNulls().setStrictness(Strictness.STRICT).create();
    private static final Logger LOGGER = LoggerFactory.getLogger("stun-lite");
    private static StunLiteConfig instance;
    private static boolean lastSaveSucceeded = true;

    /** Null keeps the standalone/co-installed smart default. */
    public Boolean enabled = null;
    public boolean doubleClick = true;
    public boolean statusNotifications = true;
    /** Temporary, local-only follow-up diagnostics; never changes attack behavior. */
    public boolean debugSecondHit = false;
    public int swapBackDelayTicks = 0;
    /** Earliest follow-up target, not an exact millisecond timer. */
    public int secondHitDelayMillis = 0;

    private transient Path savedPath;
    private transient String savedJson;
    private transient boolean preserveBeforeSave;

    public static synchronized StunLiteConfig get() {
        if (instance == null) {
            instance = load(configPath());
        }
        return instance;
    }

    public static synchronized boolean save() {
        return save(configPath(), get());
    }

    public static boolean lastSaveSucceeded() {
        return lastSaveSucceeded;
    }

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("stun-lite.json");
    }

    static StunLiteConfig load(Path path) {
        StunLiteConfig defaults = new StunLiteConfig();
        if (!Files.exists(path)) {
            return defaults;
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            StunLiteConfig loaded = GSON.fromJson(reader, StunLiteConfig.class);
            if (loaded == null) {
                throw new IOException("Expected a settings object, not null or an empty file.");
            }
            loaded.savedPath = path.toAbsolutePath().normalize();
            loaded.savedJson = GSON.toJson(loaded);
            loaded.clamp();
            return loaded;
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Stun Lite could not read its settings; using defaults.", failure);
            defaults.preserveBeforeSave = true;
            try {
                preserveBroken(path);
                defaults.preserveBeforeSave = false;
            } catch (IOException | RuntimeException backupFailure) {
                LOGGER.warn("Stun Lite kept the unreadable settings in place; saving will retry the backup.", backupFailure);
            }
            return defaults;
        }
    }

    static boolean save(Path path, StunLiteConfig config) {
        return save(path, config, StunLiteConfig::replaceAtomically);
    }

    static boolean save(Path path, StunLiteConfig config, FileReplacer replacer) {
        Path temporary = null;
        try {
            Path target = path.toAbsolutePath().normalize();
            config.clamp();
            String json = GSON.toJson(config);
            if (target.equals(config.savedPath) && json.equals(config.savedJson)) {
                return lastSaveSucceeded = true;
            }
            if (Files.exists(target) && !Files.isRegularFile(target)) {
                throw new IOException("Settings path is not a regular file: " + target);
            }
            if (config.preserveBeforeSave && Files.exists(target)) {
                preserveBroken(target);
                config.preserveBeforeSave = false;
            }
            Files.createDirectories(target.getParent());
            temporary = Files.createTempFile(target.getParent(), target.getFileName() + ".", ".tmp");
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE);
                 Writer writer = Channels.newWriter(channel, StandardCharsets.UTF_8)) {
                writer.write(json);
                writer.flush();
                channel.force(true);
            }
            replacer.replace(temporary, target);
            config.savedPath = target;
            config.savedJson = json;
            return lastSaveSucceeded = true;
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Stun Lite could not save its settings.", failure);
            return lastSaveSucceeded = false;
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException failure) {
                    LOGGER.warn("Stun Lite could not remove a temporary settings file.", failure);
                }
            }
        }
    }

    private void clamp() {
        swapBackDelayTicks = Math.clamp(swapBackDelayTicks, 0, MAX_SWAP_BACK_DELAY_TICKS);
        secondHitDelayMillis = Math.clamp(secondHitDelayMillis, 0, MAX_SECOND_HIT_DELAY_MILLIS);
    }

    private static void replaceAtomically(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void preserveBroken(Path target) throws IOException {
        if (!Files.isRegularFile(target)) {
            throw new IOException("Cannot back up a non-file settings path: " + target);
        }
        for (int suffix = 0; ; suffix++) {
            Path backup = target.resolveSibling(target.getFileName() + ".broken" + (suffix == 0 ? "" : "." + suffix));
            try {
                Files.move(target, backup);
                return;
            } catch (FileAlreadyExistsException collision) {
                // Never overwrite an earlier corrupt settings backup.
            }
        }
    }

    @FunctionalInterface
    interface FileReplacer {
        void replace(Path from, Path to) throws IOException;
    }
}
