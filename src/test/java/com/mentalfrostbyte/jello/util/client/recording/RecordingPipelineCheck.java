package com.mentalfrostbyte.jello.util.client.recording;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** JDK-only regressions for pacing, startup backpressure, paired pipes and bounded trusted bootstrap. */
public final class RecordingPipelineCheck {
    private static int assertions;
    private static Path fixtures;

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--trickle")) {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < until) { System.out.print('x'); System.out.flush(); Thread.sleep(20); }
            return;
        }
        Files.createDirectories(Path.of("target"));
        fixtures = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "recording-pipeline-check-");
        pacing();
        parallelPipes();
        unfinishedPreparation();
        processDeadline();
        bootstrapBounds();
        if (args.length == 1) verifiedArchive(Path.of(args[0]));
        else if (args.length != 0) throw new IllegalArgumentException("Optionally pass the pinned FFmpeg 9.1 essentials ZIP");
        System.out.println("PASSED: " + assertions + " recording pipeline assertions; fixtures: " + fixtures);
    }

    private static void pacing() {
        for (int fps : new int[]{30, 60, 144, 165, 200}) {
            long interval = 1_000_000_000L / fps, origin = 5_000_000_000L;
            CaptureClock clock = new CaptureClock(fps, origin);
            int captures = 0, legacy = 0;
            long legacyNext = origin;
            for (int frame = 0; frame < 600; frame++) {
                long now = origin + frame * interval + (frame % 2 == 0 ? 0 : -interval / 20);
                if (clock.due(now)) captures++;
                if (now >= legacyNext) {
                    legacyNext += ((now - legacyNext) / interval + 1) * interval;
                    legacy++;
                }
            }
            check(captures == 600, "render jitter does not discard equal-rate samples at " + fps + " FPS");
            check(legacy == 300, "fixture reproduces previous half-rate sampling at " + fps + " FPS (legacy=" + legacy + ")");
            System.out.println("Equal-rate pacing " + fps + " FPS with 5% alternating jitter: old=" + legacy + "/600, fixed=" + captures + "/600");
        }
        CaptureClock highSource = new CaptureClock(60, 0);
        int captures = 0;
        for (int frame = 0; frame < 2400; frame++) if (highSource.due(frame * 1_000_000_000L / 240)) captures++;
        check(captures >= 599 && captures <= 601, "240 FPS source stays bounded at the requested 60 FPS (" + captures + ")");
        CaptureClock lowSource = new CaptureClock(200, 0);
        for (int frame = 0; frame < 60; frame++) check(lowSource.due(frame * 1_000_000_000L / 30), "slow source never creates duplicate samples");
        CaptureClock paused = new CaptureClock(60, 0);
        check(paused.due(0) && paused.due(TimeUnit.SECONDS.toNanos(10)), "capture resumes after a pause");
        check(!paused.due(TimeUnit.SECONDS.toNanos(10)), "resume never emits catch-up duplicates");
    }

    private static void parallelPipes() throws Exception {
        CountDownLatch bothWriting = new CountDownLatch(2);
        AtomicInteger writes = new AtomicInteger();
        byte[] clean = new byte[]{1, 2, 3}, hud = new byte[]{4, 5, 6};
        OutputStream first = rendezvous(bothWriting, writes, clean), second = rendezvous(bothWriting, writes, hud);
        try (PairedFrameWriter writer = new PairedFrameWriter(first, second, () -> { })) {
            writer.write(clean, hud);
            check(writes.get() == 2, "both pipes run concurrently and complete before releasing the pair");
        }
        AtomicInteger aborts = new AtomicInteger();
        try (PairedFrameWriter writer = new PairedFrameWriter(OutputStream.nullOutputStream(), new OutputStream() {
            @Override public void write(int value) throws IOException { throw new IOException("isolated failed HUD pipe"); }
            @Override public void write(byte[] pixels, int off, int len) throws IOException { throw new IOException("isolated failed HUD pipe"); }
        }, aborts::incrementAndGet)) {
            expect(IOException.class, () -> writer.write(clean, hud));
            check(aborts.get() == 1, "one failed track aborts both tracks and reports the cause");
        }
    }

    private static OutputStream rendezvous(CountDownLatch both, AtomicInteger writes, byte[] expected) {
        return new OutputStream() {
            @Override public void write(int value) { throw new AssertionError("Unexpected byte-at-a-time pipe write"); }
            @Override public void write(byte[] pixels, int offset, int length) throws IOException {
                if (pixels != expected || offset != 0 || length != expected.length) throw new IOException("Lost raw-frame ownership");
                both.countDown();
                try { if (!both.await(2, TimeUnit.SECONDS)) throw new IOException("Track writes were serialized"); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IOException(interrupted); }
                writes.incrementAndGet();
            }
        };
    }

    private static void unfinishedPreparation() throws Exception {
        List<String> errors = new ArrayList<>();
        RecordingStore store = new RecordingStore(fixtures.resolve("startup"), errors::add);
        RecordingEntry entry = store.create("Pending preparation", System.currentTimeMillis(), 64, 48, 60);
        CompletableFuture<EncoderCapabilities> pending = new CompletableFuture<>();
        RecordingSession session = new RecordingSession(store, entry, errors::add, pending, new CaptureOptions(64, 48, 60, 16000));
        BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
        check(session.submit(0, image, image), "legacy caller can submit while preparation is unfinished");
        session.requestStop(100);
        check(session.awaitFinished(2000), "unfinished preparation never stalls the bounded frame writer");
        check(session.writtenFrames() == 1 && errors.isEmpty() && !pending.isDone(), "startup fallback saves frames without blocking or cancelling shared setup");
        store.closeReaders();
    }

    private static void processDeadline() throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        if (!Files.isRegularFile(java)) java = java.resolveSibling("java");
        List<String> command = List.of(java.toString(), "-cp", System.getProperty("java.class.path"), RecordingPipelineCheck.class.getName(), "--trickle");
        long started = System.nanoTime();
        expect(IOException.class, () -> FfmpegProcess.capture(command, Duration.ofMillis(400)));
        check(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(3), "continuous small output cannot extend a command's total deadline");
    }

    private static void bootstrapBounds() throws Exception {
        FfmpegBootstrap.validateDownloadUri(FfmpegBootstrap.DOWNLOAD);
        for (String unsafe : List.of("http://github.com/file", "https://evil.invalid/ffmpeg.zip", "https://github.com@evil.invalid/file",
                "https://github.com:8443/file", "https://github.com/file#fragment", "file:///ffmpeg.zip")) {
            expect(IOException.class, () -> FfmpegBootstrap.validateDownloadUri(URI.create(unsafe)));
        }
        for (String unsafe : List.of("../ffmpeg.exe", "/ffmpeg.exe", "C:/ffmpeg.exe", "a/../../evil", "a\\ffmpeg.exe", "a//file", "./file")) {
            expect(IOException.class, () -> FfmpegBootstrap.validateEntryName(unsafe));
        }
        FfmpegBootstrap.validateEntryName("ffmpeg-9.1-essentials_build/bin/ffmpeg.exe");
        expect(IOException.class, () -> FfmpegBootstrap.copyBounded(new ByteArrayInputStream(new byte[11]), new ByteArrayOutputStream(), 10, 0, null));
        expect(IOException.class, () -> FfmpegBootstrap.copyBounded(new ByteArrayInputStream(new byte[1]), new ByteArrayOutputStream(), 10, System.nanoTime() - 1, null));
        ByteArrayOutputStream bounded = new ByteArrayOutputStream();
        check(FfmpegBootstrap.copyBounded(new ByteArrayInputStream(new byte[10]), bounded, 10, 0, null) == 10 && bounded.size() == 10, "exact download/extraction limit is supported");
        Path stage = Files.createDirectory(fixtures.resolve("safe-stage"));
        Path safe = zip("safe.zip", List.of("ffmpeg-9.1-essentials_build/bin/ffmpeg.exe", "ffmpeg-9.1-essentials_build/LICENSE", "ffmpeg-9.1-essentials_build/README.txt"));
        FfmpegBootstrap.extract(safe, stage);
        check(Files.readString(stage.resolve("ffmpeg.exe")).equals("fixture") && Files.exists(stage.resolve("LICENSE")), "only the fixed executable/license/readme names are extracted");
        try (var files = Files.list(stage)) { check(files.count() == 3, "archive extraction creates no nested or unexpected files"); }
        FfmpegBootstrap.verifyHash(stage.resolve("ffmpeg.exe"), sha("fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8)), 100);
        expect(IOException.class, () -> FfmpegBootstrap.verifyHash(stage.resolve("ffmpeg.exe"), "0".repeat(64), 100));
        expect(IOException.class, () -> FfmpegBootstrap.verifyHash(stage.resolve("ffmpeg.exe"), FfmpegBootstrap.EXECUTABLE_SHA256, 1));
        for (String name : List.of("../escaped.exe", "a/../../escaped.exe", "C:/escaped.exe", "a\\escaped.exe")) {
            Path archive = zip("unsafe-" + assertions + ".zip", List.of(name));
            Path target = Files.createTempDirectory(fixtures, "unsafe-stage-");
            expect(IOException.class, () -> FfmpegBootstrap.extract(archive, target));
        }
        check(!Files.exists(fixtures.resolve("escaped.exe")), "unsafe archives cannot escape the private staging directory");
        Path missingLicense = zip("missing-license.zip", List.of("ffmpeg-9.1-essentials_build/bin/ffmpeg.exe"));
        expect(IOException.class, () -> FfmpegBootstrap.extract(missingLicense, Files.createTempDirectory(fixtures, "missing-license-")));
        Path occupied = Files.createDirectory(fixtures.resolve("occupied"));
        Files.writeString(occupied.resolve("user-file"), "preserved");
        Path pending = Files.createTempDirectory(fixtures, "stage-");
        expect(IOException.class, () -> FfmpegBootstrap.installArchive(safe, pending, occupied, sha(Files.readAllBytes(safe)), FfmpegBootstrap.EXECUTABLE_SHA256, ignored -> { }));
        check(Files.readString(occupied.resolve("user-file")).equals("preserved"), "automatic installation never overwrites existing user files");
        Path destination = fixtures.resolve("bad-hash-destination");
        expect(IOException.class, () -> FfmpegBootstrap.installArchive(safe, pending, destination, "0".repeat(64), FfmpegBootstrap.EXECUTABLE_SHA256, ignored -> { }));
        check(!Files.exists(destination), "hash failure never publishes or executes an installation");
    }

    private static void verifiedArchive(Path archive) throws Exception {
        Path stage = Files.createTempDirectory(fixtures, "verified-stage-");
        Path output = fixtures.resolve("ffmpeg-9.1-win64");
        FfmpegBootstrap.installArchive(archive.toAbsolutePath(), stage, output, FfmpegBootstrap.ARCHIVE_SHA256, FfmpegBootstrap.EXECUTABLE_SHA256, System.out::println);
        check(Files.isRegularFile(output.resolve("ffmpeg.exe")) && Files.exists(output.resolve("LICENSE")) && !Files.exists(stage), "pinned real archive validates, starts, and publishes atomically in the isolated fixture");
        FfmpegBootstrap.verifyHash(output.resolve("ffmpeg.exe"), FfmpegBootstrap.EXECUTABLE_SHA256, FfmpegBootstrap.MAX_ENTRY_BYTES);
    }

    private static Path zip(String name, List<String> names) throws Exception {
        Path archive = fixtures.resolve(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (String entry : names) {
                zip.putNextEntry(new ZipEntry(entry)); zip.write("fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8)); zip.closeEntry();
            }
        }
        return archive;
    }
    private static String sha(byte[] bytes) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
    private static void check(boolean condition, String message) { assertions++; if (!condition) throw new AssertionError(message); }
    private static void expect(Class<? extends Throwable> type, Checked operation) throws Exception {
        assertions++;
        try { operation.run(); }
        catch (Throwable failure) { if (type.isInstance(failure)) return; throw new AssertionError("Expected " + type + ", got " + failure, failure); }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
}
