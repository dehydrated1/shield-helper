package com.example.shieldhelper.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class AtomicFileWriterTest {
    @TempDir
    Path tempDirectory;

    @Test
    void atomicallyReplacesUtf8ContentsAndRemovesTemporaryFile() throws Exception {
        Path target = this.tempDirectory.resolve("shield-helper.json");

        AtomicFileWriter.writeUtf8(target, "{\"value\":\"first\"}");
        AtomicFileWriter.writeUtf8(target, "{\"value\":\"✓\"}");

        assertEquals(
                "{\"value\":\"✓\"}",
                Files.readString(target, StandardCharsets.UTF_8)
        );
        assertFalse(Files.exists(AtomicFileWriter.temporaryPath(target)));
    }

    @Test
    void preservesMalformedConfigurationForInspection() throws Exception {
        Path target = this.tempDirectory.resolve("shield-helper.json");
        Files.writeString(target, "{not valid json", StandardCharsets.UTF_8);

        Path broken = AtomicFileWriter.preserveBroken(target);

        assertFalse(Files.exists(target));
        assertTrue(Files.exists(broken));
        assertEquals("{not valid json", Files.readString(broken, StandardCharsets.UTF_8));
    }
}
