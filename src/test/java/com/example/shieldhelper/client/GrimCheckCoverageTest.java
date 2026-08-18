package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks the static reachability audit to the exact Grim revision reviewed for
 * this build. This is not presented as a substitute for a live-server replay.
 */
final class GrimCheckCoverageTest {
    private static final String AUDITED_COMMIT =
            "f48f450e50e334d85f04c0f01d63c2ac9ba7462b";
    private static final String SORTED_KEY_SHA256 =
            "52dc94a53e0570e1b2f28aaca57b398cbca36d55449b35e3428dc95afd3004bd";
    private static final Set<String> ROUTES = Set.of(
            "ACTION_TIMELINE",
            "COMBAT_GEOMETRY",
            "MOVEMENT_PARITY",
            "PLACEMENT_GEOMETRY",
            "CONTEXT_GUARDED",
            "NOT_EMITTED",
            "INAPPLICABLE"
    );

    @Test
    void everyAnnotatedCheckInTheAuditedGrimCommitHasStaticEvidence()
            throws IOException, NoSuchAlgorithmException {
        String resource = readCoverageResource();
        assertTrue(resource.startsWith("# Grim 2.0 " + AUDITED_COMMIT));

        List<String> keys = new ArrayList<>();
        Set<String> uniqueKeys = new HashSet<>();
        Set<String> routesSeen = new HashSet<>();
        for (String line : resource.lines().toList()) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] fields = line.split("\\t", -1);
            assertEquals(3, fields.length, line);
            assertTrue(fields[0].startsWith("grim."), line);
            assertTrue(ROUTES.contains(fields[1]), line);
            assertFalse(fields[2].isBlank(), line);
            assertTrue(uniqueKeys.add(fields[0]), "duplicate stable key: " + fields[0]);
            keys.add(fields[0]);
            routesSeen.add(fields[1]);
        }

        assertEquals(127, keys.size());
        assertEquals(ROUTES, routesSeen);
        keys.sort(String::compareTo);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(String.join("\n", keys).getBytes(StandardCharsets.UTF_8));
        assertEquals(SORTED_KEY_SHA256, java.util.HexFormat.of().formatHex(hash));
    }

    private static String readCoverageResource() throws IOException {
        try (InputStream stream = GrimCheckCoverageTest.class.getClassLoader()
                .getResourceAsStream("grim-check-coverage.tsv")) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
