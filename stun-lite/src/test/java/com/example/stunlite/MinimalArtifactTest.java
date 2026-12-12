package com.example.stunlite;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.ClassEntry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinimalArtifactTest {
    @Test
    void metadataDeclaresStandaloneClientModAndAllowsTheFullModAlongsideIt() throws IOException {
        var metadata = JsonParser.parseString(resource("fabric.mod.json")).getAsJsonObject();
        assertEquals("stun-lite", metadata.get("id").getAsString());
        assertEquals("client", metadata.get("environment").getAsString());
        assertFalse(metadata.has("breaks"));
        assertFalse(metadata.has("conflicts"));
        var dependencies = metadata.getAsJsonObject("depends");
        assertFalse(dependencies.has("shield-helper"));
        assertFalse(dependencies.has("fabric-api"));
        assertFalse(dependencies.has("modmenu"));
        assertTrue(metadata.getAsJsonObject("suggests").has("modmenu"));
        assertEquals("com.example.stunlite.StunLiteModMenu",
                metadata.getAsJsonObject("entrypoints").getAsJsonArray("modmenu").get(0).getAsString());
    }

    @Test
    void allRequiredMixinsAreRegistered() throws IOException {
        String mixins = resource("stun-lite.mixins.json");
        assertTrue(mixins.contains("\"StunAttackMixin\""));
        assertTrue(mixins.contains("\"StunDebugHudMixin\""));
        assertFalse(mixins.contains("\"StunPlayerMixin\""));
        assertTrue(mixins.contains("\"GameModeAccessor\""));
        assertTrue(mixins.contains("\"KeyMappingAccessor\""));
        assertTrue(mixins.contains("\"OptionsKeyMixin\""));
        assertTrue(mixins.contains("\"defaultRequire\": 1"));
    }

    @Test
    void compiledModClassesDoNotDependOnFullModOrFabricApiOrConstructedPackets() throws Exception {
        Path mainClasses = Path.of(StunLite.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path packageRoot = mainClasses.resolve("com/example/stunlite");
        assertTrue(Files.isDirectory(packageRoot), "Scan this module's compiled production classes, not test classes or dependencies.");
        try (var files = Files.walk(packageRoot)) {
            var classes = files.filter(Files::isRegularFile).filter(path -> path.toString().endsWith(".class")).toList();
            assertFalse(classes.isEmpty());
            for (Path compiledClass : classes) {
                var model = ClassFile.of().parse(compiledClass);
                String className = model.thisClass().asInternalName();
                for (var entry : model.constantPool()) {
                    if (entry instanceof ClassEntry type) {
                        String dependency = type.asInternalName();
                        assertFalse(dependency.contains("com/example/shieldhelper/"), className + " -> " + dependency);
                        assertFalse(dependency.contains("net/fabricmc/fabric/api/"), className + " -> " + dependency);
                        if (!className.equals("com/example/stunlite/StunLiteModMenu")) {
                            assertFalse(dependency.contains("com/terraformersmc/modmenu/"), className + " -> " + dependency);
                        }
                        assertFalse(dependency.contains("net/minecraft/network/protocol/game/Serverbound"),
                                "Packet creation belongs to vanilla: " + className + " -> " + dependency);
                    }
                }
            }
        }
    }

    private static String resource(String name) throws IOException {
        try (var input = MinimalArtifactTest.class.getResourceAsStream("/" + name)) {
            assertNotNull(input, "Missing artifact resource: " + name);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
