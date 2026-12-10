package com.mentalfrostbyte.jello.util.client.recording;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

/** Classic indexed, video-only RIFF AVI with a Motion JPEG stream; no external encoder required. */
final class AviMjpegWriter implements AutoCloseable {
    static final long MAX_AVI_BYTES = 1_900_000_000L;
    static final int MAX_EXPORT_FRAMES = 1_000_000;
    static final int HEADER_BYTES = 224;
    private final RandomAccessFile file;
    private final int fps;
    private final int[] offsets;
    private final int[] lengths;
    private final long moviTypePosition;
    private int count;
    private int maximumFrameBytes;
    private boolean finished;

    AviMjpegWriter(Path path, int width, int height, int fps, long totalFrames) throws IOException {
        if (width < 1 || width > 3840 || height < 1 || height > 2160 || fps < 1 || fps > 200
                || totalFrames < 1 || totalFrames > MAX_EXPORT_FRAMES) throw new IllegalArgumentException("Invalid AVI output parameters");
        if (Files.isSymbolicLink(path) || Files.isSymbolicLink(path.getParent())) throw new IOException("Unsafe AVI output path");
        this.fps = fps;
        offsets = new int[(int) totalFrames];
        lengths = new int[(int) totalFrames];
        file = new RandomAccessFile(path.toFile(), "rw");
        try {
            file.setLength(0);
            fourcc("RIFF"); le32(0); fourcc("AVI ");
            fourcc("LIST"); le32(192); fourcc("hdrl");
            fourcc("avih"); le32(56);
            le32((int) Math.round(1_000_000.0 / fps));
            le32(0); le32(0); le32(0x10); // HASINDEX, one video stream, no audio.
            le32(0); le32(0); le32(1); le32(0);
            le32(width); le32(height);
            for (int i = 0; i < 4; i++) le32(0);
            fourcc("LIST"); le32(116); fourcc("strl");
            fourcc("strh"); le32(56);
            fourcc("vids"); fourcc("MJPG"); le32(0);
            le16(0); le16(0); le32(0);
            le32(1); le32(fps); le32(0); le32(0);
            le32(0); le32(-1); le32(0);
            le16(0); le16(0); le16(width); le16(height);
            fourcc("strf"); le32(40);
            le32(40); le32(width); le32(height);
            le16(1); le16(24); fourcc("MJPG");
            le32(width * height * 3); le32(0); le32(0); le32(0); le32(0);
            fourcc("LIST"); le32(0);
            moviTypePosition = file.getFilePointer();
            fourcc("movi");
            if (file.getFilePointer() != HEADER_BYTES) throw new IOException("Invalid internal AVI header size");
        } catch (IOException | RuntimeException failure) {
            file.close();
            throw failure;
        }
    }

    void append(byte[] jpeg) throws IOException {
        if (finished || count >= offsets.length) throw new IOException("AVI frame-count mismatch");
        if (jpeg.length < 2 || jpeg.length > FrameCodec.MAX_JPEG_BYTES
                || (jpeg[0] & 255) != 0xff || (jpeg[1] & 255) != 0xd8) throw new IOException("AVI frame is not JPEG");
        long chunkBytes = 8L + jpeg.length + (jpeg.length & 1);
        if (file.getFilePointer() + chunkBytes + 8L + offsets.length * 16L > MAX_AVI_BYTES) {
            throw new IOException("AVI export reached its 1.9 GB compatibility limit; shorten the clip or reduce dimensions/frame rate");
        }
        offsets[count] = (int) (file.getFilePointer() - moviTypePosition);
        lengths[count] = jpeg.length;
        fourcc("00dc"); le32(jpeg.length); file.write(jpeg);
        if ((jpeg.length & 1) != 0) file.write(0);
        count++;
        maximumFrameBytes = Math.max(maximumFrameBytes, jpeg.length);
    }

    void finish(BooleanSupplier cancelled) throws IOException {
        if (finished || count != offsets.length) throw new IOException("AVI has an incomplete frame sequence");
        long indexStart = file.getFilePointer();
        fourcc("idx1"); le32(count * 16);
        for (int i = 0; i < count; i++) {
            if ((i & 1023) == 0 && cancelled.getAsBoolean()) throw new InterruptedIOException("AVI export cancelled");
            fourcc("00dc"); le32(0x10); le32(offsets[i]); le32(lengths[i]);
        }
        if (cancelled.getAsBoolean()) throw new InterruptedIOException("AVI export cancelled");
        long end = file.getFilePointer();
        patch32(4, (int) (end - 8));
        patch32(36, (int) Math.min(Integer.MAX_VALUE, (long) maximumFrameBytes * fps));
        patch32(48, count);
        patch32(60, maximumFrameBytes);
        patch32(140, count);
        patch32(144, maximumFrameBytes);
        patch32(moviTypePosition - 4, (int) (indexStart - moviTypePosition));
        file.seek(end);
        file.getFD().sync();
        finished = true;
    }
    long length() throws IOException { return file.length(); }
    private void patch32(long position, int value) throws IOException { file.seek(position); le32(value); }
    private void fourcc(String value) throws IOException { file.writeBytes(value); }
    private void le16(int value) throws IOException { file.write(value); file.write(value >>> 8); }
    private void le32(int value) throws IOException {
        file.write(value); file.write(value >>> 8); file.write(value >>> 16); file.write(value >>> 24);
    }
    @Override public void close() throws IOException { file.close(); }
}
