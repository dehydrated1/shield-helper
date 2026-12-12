package com.example.stunlite;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ModIconTest {
    @Test
    void declaredIconIsAPackagedSmallSquarePng() throws IOException {
        String metadata = new String(resource("fabric.mod.json"), StandardCharsets.UTF_8);
        var icon = Pattern.compile("\"icon\"\\s*:\\s*\"([^\"]+)\"").matcher(metadata);
        assertTrue(icon.find(), "Fabric metadata must declare an icon resource");
        assertEquals("assets/stun-lite/icon.png", icon.group(1));

        byte[] bytes = resource(icon.group(1));
        assertTrue(bytes.length <= 128 * 1024,
                "The icon must stay at or below 128 KiB to keep Stun Lite lightweight");
        assertArrayEquals(new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10},
                Arrays.copyOf(bytes, 8), "The icon must use PNG encoding");
        var image = ImageIO.read(new ByteArrayInputStream(bytes));
        assertNotNull(image, "The packaged icon must decode successfully");
        assertEquals(image.getWidth(), image.getHeight(), "The mod icon must be square");
        assertTrue(image.getWidth() > 0 && image.getWidth() <= 512,
                "The icon must be between 1 and 512 pixels wide");
    }

    private static byte[] resource(String path) throws IOException {
        try (var input = ModIconTest.class.getResourceAsStream("/" + path)) {
            assertNotNull(input, "Missing packaged resource: " + path);
            return input.readAllBytes();
        }
    }
}
