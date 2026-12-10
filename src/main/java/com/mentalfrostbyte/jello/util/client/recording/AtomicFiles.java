package com.mentalfrostbyte.jello.util.client.recording;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** Every published frame, manifest and export is a same-directory atomic replacement. */
final class AtomicFiles {
    private AtomicFiles() { }
    @FunctionalInterface interface Writer { void write(OutputStream out) throws IOException; }

    static void write(Path target, Writer writer) throws IOException {
        Path absolute = target.toAbsolutePath().normalize();
        Path parent = absolute.getParent();
        if (parent == null || Files.isSymbolicLink(parent) || Files.isSymbolicLink(absolute)) {
            throw new IOException("Refusing a symbolic recording path");
        }
        Path temporary = Files.createTempFile(parent, ".recording-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                OutputStream out = Channels.newOutputStream(channel);
                writer.write(out);
                out.flush();
                channel.force(true);
            }
            publish(temporary, absolute);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static void publish(Path temporary, Path target) throws IOException {
        Path source = temporary.toAbsolutePath().normalize();
        Path destination = target.toAbsolutePath().normalize();
        if (!source.getParent().equals(destination.getParent()) || Files.isSymbolicLink(source)
                || Files.isSymbolicLink(destination)
                || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unsafe atomic recording path");
        }
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            throw new IOException("The recordings drive must support atomic file replacement", exception);
        }
    }
}
