package com.mentalfrostbyte.jello.util.client.recording;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** One running export and one queued request. Decoded data is bounded to one current source frame. */
final class ExportEngine {
    private final RecordingStore store;
    private final Consumer<String> errors;
    private final Set<ExportJob> jobs = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), runnable -> {
                Thread thread = new Thread(runnable, "sigma-recording-export"); thread.setDaemon(true); return thread;
            });
    ExportEngine(RecordingStore store, Consumer<String> errors) { this.store = store; this.errors = errors; }

    ExportJob export(RecordingEntry entry, ClipTimeline timeline, ExportOptions options) {
        if (entry == null || timeline == null || options == null) throw new IllegalArgumentException("Choose a recording and export settings");
        ClipTimeline snapshot = timeline.copy();
        double count = Math.ceil(snapshot.exactOutputDurationMillis() * options.fps / 1000.0);
        ExportJob job = new ExportJob((long) count);
        if (!Double.isFinite(count) || count < 1 || count > AviMjpegWriter.MAX_EXPORT_FRAMES || snapshot.outMillis() > entry.durationMillis) {
            job.failed(new IOException("The edited clip is empty, outside the recording, or exceeds 1,000,000 output frames")); return job;
        }
        jobs.add(job);
        try { executor.execute(new Task(entry, snapshot, options, job)); }
        catch (RejectedExecutionException rejected) { jobs.remove(job); job.failed(new IOException("The export queue is full; wait for an export to finish")); }
        return job;
    }
    boolean isBusy() { return !jobs.isEmpty(); }
    void shutdown() {
        for (ExportJob job : jobs) job.cancel();
        for (Runnable runnable : executor.shutdownNow()) if (runnable instanceof Task task) { task.job.cancelled(); jobs.remove(task.job); }
    }
    boolean awaitFinished(long timeoutMillis) throws InterruptedException { return executor.awaitTermination(timeoutMillis, TimeUnit.MILLISECONDS); }

    private final class Task implements Runnable {
        private final RecordingEntry entry;
        private final ClipTimeline timeline;
        private final ExportOptions options;
        private final ExportJob job;
        private long reserved;
        Task(RecordingEntry entry, ClipTimeline timeline, ExportOptions options, ExportJob job) {
            this.entry = entry; this.timeline = timeline; this.options = options; this.job = job;
        }
        private EncoderCapabilities encoder() throws Exception {
            if (options.format == ExportOptions.Format.AVI_MJPEG || (options.width & 1) != 0 || (options.height & 1) != 0) return null;
            java.util.concurrent.CompletableFuture<EncoderCapabilities> preparing = EncoderCapabilities.detectAsync(store.directory(), "");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(EncoderCapabilities.PREPARATION_TIMEOUT_SECONDS);
            EncoderCapabilities capabilities;
            while (true) {
                if (job.isCancellationRequested()) return null;
                if (System.nanoTime() >= deadline) throw new IOException("FFmpeg preparation timed out: " + EncoderCapabilities.status(store.directory()));
                try { capabilities = preparing.get(100, TimeUnit.MILLISECONDS); break; }
                catch (java.util.concurrent.TimeoutException waiting) { /* Keep cancellation responsive during setup. */ }
            }
            if (capabilities.available()) capabilities = capabilities.forFormat(options.width, options.height, options.fps, 1);
            if (!capabilities.available() && options.format == ExportOptions.Format.MP4_H264) throw new IOException(capabilities.description());
            return capabilities.available() ? capabilities : null;
        }
        private void reserve(long count) throws IOException { store.reserveBytes(count); reserved += count; }
        private void account(Path output) throws IOException {
            long size = Files.size(output);
            if (size > reserved) reserve(size - reserved);
        }
        @Override public void run() {
            Path temporary = null;
            long publishedSize = 0;
            boolean published = false;
            Exception problem = null;
            try {
                if (job.isCancellationRequested()) return;
                job.running();
                List<RecordingStore.FrameRef> sourceFrames = store.frames(entry);
                if (sourceFrames.isEmpty()) throw new IOException("The selected recording contains no saved frames");
                if (options.includeHud && !entry.hasHud) throw new IOException("This recording has no HUD/GUI track");
                EncoderCapabilities capabilities = encoder();
                if (job.isCancellationRequested()) return;
                boolean mp4 = capabilities != null;
                Path directory = store.exportsDirectory();
                String outputName = RecordingStore.validateName(entry.name) + " - " + UUID.randomUUID() + (mp4 ? ".mp4" : ".avi");
                Path output = directory.resolve(outputName).toAbsolutePath().normalize();
                if (!output.getParent().equals(directory) || Files.exists(output)) throw new IOException("Export path collision");
                temporary = Files.createTempFile(directory, ".recording-export-", ".part");
                try (SourceReader source = new SourceReader(options)) {
                    if (mp4) writeMp4(temporary, capabilities, sourceFrames, source);
                    else writeAvi(temporary, sourceFrames, source);
                }
                if (job.isCancellationRequested()) return;
                publishedSize = Files.size(temporary);
                if (job.publish(temporary, output)) published = true;
            } catch (Exception failure) { problem = failure; }
            finally {
                if (temporary != null && !published) {
                    try { Files.deleteIfExists(temporary); }
                    catch (IOException cleanup) { errors.accept("Could not remove interrupted export: " + cleanup.getMessage()); }
                }
                store.releaseBytes(published ? Math.max(0, reserved - publishedSize) : reserved);
                jobs.remove(job);
                if (!published) {
                    if (job.isCancellationRequested()) job.cancelled();
                    else if (problem != null) { job.failed(problem); errors.accept("Export failed: " + job.error()); }
                }
            }
        }
        private RecordingStore.FrameRef sample(List<RecordingStore.FrameRef> frames, long index) {
            // Use captured PTS, not the dense video stream's frame rate, when holding dropped samples.
            return RecordingStore.frameAt(frames, timeline.sourceTimeAt(index * 1000.0 / options.fps));
        }
        private void writeAvi(Path temporary, List<RecordingStore.FrameRef> frames, SourceReader source) throws IOException {
            reserve(AviMjpegWriter.HEADER_BYTES + 8L + job.totalFrames() * 16L);
            try (AviMjpegWriter avi = new AviMjpegWriter(temporary, options.width, options.height, options.fps, job.totalFrames())) {
                for (long index = 0; index < job.totalFrames(); index++) {
                    if (job.isCancellationRequested()) return;
                    byte[] jpeg = source.jpeg(sample(frames, index));
                    if (job.isCancellationRequested()) return;
                    reserve(8L + jpeg.length + (jpeg.length & 1)); avi.append(jpeg); job.frameWritten();
                }
                avi.finish(job::isCancellationRequested);
            }
        }
        private void writeMp4(Path temporary, EncoderCapabilities capabilities, List<RecordingStore.FrameRef> frames, SourceReader source) throws IOException {
            try (FfmpegProcess encoder = new FfmpegProcess(capabilities.encodeCommand(options.width, options.height, options.fps, temporary, true), false)) {
                encoder.abortWhen(job::isCancellationRequested);
                for (long index = 0; index < job.totalFrames(); index++) {
                    if (job.isCancellationRequested()) return;
                    encoder.input().write(source.pixels(sample(frames, index)));
                    if ((index + 1) % Math.min(30, options.fps) == 0) account(temporary);
                    job.frameWritten();
                }
                encoder.finish(Duration.ofSeconds(15)); account(temporary);
            }
        }
    }
    private final class SourceReader implements AutoCloseable {
        private final ExportOptions options;
        private RecordingStore.FrameRef previous;
        private VideoFrameReader video;
        private BufferedImage image;
        private byte[] pixels, jpeg;
        SourceReader(ExportOptions options) { this.options = options; }
        private void select(RecordingStore.FrameRef frame) {
            if (previous != null && previous.path().equals(frame.path()) && previous.videoIndex() == frame.videoIndex()) return;
            previous = frame; image = null; pixels = null; jpeg = null;
        }
        byte[] pixels(RecordingStore.FrameRef frame) throws IOException {
            select(frame);
            if (pixels == null) {
                if (frame.isVideo()) {
                    if (video == null) video = new VideoFrameReader(store, options.width, options.height);
                    pixels = video.read(frame, options.includeHud);
                } else pixels = VideoFrameReader.bgra(image(frame));
            }
            return pixels;
        }
        BufferedImage image(RecordingStore.FrameRef frame) throws IOException {
            select(frame);
            if (image == null) image = frame.isVideo() ? VideoFrameReader.image(pixels(frame), options.width, options.height)
                    : resize(FrameCodec.read(frame.path(), frame.header(), options.includeHud), options.width, options.height);
            return image;
        }
        byte[] jpeg(RecordingStore.FrameRef frame) throws IOException {
            select(frame);
            if (jpeg == null) jpeg = FrameCodec.jpeg(image(frame), .90f);
            return jpeg;
        }
        @Override public void close() { if (video != null) video.close(); }
    }
    private static BufferedImage resize(BufferedImage source, int width, int height) {
        if (source.getWidth() == width && source.getHeight() == height && source.getType() == BufferedImage.TYPE_INT_RGB) return source;
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally { graphics.dispose(); }
        return result;
    }
}
