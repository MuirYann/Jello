package com.mentalfrostbyte.jello.util.client.recording;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Explicit opt-in FFmpeg round trip. No game, Maven build, settings, or user recording is involved. */
public final class RecordingFfmpegCheck {
    private static int assertions;
    public static void main(String[] args) throws Exception {
        if (args.length != 1 || !Files.isRegularFile(Path.of(args[0]))) throw new IllegalArgumentException("Pass the isolated test ffmpeg executable");
        System.setProperty("sigma.ffmpeg", Path.of(args[0]).toAbsolutePath().normalize().toString());
        Path root = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "recording-ffmpeg-check-");
        List<String> errors = new ArrayList<>();
        RecordingStore store = new RecordingStore(root.resolve("library"), errors::add);
        EncoderCapabilities capabilities = EncoderCapabilities.detectAsync(store.directory(), "NVIDIA").get(35, TimeUnit.SECONDS);
        require(capabilities.available(), "a real H.264 encode probe succeeds");
        System.out.println("Selected encoder: " + capabilities.description());
        for (int fps : new int[]{144, 165, 200}) roundTrip(store, capabilities, fps);
        require(errors.isEmpty(), "no storage/encoding errors: " + errors);
        store.closeReaders();
        System.out.println("PASSED: " + assertions + " FFmpeg recording assertions; isolated fixtures: " + root);
    }
    private static void roundTrip(RecordingStore store, EncoderCapabilities capabilities, int fps) throws Exception {
        RecordingEntry initial = store.create("synthetic", System.currentTimeMillis(), 64, 48, fps);
        List<String> errors = new ArrayList<>();
        RecordingSession session = new RecordingSession(store, initial, errors::add, CompletableFuture.completedFuture(capabilities));
        for (int index = 0; index < 12; index++) {
            CountDownLatch released = new CountDownLatch(2);
            RawFrame clean = new RawFrame(64, 48, pixels(index), released::countDown);
            RawFrame hud = new RawFrame(64, 48, pixels(index + 1), released::countDown);
            require(session.submit(index * 100L, clean, hud), "raw admission " + fps + "/" + index);
            require(released.await(20, TimeUnit.SECONDS), "raw ownership returned " + fps + "/" + index);
        }
        session.requestStop(1200);
        require(session.awaitFinished(20_000), "dual video writer finalizes " + fps);
        require(errors.isEmpty(), "dual video encoding succeeds: " + errors);
        RecordingEntry entry = store.list().stream().filter(e -> e.id().equals(initial.id())).findFirst().orElseThrow();
        require(entry.frameCount() == 12 && entry.durationMillis() == 1200 && entry.fps() == fps, "external timing metadata preserved " + fps);
        require(store.frames(entry).get(0).isVideo(), "FFmpeg video storage selected " + fps);
        for (int index : new int[]{0, 1, 11, 3, 9, 0, 7, 2}) {
            require(dominant(store.readFrame(entry, index * 100L, false)) == index % 3, "nonstandard FPS random seek " + fps + "/" + index);
            require(dominant(store.readFrame(entry, index * 100L, true)) == (index + 1) % 3, "HUD track seek " + fps + "/" + index);
        }
        require(dominant(store.readFrame(entry, 750, false)) == 7 % 3, "dropped-sample gap holds predecessor " + fps);
        if (fps == 165) {
            ClipTimeline timeline = new ClipTimeline(entry.durationMillis());
            timeline.setBounds(100, 1000); timeline.addRemovedRange(300, 500); timeline.setSpeed(2);
            ExportEngine exports = new ExportEngine(store, errors::add);
            try {
                ExportJob job = exports.export(entry, timeline, new ExportOptions(64, 48, 20, false, ExportOptions.Format.MP4_H264));
                await(job);
                require(job.state() == ExportJob.State.COMPLETED && job.framesDone() == 7 && job.output().toString().endsWith(".mp4"), "MP4 trim/cut/speed export completes: " + job.error());
                int[] expected = {1, 2, 5, 6, 7, 8, 9};
                try (VideoFrameReader reader = new VideoFrameReader(store, 64, 48)) {
                    for (int index = 0; index < expected.length; index++) {
                        RecordingStore.FrameRef frame = new RecordingStore.FrameRef(job.output(), new FrameCodec.Header(index * 50L, 64, 48, 20, 1, 1, 0), index);
                        require(dominant(reader.image(frame, false)) == expected[index] % 3, "MP4 frame honors real capture PTS " + index);
                    }
                }
                ExportJob avi = exports.export(entry, new ClipTimeline(entry.durationMillis()), new ExportOptions(63, 47, 10, true));
                await(avi);
                require(avi.state() == ExportJob.State.COMPLETED && avi.output().toString().endsWith(".avi"), "legacy odd-size AVI exports a video source");
            } finally { exports.shutdown(); require(exports.awaitFinished(10_000), "export worker stops"); }
        }
        store.closeReaders();
        RecordingStore reopened = new RecordingStore(store.directory(), errors::add);
        RecordingEntry recovered = reopened.list().stream().filter(e -> e.id().equals(entry.id())).findFirst().orElseThrow();
        require(recovered.frameCount() == 12 && dominant(reopened.readFrame(recovered, 1000, false)) == 1, "video index reload and decode " + fps);
        reopened.closeReaders();
    }
    private static byte[] pixels(int index) {
        BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color[]{Color.RED, Color.GREEN, Color.BLUE}[index % 3]); graphics.fillRect(0, 0, 64, 48); graphics.dispose();
        return VideoFrameReader.bgra(image);
    }
    private static int dominant(BufferedImage image) {
        int color = image.getRGB(image.getWidth() / 2, image.getHeight() / 2), red = color >>> 16 & 255, green = color >>> 8 & 255, blue = color & 255;
        return red > green && red > blue ? 0 : green > blue ? 1 : 2;
    }
    private static void await(ExportJob job) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(35);
        while (!job.isDone() && System.nanoTime() < deadline) java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
        require(job.isDone(), "export meets bounded deadline");
    }
    private static void require(boolean condition, String message) {
        assertions++; if (!condition) throw new AssertionError(message);
    }
}
