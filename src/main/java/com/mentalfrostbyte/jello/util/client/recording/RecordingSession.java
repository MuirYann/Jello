package com.mentalfrostbyte.jello.util.client.recording;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** A bounded writer owns submitted frames, native encoders, and all disk IO. */
final class RecordingSession {
    static final int QUEUE_CAPACITY = 6;
    static final int LARGE_QUEUE_CAPACITY = 2;
    private final RecordingStore store;
    private final RecordingEntry original;
    private final Consumer<String> errors;
    private final CompletableFuture<EncoderCapabilities> detection;
    private final CaptureOptions options;
    private final ArrayBlockingQueue<Frame> queue;
    private final List<RecordingStore.FrameRef> frames = new ArrayList<>();
    private final List<KillTracker.Marker> kills = new ArrayList<>();
    private final Thread writer;
    private volatile boolean accepting = true;
    private volatile boolean finished;
    private volatile long stoppedDuration;
    private volatile long dropped;
    private volatile int writtenFrames;
    private volatile String encoderDescription;
    private long bytes;
    private long lastSubmitted = -1;

    /** Retains the JDK-only JPEG fixture/legacy path, without probing external tools. */
    RecordingSession(RecordingStore store, RecordingEntry original, Consumer<String> errors) {
        this(store, original, errors, null);
    }
    RecordingSession(RecordingStore store, RecordingEntry original, Consumer<String> errors,
                     CompletableFuture<EncoderCapabilities> detection) {
        this(store, original, errors, detection, CaptureOptions.DEFAULT);
    }
    RecordingSession(RecordingStore store, RecordingEntry original, Consumer<String> errors,
                     CompletableFuture<EncoderCapabilities> detection, CaptureOptions options) {
        this.store = store; this.original = original; this.errors = errors; this.detection = detection;
        this.options = java.util.Objects.requireNonNull(options, "options");
        // Bigger recordings cost far more per queued pair, so their bounded queue stays smaller.
        boolean large = (long) original.width * original.height > 1920L * 1080;
        queue = new ArrayBlockingQueue<>(large ? LARGE_QUEUE_CAPACITY : QUEUE_CAPACITY);
        encoderDescription = detection == null ? jpegDescription("Compatible JPEG capture") : "Detecting video encoder…";
        writer = new Thread(this::writeLoop, "sigma-recording-writer");
        writer.setDaemon(true); writer.start();
    }
    RecordingEntry original() { return original; }
    boolean isAccepting() { return accepting; }
    boolean isFinished() { return finished; }
    long droppedFrames() { return dropped; }
    int writtenFrames() { return writtenFrames; }
    String encoderDescription() { return encoderDescription; }
    boolean hasQueueCapacity() { return accepting && queue.remainingCapacity() > 0; }
    void noteDroppedFrame() { dropped++; }

    synchronized boolean submit(long timestamp, BufferedImage clean, BufferedImage hud) {
        return admit(new Frame(timestamp, clean, hud, null, null));
    }
    /** Ownership always transfers, including rejected submissions. */
    synchronized boolean submit(long timestamp, RawFrame clean, RawFrame hud) {
        return admit(new Frame(timestamp, null, null, clean, hud));
    }
    private boolean admit(Frame frame) {
        boolean submitted = false;
        try {
            if (!accepting || frame.timestamp <= lastSubmitted) return false;
            if (!frame.dimensions(original.width, original.height)) {
                errors.accept("Capture dimensions changed unexpectedly"); requestStop(frame.timestamp); return false;
            }
            if (frame.timestamp >= RecordingStore.MAX_DURATION_MILLIS || writtenFrames + queue.size() >= RecordingStore.MAX_FRAMES) {
                errors.accept("Recording reached the one-hour capture limit");
                requestStop(Math.min(frame.timestamp, RecordingStore.MAX_DURATION_MILLIS)); return false;
            }
            lastSubmitted = frame.timestamp;
            submitted = queue.offer(frame);
            if (!submitted) dropped++;
            return submitted;
        } finally { if (!submitted) frame.close(); }
    }
    synchronized void requestStop(long durationMillis) {
        stoppedDuration = Math.min(RecordingStore.MAX_DURATION_MILLIS, Math.max(stoppedDuration, durationMillis));
        accepting = false;
    }
    synchronized void addKill(KillTracker.Marker marker) { if (accepting && kills.size() < 10_000) kills.add(marker); }
    boolean awaitFinished(long timeoutMillis) throws InterruptedException { writer.join(timeoutMillis); return finished; }

    private String describe(EncoderCapabilities capabilities) {
        if (!capabilities.available()) return jpegDescription(capabilities.description());
        return capabilities.description() + (options.bitrateMbps() == 0 ? "" : " · " + options.bitrateMbps() + " Mbps target");
    }
    private static String jpegDescription(String detail) { return detail + "; video bitrate does not apply to JPEG capture"; }

    private EncoderCapabilities capabilities() {
        if (detection == null) return EncoderCapabilities.unavailable("Compatible JPEG capture");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(35);
        try {
            while (System.nanoTime() < deadline) {
                if (!accepting && queue.isEmpty()) return EncoderCapabilities.unavailable("Compatible JPEG capture");
                try { return detection.get(100, TimeUnit.MILLISECONDS); }
                catch (java.util.concurrent.TimeoutException retry) { }
            }
        } catch (Exception failure) { if (failure instanceof InterruptedException) Thread.currentThread().interrupt(); }
        return EncoderCapabilities.unavailable("Encoder detection unavailable; using compatible JPEG capture");
    }
    private void writeLoop() {
        FfmpegVideoWriter video = null;
        List<RecordingStore.FrameRef> committed = frames;
        try {
            EncoderCapabilities capabilities = capabilities();
            boolean initialized = false;
            while (accepting || !queue.isEmpty()) {
                Frame frame = queue.poll(100, TimeUnit.MILLISECONDS);
                if (frame == null) continue;
                try (frame) {
                    if (!initialized) {
                        if (capabilities.available()) capabilities = capabilities.forFormat(original.width, original.height, original.fps, 2, options.bitrateMbps());
                        encoderDescription = describe(capabilities);
                        if (capabilities.available()) {
                            try { video = new FfmpegVideoWriter(store, original, capabilities, options); }
                            catch (IOException startup) {
                                capabilities = capabilities.softwareFallback(original.width, original.height, original.fps, 2, options.bitrateMbps());
                                encoderDescription = describe(capabilities);
                                if (capabilities.available()) {
                                    try { video = new FfmpegVideoWriter(store, original, capabilities, options); }
                                    catch (IOException softwareStartup) { encoderDescription = jpegDescription("Compatible JPEG capture (video encoder could not start)"); }
                                }
                            }
                        }
                        initialized = true;
                    }
                    if (video != null) {
                        byte[] clean = frame.cleanPixels(), hud = frame.hudPixels();
                        try { video.append(frame.timestamp, clean, hud); }
                        catch (IOException failure) {
                            if (video.count() != 0) throw failure;
                            video.discardStartup(); video = null;
                            capabilities = capabilities.softwareFallback(original.width, original.height, original.fps, 2, options.bitrateMbps());
                            encoderDescription = describe(capabilities);
                            if (capabilities.available()) {
                                try {
                                    video = new FfmpegVideoWriter(store, original, capabilities, options);
                                    video.append(frame.timestamp, clean, hud);
                                } catch (IOException fallbackFailure) {
                                    if (video != null) { video.discardStartup(); video = null; }
                                    encoderDescription = jpegDescription("Compatible JPEG capture (video encoder could not start)");
                                }
                            }
                        }
                        if (video != null) { writtenFrames = video.count(); bytes = video.bytes(); }
                        else writeJpeg(frame);
                    } else writeJpeg(frame);
                }
            }
            if (video != null) {
                committed = video.finish(); bytes = video.bytes(); writtenFrames = committed.size();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); errors.accept("Recording writer was interrupted; committed frames were preserved");
        } catch (Exception failure) {
            boolean salvaged = false;
            if (video != null && video.count() > 0) {
                try {
                    committed = video.finishAfterStop(); bytes = video.bytes(); writtenFrames = committed.size(); salvaged = true;
                } catch (Exception incomplete) { failure.addSuppressed(incomplete); }
            }
            errors.accept("Recording stopped: " + message(failure) + (salvaged
                    ? "; completed video frames were saved" : "; partial video files were preserved if present"));
        } finally {
            accepting = false;
            Frame pending;
            while ((pending = queue.poll()) != null) pending.close();
            if (video != null) video.close();
            try { store.checkpoint(entry(true, committed), true, committed, bytes); }
            catch (Exception failure) { errors.accept("Frames were saved but metadata needs recovery: " + message(failure)); }
            finished = true;
        }
    }
    private void writeJpeg(Frame frame) throws IOException {
        byte[] clean = FrameCodec.jpeg(frame.cleanImage(), 0.86f);
        byte[] hud = FrameCodec.jpeg(frame.hudImage(), 0.86f);
        long size = FrameCodec.encodedSize(clean, hud);
        if (bytes > RecordingStore.MAX_RECORDING_BYTES - size) throw new IOException("Recording reached its 2 GiB disk limit");
        Path file = store.framePath(original.id, frames.size());
        if (Files.exists(file)) throw new IOException("Refusing to overwrite an existing recording frame");
        store.reserveBytes(size);
        boolean committed = false;
        try { FrameCodec.write(file, frame.timestamp, original.width, original.height, original.fps, clean, hud); committed = true; }
        finally { if (!committed) store.releaseBytes(size); }
        bytes += size;
        frames.add(new RecordingStore.FrameRef(file, new FrameCodec.Header(frame.timestamp,
                original.width, original.height, original.fps, clean.length, hud.length, size)));
        writtenFrames = frames.size();
        if (frames.size() % original.fps == 0) store.checkpoint(entry(false, frames), false, frames, bytes);
    }
    private synchronized RecordingEntry entry(boolean complete, List<RecordingStore.FrameRef> saved) {
        long lastFrameEnd = saved.isEmpty() ? 0 : saved.get(saved.size() - 1).header().timestamp() + (long) Math.ceil(1000.0 / original.fps);
        long duration = Math.min(RecordingStore.MAX_DURATION_MILLIS, complete ? Math.max(lastFrameEnd, stoppedDuration) : lastFrameEnd);
        List<Long> timestamps = new ArrayList<>(); Map<Long, String> names = new LinkedHashMap<>();
        for (KillTracker.Marker kill : kills) if (kill.timeMillis() <= duration) {
            timestamps.add(kill.timeMillis()); names.merge(kill.timeMillis(), kill.name(), (left, right) -> left + ", " + right);
        }
        return new RecordingEntry(original.id, original.name, original.server, original.createdAt, duration,
                original.width, original.height, original.fps, saved.size(), timestamps, names, true);
    }
    private static String message(Exception failure) { return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage(); }
    private record Frame(long timestamp, BufferedImage clean, BufferedImage hud, RawFrame rawClean, RawFrame rawHud) implements AutoCloseable {
        boolean dimensions(int width, int height) {
            if (rawClean != null && rawHud != null) return rawClean.width == width && rawClean.height == height && rawHud.width == width && rawHud.height == height;
            return clean != null && hud != null && clean.getWidth() == width && clean.getHeight() == height && hud.getWidth() == width && hud.getHeight() == height;
        }
        BufferedImage cleanImage() { return rawClean == null ? clean : rawClean.image(); }
        BufferedImage hudImage() { return rawHud == null ? hud : rawHud.image(); }
        byte[] cleanPixels() { return rawClean == null ? VideoFrameReader.bgra(clean) : rawClean.pixels; }
        byte[] hudPixels() { return rawHud == null ? VideoFrameReader.bgra(hud) : rawHud.pixels; }
        @Override public void close() { if (rawClean != null) rawClean.close(); if (rawHud != null) rawHud.close(); }
    }
}
