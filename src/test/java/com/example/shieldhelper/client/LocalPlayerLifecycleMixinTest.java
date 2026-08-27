package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

final class LocalPlayerLifecycleMixinTest {
    @Test
    void unloadedClientCancelsBeforeRunningSequenceWork() throws IOException {
        String source = Files.readString(Path.of(
                "src", "main", "java", "com", "example", "shieldhelper", "mixin",
                "LocalPlayerVanillaWebInteractionMixin.java"
        ));
        int methodStart = source.indexOf("private void shieldhelper$runPrePhysicsAttack");
        int methodEnd = source.indexOf("@Inject(method = \"tick\"", methodStart);
        assertTrue(methodStart >= 0 && methodEnd > methodStart);

        String method = source.substring(methodStart, methodEnd);
        int loadedGate = method.indexOf("!player.connection.hasClientLoaded()");
        int cleanup = method.indexOf("ShieldHelperRuntime.cancelPendingSequences();");
        int sequenceWork = method.indexOf("ShieldSequenceController.beforePlayerTick(player);");
        assertTrue(loadedGate >= 0 && cleanup > loadedGate && sequenceWork > cleanup,
                "LocalPlayer.tick's unloaded early return must release world-bound helper state first");
    }
}
