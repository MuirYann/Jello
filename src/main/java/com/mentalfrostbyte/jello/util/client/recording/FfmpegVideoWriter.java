package com.mentalfrostbyte.jello.util.client.recording;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Arrays;

/** Two bounded stdin streams; all blocking native IO belongs to the recording writer thread. */
final class FfmpegVideoWriter implements AutoCloseable {
    private final RecordingStore store;
    private final RecordingEntry entry;
    private final Path cleanPart, hudPart, timesPart;
    private final FfmpegProcess clean, hud;
    private final PairedFrameWriter pipes;
    private final DataOutputStream journal;
    private long[] timestamps = new long[256];
    private int count;
    private long reserved;
    private boolean complete;

    FfmpegVideoWriter(RecordingStore store, RecordingEntry entry, EncoderCapabilities capabilities) throws IOException {
        this(store, entry, capabilities, CaptureOptions.DEFAULT);
    }
    FfmpegVideoWriter(RecordingStore store, RecordingEntry entry, EncoderCapabilities capabilities, CaptureOptions options) throws IOException {
        int bitrateKbps = java.util.Objects.requireNonNull(options, "options").bitrateKbps();
        this.store = store; this.entry = entry;
        cleanPart = store.videoPath(entry.id, ".clean.mkv.part");
        hudPart = store.videoPath(entry.id, ".hud.mkv.part");
        timesPart = store.videoPath(entry.id, ".video-times.part");
        for (Path path : new Path[]{cleanPart, hudPart, timesPart}) {
            if (Files.exists(path)) throw new IOException("Refusing to overwrite an existing partial recording");
        }
        FfmpegProcess first = null, second = null;
        DataOutputStream pendingJournal = null;
        try {
            pendingJournal = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(timesPart, StandardOpenOption.CREATE_NEW)));
            first = new FfmpegProcess(capabilities.encodeCommand(entry.width, entry.height, entry.fps, cleanPart, false, bitrateKbps), false);
            second = new FfmpegProcess(capabilities.encodeCommand(entry.width, entry.height, entry.fps, hudPart, false, bitrateKbps), false);
            clean = first; hud = second; journal = pendingJournal;
            pipes = new PairedFrameWriter(clean.input(), hud.input(), () -> { clean.close(); hud.close(); });
        } catch (IOException | RuntimeException failure) {
            if (first != null) first.close();
            if (second != null) second.close();
            if (pendingJournal != null) try { pendingJournal.close(); } catch (IOException ignored) { }
            for (Path path : new Path[]{cleanPart, hudPart, timesPart}) Files.deleteIfExists(path);
            throw failure;
        }
    }
    void append(long timestamp, byte[] cleanPixels, byte[] hudPixels) throws IOException {
        if (complete || count >= RecordingStore.MAX_FRAMES) throw new IOException("Video recording frame limit reached");
        int bytes = Math.multiplyExact(Math.multiplyExact(entry.width, entry.height), 4);
        if (cleanPixels.length != bytes || hudPixels.length != bytes) throw new IOException("Invalid BGRA frame size");
        if (!clean.isAlive()) throw clean.failure("The clean video encoder stopped");
        if (!hud.isAlive()) throw hud.failure("The HUD video encoder stopped");
        pipes.write(cleanPixels, hudPixels);
        if (count == timestamps.length) timestamps = Arrays.copyOf(timestamps, Math.min(RecordingStore.MAX_FRAMES, timestamps.length * 2));
        timestamps[count++] = timestamp;
        journal.writeLong(timestamp);
        if (count % Math.min(30, entry.fps) == 0) { journal.flush(); account(); }
    }
    int count() { return count; }
    long lastTimestamp() { return count == 0 ? 0 : timestamps[count - 1]; }
    long bytes() { return reserved; }
    private void account() throws IOException { account(true); }
    private void account(boolean enforceRecordingLimit) throws IOException {
        long size = size(cleanPart) + size(hudPart) + size(timesPart);
        if (enforceRecordingLimit && size > RecordingStore.MAX_RECORDING_BYTES) throw new IOException("Recording reached its 2 GiB disk limit");
        if (size > reserved) { store.reserveBytes(size - reserved); reserved = size; }
    }
    private static long size(Path path) throws IOException { return Files.exists(path) ? Files.size(path) : 0; }
    VideoFrameIndex.Frames finish() throws IOException { return finish(false); }
    VideoFrameIndex.Frames finishAfterStop() throws IOException { return finish(true); }
    private VideoFrameIndex.Frames finish(boolean stoppedOnError) throws IOException {
        if (count == 0) throw new IOException("The video recording contains no captured frames");
        // Both encoders must finish successfully before any complete index is published.
        clean.finish(Duration.ofSeconds(15)); hud.finish(Duration.ofSeconds(15));
        journal.close(); account(!stoppedOnError);
        Path cleanOutput = store.videoPath(entry.id, VideoFrameIndex.CLEAN);
        Path hudOutput = store.videoPath(entry.id, VideoFrameIndex.HUD);
        Path indexOutput = store.videoPath(entry.id, VideoFrameIndex.INDEX);
        if (Files.exists(cleanOutput) || Files.exists(hudOutput) || Files.exists(indexOutput)) throw new IOException("Video output path collision");
        AtomicFiles.publish(cleanPart, cleanOutput); AtomicFiles.publish(hudPart, hudOutput);
        long indexBytes = 24L + count * 8L;
        store.reserveBytes(indexBytes); reserved += indexBytes;
        VideoFrameIndex.write(indexOutput, entry.width, entry.height, entry.fps, timestamps, count);
        long journalBytes = size(timesPart);
        Files.deleteIfExists(timesPart); store.releaseBytes(journalBytes); reserved -= journalBytes;
        complete = true;
        return VideoFrameIndex.read(indexOutput, cleanOutput, hudOutput);
    }
    /** Only used before any frame is accepted, allowing a failed hardware startup to use software. */
    void discardStartup() throws IOException {
        close();
        if (count > 0) throw new IOException("Cannot discard an active recording");
        for (Path path : new Path[]{cleanPart, hudPart, timesPart}) Files.deleteIfExists(path);
        store.releaseBytes(reserved); reserved = 0;
    }
    @Override public void close() {
        clean.close(); hud.close(); pipes.close();
        try { journal.close(); } catch (IOException ignored) { }
        // Failed/interrupted MKV and the timestamp journal remain available for manual salvage.
    }
}
