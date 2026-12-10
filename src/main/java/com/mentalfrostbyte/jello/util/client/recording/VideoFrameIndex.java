package com.mentalfrostbyte.jello.util.client.recording;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.AbstractList;
import java.util.List;
import java.util.RandomAccess;
import java.util.zip.CRC32;

/** Capture PTS are independent of the dense CFR frame numbers in the two H.264 tracks. */
final class VideoFrameIndex {
    private static final int MAGIC = 0x4a564931; // JVI1
    private static final int HEADER_BYTES = 20;
    static final String INDEX = "video.idx";
    static final String CLEAN = "clean.mkv";
    static final String HUD = "hud.mkv";
    private VideoFrameIndex() { }

    static void write(Path path, int width, int height, int fps, long[] times, int count) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(HEADER_BYTES + count * 8 + 4);
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeInt(MAGIC); output.writeInt(width); output.writeInt(height); output.writeInt(fps); output.writeInt(count);
        for (int index = 0; index < count; index++) output.writeLong(times[index]);
        output.flush();
        CRC32 crc = new CRC32();
        crc.update(bytes.toByteArray());
        output.writeInt((int) crc.getValue()); output.flush();
        AtomicFiles.write(path, stream -> bytes.writeTo(stream));
    }
    static Frames read(Path index, Path clean, Path hud) throws IOException {
        if (!regular(index) || !regular(clean) || !regular(hud)) throw new IOException("Incomplete video tracks or index; partial files were preserved");
        long length = Files.size(index);
        if (length < HEADER_BYTES + 4L || length > HEADER_BYTES + RecordingStore.MAX_FRAMES * 8L + 4) {
            throw new IOException("Invalid video timestamp index size");
        }
        byte[] bytes = Files.readAllBytes(index);
        CRC32 crc = new CRC32(); crc.update(bytes, 0, bytes.length - 4);
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (input.readInt() != MAGIC) throw new IOException("Unsupported video timestamp index");
            int width = input.readInt(), height = input.readInt(), fps = input.readInt(), count = input.readInt();
            if (width < 1 || width > FrameCodec.MAX_CAPTURE_WIDTH || height < 1 || height > FrameCodec.MAX_CAPTURE_HEIGHT
                    || fps < 1 || fps > 200 || count < 1 || count > RecordingStore.MAX_FRAMES
                    || bytes.length != HEADER_BYTES + count * 8L + 4) throw new IOException("Invalid video timestamp index values");
            long[] timestamps = new long[count];
            long previous = -1;
            for (int frame = 0; frame < count; frame++) {
                long time = input.readLong();
                if (time <= previous || time > RecordingStore.MAX_DURATION_MILLIS) throw new IOException("Invalid video timestamp ordering");
                timestamps[frame] = time; previous = time;
            }
            if ((input.readInt() & 0xffffffffL) != crc.getValue()) throw new IOException("Video timestamp index checksum failed");
            if (Files.size(clean) < 32 || Files.size(hud) < 32) throw new IOException("Video track is empty");
            return new Frames(clean, hud, width, height, fps, timestamps);
        }
    }
    private static boolean regular(Path path) { return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(path); }

    /** A primitive PTS array avoids retaining hundreds of thousands of FrameRef/Header objects. */
    static final class Frames extends AbstractList<RecordingStore.FrameRef> implements RandomAccess {
        final Path clean, hud;
        final int width, height, fps;
        private final long[] timestamps;
        Frames(Path clean, Path hud, int width, int height, int fps, long[] timestamps) {
            this.clean = clean; this.hud = hud; this.width = width; this.height = height; this.fps = fps; this.timestamps = timestamps;
        }
        @Override public RecordingStore.FrameRef get(int index) {
            if (index < 0 || index >= timestamps.length) throw new IndexOutOfBoundsException(index);
            return new RecordingStore.FrameRef(clean, new FrameCodec.Header(timestamps[index], width, height, fps, 1, 1, 0), index);
        }
        @Override public int size() { return timestamps.length; }
    }
}
