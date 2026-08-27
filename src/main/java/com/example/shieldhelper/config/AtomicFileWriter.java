package com.example.shieldhelper.config;

import java.io.IOException;
import java.io.Writer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

final class AtomicFileWriter {
    private AtomicFileWriter() {
    }

    static void writeUtf8(Path target, String contents) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Path temporary = temporaryPath(target);
        try {
            try (FileChannel channel = FileChannel.open(
                    temporary,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            ); Writer writer = Channels.newWriter(channel, StandardCharsets.UTF_8)) {
                writer.write(contents);
                writer.flush();
                channel.force(true);
            }

            try {
                Files.move(
                        temporary,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING
                );
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static Path preserveBroken(Path target) throws IOException {
        Path broken = target.resolveSibling(target.getFileName() + ".broken");
        int suffix = 0;
        while (Files.exists(broken)) {
            suffix++;
            broken = target.resolveSibling(target.getFileName() + ".broken." + suffix);
        }
        return Files.move(target, broken);
    }

    static Path temporaryPath(Path target) {
        return target.resolveSibling(target.getFileName() + ".tmp");
    }
}
