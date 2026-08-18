package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the narrow packet-producing surface used by the static Grim audit. */
final class GeneratedPacketSurfaceTest {
    @Test
    void helperUsesOnlyReviewedVanillaActionEntrypoints() throws IOException {
        Path sourceRoot = Path.of("src", "main", "java", "com", "example", "shieldhelper");
        List<Path> sources;
        try (var paths = Files.walk(sourceRoot)) {
            sources = paths.filter(path -> path.toString().endsWith(".java")).toList();
        }
        StringBuilder combined = new StringBuilder();
        for (Path source : sources) {
            combined.append(Files.readString(source)).append('\n');
        }
        String code = combined.toString();

        assertFalse(code.contains("new Serverbound"),
                "generated packets must keep using audited vanilla entrypoints");
        assertFalse(code.contains(".connection.send("),
                "the helper must observe rather than fabricate movement/input packets");
        assertEquals(1, occurrences(code, "this.gameMode.attack("));
        assertEquals(1, occurrences(code, "this.gameMode.useItemOn("));
        assertEquals(1, occurrences(code, "this.gameMode.releaseUsingItem("));
        assertEquals(1, occurrences(code, "setSelectedSlot("));

        assertTrue(code.contains("method = \"pickBlockOrEntity\""));
        assertTrue(code.contains("method = \"startDestroyBlock\""));
        assertTrue(code.contains("method = \"continueDestroyBlock\""));
        assertTrue(code.contains("method = \"startUseItem\""));
    }

    private static int occurrences(String value, String needle) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }
}
