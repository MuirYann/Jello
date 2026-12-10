package com.mentalfrostbyte.jello.util.client.recording;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.zip.CRC32;
import java.util.zip.CheckedOutputStream;

/** One checksummed atomic file contains a matched clean/HUD frame pair. */
final class FrameCodec {
    static final int MAGIC = 0x4a465231; // JFR1
    static final int HEADER_BYTES = 32;
    static final int MAX_JPEG_BYTES = 16 * 1024 * 1024;
    static final int MAX_CAPTURE_WIDTH = 3840;
    static final int MAX_CAPTURE_HEIGHT = 2160;
    private FrameCodec() { }

    static byte[] jpeg(BufferedImage source, float quality) throws IOException {
        BufferedImage image = source;
        if (source.getType() != BufferedImage.TYPE_INT_RGB) {
            image = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try { graphics.drawImage(source, 0, 0, null); } finally { graphics.dispose(); }
        }
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) throw new IOException("Java JPEG encoder is unavailable");
        ImageWriter writer = writers.next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(Math.min(1_048_576, image.getWidth() * image.getHeight()));
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam options = writer.getDefaultWriteParam();
            options.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            options.setCompressionQuality(quality);
            writer.write(null, new javax.imageio.IIOImage(image, null, null), options);
            out.flush();
        } finally {
            writer.dispose();
        }
        if (bytes.size() > MAX_JPEG_BYTES) throw new IOException("Encoded frame exceeds the image size limit");
        return bytes.toByteArray();
    }

    static long encodedSize(byte[] clean, byte[] hud) { return HEADER_BYTES + 4L + clean.length + hud.length; }

    static void write(Path file, long timestamp, int width, int height, int fps, byte[] clean, byte[] hud) throws IOException {
        if (clean.length == 0 || clean.length > MAX_JPEG_BYTES || hud.length > MAX_JPEG_BYTES) {
            throw new IOException("Invalid encoded recording frame");
        }
        AtomicFiles.write(file, raw -> {
            CRC32 checksum = new CRC32();
            DataOutputStream out = new DataOutputStream(new CheckedOutputStream(raw, checksum));
            out.writeInt(MAGIC);
            out.writeLong(timestamp);
            out.writeInt(width);
            out.writeInt(height);
            out.writeInt(fps);
            out.writeInt(clean.length);
            out.writeInt(hud.length);
            out.write(clean);
            out.write(hud);
            long value = checksum.getValue();
            out.writeInt((int) value);
            out.flush();
        });
    }

    static Header header(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(file)) {
            throw new IOException("Frame is not a regular recording file");
        }
        long size = Files.size(file);
        if (size < HEADER_BYTES + 4 || size > HEADER_BYTES + 4L + MAX_JPEG_BYTES * 2L) {
            throw new IOException("Invalid recording frame size");
        }
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            if (in.readInt() != MAGIC) throw new IOException("Unsupported recording frame");
            long timestamp = in.readLong();
            int width = in.readInt();
            int height = in.readInt();
            int fps = in.readInt();
            int cleanLength = in.readInt();
            int hudLength = in.readInt();
            if (timestamp < 0 || timestamp > RecordingStore.MAX_DURATION_MILLIS
                    || width < 1 || width > MAX_CAPTURE_WIDTH || height < 1 || height > MAX_CAPTURE_HEIGHT
                    || fps < 1 || fps > 200 || cleanLength < 1 || cleanLength > MAX_JPEG_BYTES
                    || hudLength < 0 || hudLength > MAX_JPEG_BYTES
                    || size != HEADER_BYTES + 4L + cleanLength + hudLength) {
                throw new IOException("Invalid recording frame header");
            }
            return new Header(timestamp, width, height, fps, cleanLength, hudLength, size);
        }
    }

    static void verify(Path file, Header header) throws IOException { readPayload(file, header); }

    private static byte[] readPayload(Path file, Header header) throws IOException {
        if (Files.size(file) != header.fileSize || Files.isSymbolicLink(file)) throw new IOException("Frame changed on disk");
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length != header.fileSize) throw new IOException("Truncated recording frame");
        CRC32 checksum = new CRC32();
        checksum.update(bytes, 0, bytes.length - 4);
        int offset = bytes.length - 4;
        long expected = ((bytes[offset] & 255L) << 24) | ((bytes[offset + 1] & 255L) << 16)
                | ((bytes[offset + 2] & 255L) << 8) | (bytes[offset + 3] & 255L);
        if (checksum.getValue() != expected) throw new IOException("Recording frame checksum failed");
        return bytes;
    }

    static BufferedImage read(Path file, Header header, boolean includeHud) throws IOException {
        byte[] bytes = readPayload(file, header);
        if (includeHud && header.hudLength == 0) throw new IOException("This recording has no HUD track");
        int offset = HEADER_BYTES + (includeHud ? header.cleanLength : 0);
        int length = includeHud ? header.hudLength : header.cleanLength;
        try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes, offset, length))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Invalid JPEG recording frame");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                if (reader.getWidth(0) != header.width || reader.getHeight(0) != header.height) {
                    throw new IOException("Frame dimensions disagree with recording metadata");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        }
    }

    record Header(long timestamp, int width, int height, int fps, int cleanLength, int hudLength, long fileSize) { }
}
