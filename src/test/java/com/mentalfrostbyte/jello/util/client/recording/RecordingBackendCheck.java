package com.mentalfrostbyte.jello.util.client.recording;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Run with javac/java and the JDK only; no Minecraft, OpenGL, codecs, Maven, or user files. */
public final class RecordingBackendCheck {
    private static int assertions;
    private static Path fixtures;

    public static void main(String[] args) throws Exception {
        fixtures = Files.createTempDirectory(Path.of("target").toAbsolutePath().normalize(), "recording-backend-check-");
        timeline();
        namesAndStorage();
        deletionAndPreviewBounds();
        recovery();
        confirmedKills();
        boundedWriter();
        rawFallbackAndVideoIndex();
        aviAndExports();
        System.out.println("PASSED: " + assertions + " recording backend assertions (JDK only)");
        System.out.println("Isolated fixtures: " + fixtures);
    }

    private static void timeline() throws Exception {
        ClipTimeline timeline = new ClipTimeline(10_000);
        check(timeline.inMillis() == 0 && timeline.outMillis() == 10_000, "default clip bounds");
        timeline.setBounds(1_000, 9_000);
        timeline.addRemovedRange(2_000, 3_000);
        timeline.addRemovedRange(2_500, 4_000);
        timeline.addRemovedRange(7_000, 8_000);
        check(timeline.removedRanges().equals(List.of(new ClipTimeline.Range(2_000, 4_000), new ClipTimeline.Range(7_000, 8_000))), "overlapping cuts merge");
        check(timeline.retainedDurationMillis() == 5_000, "trim and cuts reduce source duration");
        timeline.setSpeed(2);
        check(timeline.outputDurationMillis() == 2_500, "speed reduces output duration");
        check(timeline.sourceTimeAt(0) == 1_000, "output begins at in point");
        check(timeline.sourceTimeAt(499) == 1_998, "source map before first cut");
        check(timeline.sourceTimeAt(500) == 4_000, "source map jumps first cut");
        check(timeline.sourceTimeAt(2_000) == 8_000, "source map jumps second cut");
        check(timeline.sourceTimeAt(2_500) == 9_000 && timeline.sourceTimeAt(99_999) == 9_000, "output end clamps");
        check(timeline.outputTimeAt(2_500) == 500, "source inside cut maps to output boundary");
        check(timeline.outputTimeAt(8_500) == 2_250, "source/output inverse includes cuts and speed");
        for (int output = 0; output < 2_500; output += 37) {
            check(Math.abs(timeline.outputTimeAt(timeline.sourceTimeAt(output)) - output) <= 1, "source/output round trip " + output);
        }
        timeline.setPlayheadMillis(12_000);
        check(timeline.playheadMillis() == 9_000, "source playhead clamps to bounds");
        ClipTimeline copy = timeline.copy();
        timeline.reset();
        check(copy.speed() == 2 && copy.removedRanges().size() == 2 && timeline.removedRanges().isEmpty(), "export/edit snapshot is independent");
        copy.addRemovedRange(0, 10_000);
        check(copy.outputDurationMillis() == 0 && copy.retainedRanges().isEmpty(), "all-cut clip has zero output");
        expect(IllegalArgumentException.class, () -> timeline.setSpeed(Double.NaN));
        expect(IllegalArgumentException.class, () -> timeline.setSpeed(0));
        expect(IllegalArgumentException.class, () -> timeline.setSpeed(9));
        expect(IllegalArgumentException.class, () -> timeline.addRemovedRange(4, 4));
        expect(IllegalArgumentException.class, () -> timeline.setBounds(10, 5));
        expect(IllegalArgumentException.class, () -> new ExportOptions(0, 1080, 30, true));
        expect(IllegalArgumentException.class, () -> new ExportOptions(1920, 1080, 0, true));
        new ExportOptions(127, 71, 59, true);
        check(true, "odd output dimensions and nonstandard fps are supported exactly");
    }

    private static void namesAndStorage() throws Exception {
        for (String invalid : new String[]{"", " ", ".", "..", "../escape", "x/y", "x\\y", "C:evil", "CON", "con.avi",
                "prn", "AUX", "NUL", "COM1", "LPT9", "COM¹", "LPT²", "CONIN$", "CLOCK$", "trailing.", "trailing ",
                " leading", ".hidden", "bad?", "bad*", "bad|", "bad<", "bad>", "bad\"", "bad\n", "x".repeat(81), "\uD800"}) {
            expect(IllegalArgumentException.class, () -> RecordingStore.validateName(invalid));
        }
        check(RecordingStore.validateName("战斗 Clip_01").equals("战斗 Clip_01"), "Unicode and interior spaces are valid names");
        RecordingStore store = new RecordingStore(fixtures.resolve("names"), ignored -> { });
        RecordingEntry first = fixture(store, "Alpha", 4, 100, Map.of(100L, "Victim"));
        RecordingEntry second = fixture(store, "Beta", 1, 100, Map.of());
        expect(FileAlreadyExistsException.class, () -> store.rename(second, "aLPHa"));
        Path folder = store.directory().resolve(first.id());
        RecordingEntry renamed = store.rename(first, "新名字");
        check(renamed.name().equals("新名字") && first.name().equals("Alpha"), "renaming returns a new immutable snapshot");
        check(Files.isDirectory(folder) && store.directory().resolve(first.id()).equals(folder), "rename keeps stable safe UUID path");
        check(renamed.killNames().get(100L).equals("Victim"), "rename preserves kill victim names");
        expect(UnsupportedOperationException.class, () -> renamed.kills().add(5L));
        expect(UnsupportedOperationException.class, () -> renamed.killNames().put(2L, "fake"));
        expect(IOException.class, () -> store.frames(new RecordingEntry("../escape", "X", "X", 0, 1, 1, 1, 1, 0, List.of(), false)));
        expect(IOException.class, () -> store.reserveBytes(RecordingStore.MAX_LIBRARY_BYTES));
        check(Files.list(store.directory()).noneMatch(path -> path.getFileName().toString().contains("新名字")), "display name is never interpolated into source paths");
    }

    private static void deletionAndPreviewBounds() throws Exception {
        RecordingStore store = new RecordingStore(fixtures.resolve("delete"), ignored -> { });
        RecordingEntry kept = fixture(store, "Delete me", 3, 100, Map.of());
        Path folder = store.directory().resolve(kept.id());
        Path clean = folder.resolve(VideoFrameIndex.CLEAN), hud = folder.resolve(VideoFrameIndex.HUD), index = folder.resolve(VideoFrameIndex.INDEX);
        Files.write(clean, new byte[]{1,2,3});Files.write(hud, new byte[]{4,5,6});
        VideoFrameIndex.write(index, kept.width(), kept.height(), kept.fps(), new long[]{0,100,200}, 3);
        store.reserveBytes(Files.size(clean)+Files.size(hud)+Files.size(index));
        long bytesBefore = store.usedBytes();long deletedBytes = 0;
        try(var paths=Files.walk(folder)){for(Path path:(Iterable<Path>)paths::iterator)if(Files.isRegularFile(path))deletedBytes+=Files.size(path);}
        BufferedImage thumbnail=store.readPreviewFrame(kept,0,false,32,16);
        check(thumbnail.getWidth()==21&&thumbnail.getHeight()==16,"thumbnail scales down to fit both bounds while preserving aspect ratio");
        BufferedImage preview=store.readPreviewFrame(kept,0,true,1280,720);
        check(preview.getWidth()==64&&preview.getHeight()==48,"small recordings are never upscaled for preview");
        Path unexpected=folder.resolve("unexpected.bin");Files.writeString(unexpected,"keep");
        expect(IOException.class,()->store.delete(kept));
        check(Files.exists(unexpected)&&store.list().stream().anyMatch(e->e.id().equals(kept.id())),"deletion refuses unknown paths before mutating the library");
        Files.delete(unexpected);
        store.delete(kept);
        check(store.list().isEmpty()&&!Files.exists(folder),"safe deletion removes the UUID folder and all selected recording files");
        check(store.usedBytes()==bytesBefore-deletedBytes,"deleted recording bytes are released from the library quota");
        RecordingEntry stranger=fixture(store,"Other library",1,100,Map.of());
        RecordingStore other=new RecordingStore(fixtures.resolve("other-library"),ignored->{ });
        expect(IOException.class,()->other.delete(stranger));
        check(store.list().size()==1,"another library cannot delete this library's recording");
    }

    private static void recovery() throws Exception {
        List<String> warnings = new ArrayList<>();
        Path root = fixtures.resolve("recovery");
        RecordingStore store = new RecordingStore(root, warnings::add);
        RecordingEntry entry = fixture(store, "Recovery", 3, 100, Map.of(100L, "ConfirmedPlayer"));
        Path folder = root.resolve(entry.id());
        Files.writeString(folder.resolve("recording.meta"), "broken primary");
        RecordingStore backupRecovered = new RecordingStore(root, warnings::add);
        RecordingEntry restored = backupRecovered.list().get(0);
        check(restored.name().equals("Recovery") && restored.killNames().get(100L).equals("ConfirmedPlayer"), "checksummed backup recovers primary metadata");
        check(restored.frameCount() == 3 && backupRecovered.readFrame(restored, 200, true) != null, "backup recovery preserves both image tracks");
        Files.writeString(folder.resolve("recording.meta"), "broken primary again");
        Files.writeString(folder.resolve("recording.meta.bak"), "broken backup");
        RecordingStore reconstructed = new RecordingStore(root, warnings::add);
        RecordingEntry rebuilt = reconstructed.list().get(0);
        check(rebuilt.frameCount() == 3 && rebuilt.width() == 64 && rebuilt.height() == 48 && rebuilt.fps() == 10,
                "both damaged manifests recover dimensions/fps/count from frame headers");
        check(rebuilt.durationMillis() == 300 && rebuilt.name().startsWith("Recovered "), "manifestless recovery derives truthful duration/name");
        check(rebuilt.kills().isEmpty(), "recovery never invents missing kills");
        check(!warnings.isEmpty(), "recovery exposes warnings");
        Path bad = folder.resolve("frames/00000001.frame");
        byte[] bytes = Files.readAllBytes(bad);
        bytes[FrameCodec.HEADER_BYTES + 10] ^= 0x40;
        Files.write(bad, bytes);
        Files.writeString(folder.resolve("recording.meta"), "bad");
        Files.writeString(folder.resolve("recording.meta.bak"), "bad");
        RecordingEntry salvage = new RecordingStore(root, warnings::add).list().get(0);
        check(salvage.frameCount() == 2, "bad frame checksum is skipped during crash recovery");
        check(Files.exists(bad), "recovery preserves corrupt original for manual salvage");
        RecordingStore incomplete = new RecordingStore(fixtures.resolve("interrupted"), ignored -> { });
        RecordingEntry pending = incomplete.create("server", 1_700_000_000_000L, 64, 48, 10);
        writeFrame(incomplete, pending, 0, 0, Color.RED, Color.GREEN);
        Files.writeString(incomplete.directory().resolve(pending.id()).resolve("frames/.recording-uncommitted.tmp"), "interrupted JPEG");
        RecordingEntry completed = new RecordingStore(incomplete.directory(), ignored -> { }).list().get(0);
        check(completed.frameCount() == 1 && completed.durationMillis() == 100, "interrupted live recording finalizes only committed atomic frames");
        check(Files.size(folder.resolve("recording.meta")) > 4, "recovery publishes repaired metadata");
    }

    private static void confirmedKills() throws Exception {
        KillTracker tracker = new KillTracker();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        check(tracker.confirmedDeath(first, 100) == null, "unattacked death is never a kill");
        tracker.attack(first, "Opponent", 100);
        check(tracker.markers().isEmpty(), "attack alone never produces a kill");
        check(tracker.confirmedDeath(second, 200) == null, "unrelated player death is never a kill");
        KillTracker.Marker marker = tracker.confirmedDeath(first, 300);
        check(marker.timeMillis() == 300 && marker.name().equals("Opponent"), "confirmed death uses server death timestamp and actual attacked player name");
        check(tracker.confirmedDeath(first, 301) == null, "duplicate death packet never doubles a kill");
        tracker.attack(first, "Opponent", 500);
        check(tracker.confirmedDeath(first, 500 + KillTracker.ATTRIBUTION_WINDOW_MILLIS + 1) == null, "stale attack is not attributed");
        tracker.attack(first, "Opponent", 1_000);
        check(tracker.confirmedDeath(first, 999) == null, "a death before the attack is rejected");
        check(tracker.markers().size() == 1, "only actual confirmed attack/death pair remains");
    }

    private static void boundedWriter() throws Exception {
        RecordingStore store = new RecordingStore(fixtures.resolve("bounded"), ignored -> { });
        RecordingEntry initial = store.create("local", 1_700_000_000_000L, 320, 180, 30);
        List<String> errors = new ArrayList<>();
        RecordingSession session = new RecordingSession(store, initial, errors::add);
        BufferedImage clean = image(320, 180, Color.RED);
        BufferedImage hud = image(320, 180, Color.GREEN);
        for (int index = 0; index < 1_000; index++) session.submit(index, clean, hud);
        session.addKill(new KillTracker.Marker(500, "Player"));
        session.requestStop(1_000);
        check(!session.isAccepting(), "stop closes frame admission immediately");
        check(!session.submit(1_001, clean, hud), "stopped writer rejects new frames");
        check(session.awaitFinished(10_000), "bounded writer drains and finishes without gameplay");
        check(session.droppedFrames() > 0 && session.writtenFrames() < 1_000, "queue backpressure drops frames instead of growing memory");
        check(RecordingSession.QUEUE_CAPACITY == 6 && errors.isEmpty(), "six-pair queue finishes without IO errors");
        RecordingEntry saved = store.list().get(0);
        check(saved.durationMillis() >= 1_000 && saved.frameCount() == session.writtenFrames(), "finished entry matches persisted real frames and elapsed time");
        check(dominant(store.readFrame(saved, 0, false)) == 0 && dominant(store.readFrame(saved, 0, true)) == 1, "writer preserves separate clean and composite tracks");
    }

    private static void rawFallbackAndVideoIndex() throws Exception {
        check(EncoderCapabilities.legacyFrameSync("ffmpeg version 4.4.5-full_build")
                && EncoderCapabilities.legacyFrameSync("ffmpeg version n4.4.4"), "legacy FFmpeg selects vsync passthrough");
        check(!EncoderCapabilities.legacyFrameSync("ffmpeg version 9.1-full_build")
                && !EncoderCapabilities.legacyFrameSync("ffmpeg version N-12345-gabcdef"), "current FFmpeg selects fps_mode passthrough");
        java.util.concurrent.atomic.AtomicInteger returned = new java.util.concurrent.atomic.AtomicInteger();
        RecordingStore store = new RecordingStore(fixtures.resolve("raw-fallback"), ignored -> { });
        RecordingEntry initial = store.create("local", 1_700_000_000_000L, 32, 24, 200);
        RecordingSession session = new RecordingSession(store, initial, ignored -> { },
                java.util.concurrent.CompletableFuture.completedFuture(EncoderCapabilities.unavailable("test fallback")));
        byte[] clean = VideoFrameReader.bgra(image(32, 24, Color.RED)), hud = VideoFrameReader.bgra(image(32, 24, Color.GREEN));
        session.submit(0, new RawFrame(32, 24, clean, returned::incrementAndGet), new RawFrame(32, 24, hud, returned::incrementAndGet));
        session.requestStop(100);
        check(!session.submit(5, new RawFrame(32, 24, clean, returned::incrementAndGet), new RawFrame(32, 24, hud, returned::incrementAndGet)), "stopped raw submission is rejected");
        check(session.awaitFinished(10_000), "raw fallback writer finishes");
        check(returned.get() == 4, "accepted and rejected raw frame pairs each return ownership exactly once");
        check(store.list().get(0).fps() == 200 && dominant(store.readFrame(store.list().get(0), 0, false)) == 0, "raw fallback preserves BGRA colors and 200 FPS metadata");
        check(session.encoderDescription().contains("test fallback"), "actual fallback description is exposed");
        RecordingStore indexed = new RecordingStore(fixtures.resolve("video-index"), ignored -> { });
        RecordingEntry pending = indexed.create("local", 1_700_000_000_000L, 3840, 2160, 200);
        Path index = indexed.videoPath(pending.id, VideoFrameIndex.INDEX);
        // These synthetic bytes exercise storage/index checks only, not a codec claim.
        Files.write(indexed.videoPath(pending.id, VideoFrameIndex.CLEAN), new byte[64]);
        Files.write(indexed.videoPath(pending.id, VideoFrameIndex.HUD), new byte[64]);
        VideoFrameIndex.write(index, 3840, 2160, 200, new long[]{0, 500, 1000}, 3);
        VideoFrameIndex.Frames frames = VideoFrameIndex.read(index, indexed.videoPath(pending.id, VideoFrameIndex.CLEAN), indexed.videoPath(pending.id, VideoFrameIndex.HUD));
        check(RecordingStore.frameAt(frames, 750).videoIndex() == 1, "video timestamp lookup holds capture predecessor across dropped-frame gaps");
        check(frames.get(2).header().timestamp() == 1000 && frames.get(2).header().fps() == 200, "dense video ordinals preserve independent capture timestamps");
        RecordingEntry recovered = new RecordingStore(indexed.directory(), ignored -> { }).list().get(0);
        check(recovered.width() == 3840 && recovered.height() == 2160 && recovered.frameCount() == 3 && recovered.durationMillis() == 1005, "4K/200 FPS metadata recovers from compact checked index");
        byte[] corrupted = Files.readAllBytes(index); corrupted[24] ^= 1; Files.write(index, corrupted);
        expect(IOException.class, () -> VideoFrameIndex.read(index, indexed.videoPath(pending.id, VideoFrameIndex.CLEAN), indexed.videoPath(pending.id, VideoFrameIndex.HUD)));
        new ExportOptions(3840, 2160, 200, true, ExportOptions.Format.MP4_H264);
        expect(IllegalArgumentException.class, () -> new ExportOptions(127, 71, 200, true, ExportOptions.Format.MP4_H264));
        expect(IllegalArgumentException.class, () -> new ExportOptions(3840, 2160, 201, true));
    }

    private static void aviAndExports() throws Exception {
        RecordingStore store = new RecordingStore(fixtures.resolve("library"), ignored -> { });
        RecordingEntry entry = fixture(store, "ExportFixture", 10, 100, Map.of(300L, "RealVictim"));
        ExportEngine engine = new ExportEngine(store, ignored -> { });
        try {
            ClipTimeline timeline = new ClipTimeline(entry.durationMillis());
            timeline.setBounds(100, 900);
            timeline.addRemovedRange(300, 500);
            timeline.setSpeed(2);
            ExportJob job = engine.export(entry, timeline, new ExportOptions(127, 71, 20, false));
            timeline.reset(); // The queued job must keep the immutable edit snapshot.
            await(job);
            check(job.state() == ExportJob.State.COMPLETED && job.framesDone() == 6 && job.totalFrames() == 6
                    && job.progress() == 1 && job.error() == null, "trim/cut/speed/fps determine exact completed frame count");
            byte[] avi = Files.readAllBytes(job.output());
            check(ascii(avi, 0, 4).equals("RIFF") && ascii(avi, 8, 4).equals("AVI "), "AVI RIFF signature");
            check(le(avi, 4) == avi.length - 8, "AVI RIFF length patched correctly");
            check(le(avi, 32) == 50_000 && le(avi, 48) == 6 && le(avi, 56) == 1, "AVI main header fps/frame count/video-only streams");
            check(le(avi, 64) == 127 && le(avi, 68) == 71, "AVI honors exact odd dimensions");
            check(ascii(avi, 108, 4).equals("vids") && ascii(avi, 112, 4).equals("MJPG")
                    && le(avi, 128) == 1 && le(avi, 132) == 20 && le(avi, 140) == 6, "AVI video stream header rate and codec");
            check(le(avi, 176) == 127 && le(avi, 180) == 71 && ascii(avi, 188, 4).equals("MJPG"), "AVI bitmap format matches settings");
            check(ascii(avi, 220, 4).equals("movi"), "AVI movi list present");
            int indexOffset = 220 + le(avi, 216);
            check(ascii(avi, indexOffset, 4).equals("idx1") && le(avi, indexOffset + 4) == 6 * 16, "AVI index has one entry per video frame");
            long[] expectedTimes = {100, 200, 500, 600, 700, 800};
            for (int index = 0; index < 6; index++) {
                int record = indexOffset + 8 + index * 16;
                check(ascii(avi, record, 4).equals("00dc") && le(avi, record + 4) == 0x10, "AVI index marks JPEG keyframe " + index);
                int offset = 220 + le(avi, record + 8);
                int size = le(avi, record + 12);
                check(ascii(avi, offset, 4).equals("00dc") && le(avi, offset + 4) == size, "AVI index resolves chunk " + index);
                BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(avi, offset + 8, size));
                check(decoded.getWidth() == 127 && decoded.getHeight() == 71, "AVI JPEG dimensions " + index);
                check(dominant(decoded) == ((int) (expectedTimes[index] / 100) % 3), "AVI output follows trim/cut/speed source mapping " + index);
                check(offset + 8 + size + (size & 1) <= indexOffset, "AVI chunks are word padded before index " + index);
            }
            ExportJob hud = engine.export(entry, new ClipTimeline(entry.durationMillis()), new ExportOptions(64, 48, 5, true));
            await(hud);
            check(hud.state() == ExportJob.State.COMPLETED && firstAviColor(hud.output()) == 1, "HUD export selects the actual composite image track");
            ExportJob longExport = engine.export(entry, new ClipTimeline(entry.durationMillis()), new ExportOptions(1920, 1080, 120, true));
            long runningDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (longExport.state() == ExportJob.State.QUEUED && System.nanoTime() < runningDeadline) {
                java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
            }
            check(longExport.state() == ExportJob.State.RUNNING, "long export owns worker before queue saturation check");
            ExportJob queued = engine.export(entry, new ClipTimeline(entry.durationMillis()), new ExportOptions(64, 48, 5, true));
            queued.cancel();
            ExportJob overflow = engine.export(entry, new ClipTimeline(entry.durationMillis()), new ExportOptions(64, 48, 5, true));
            check(overflow.state() == ExportJob.State.FAILED && overflow.error().contains("queue"), "export queue is bounded to one waiting request");
            longExport.cancel();
            await(longExport);
            await(queued);
            check(longExport.state() == ExportJob.State.CANCELLED && longExport.output() == null, "running export cancellation publishes no AVI");
            check(queued.state() == ExportJob.State.CANCELLED && queued.framesDone() == 0, "queued export cancels before decoding frames");
            try (var files = Files.list(store.exportsDirectory())) {
                check(files.noneMatch(path -> path.getFileName().toString().endsWith(".part")), "cancelled exports remove their partial output");
            }
            ClipTimeline empty = new ClipTimeline(entry.durationMillis());
            empty.addRemovedRange(0, entry.durationMillis());
            check(engine.export(entry, empty, new ExportOptions(64, 48, 30, false)).state() == ExportJob.State.FAILED, "all-cut timeline fails explicitly");
            Path direct = fixtures.resolve("cancel-index.part");
            byte[] jpeg = FrameCodec.jpeg(image(64, 48, Color.BLUE), .9f);
            try (AviMjpegWriter writer = new AviMjpegWriter(direct, 64, 48, 30, 1)) {
                writer.append(jpeg);
                expect(java.io.InterruptedIOException.class, () -> writer.finish(() -> true));
            }
            check(true, "AVI index finalization is cancellable");
            RecordingEntry noFrameClip = entry;
            ClipTimeline narrow = new ClipTimeline(noFrameClip.durationMillis());
            narrow.setBounds(101, 102);
            ExportJob narrowJob = engine.export(noFrameClip, narrow, new ExportOptions(64, 48, 30, false));
            await(narrowJob);
            check(narrowJob.state() == ExportJob.State.COMPLETED && narrowJob.totalFrames() == 1
                    && firstAviColor(narrowJob.output()) == 1, "subframe clip holds the actual predecessor source frame");
            RecordingEntry sparse = fixture(store, "Sparse", 2, 1000, Map.of());
            ClipTimeline gap = new ClipTimeline(sparse.durationMillis());
            gap.setBounds(500, 900);
            ExportJob gapJob = engine.export(sparse, gap, new ExportOptions(64, 48, 10, false));
            await(gapJob);
            check(gapJob.state() == ExportJob.State.COMPLETED && gapJob.totalFrames() == 4
                    && firstAviColor(gapJob.output()) == 0, "trim within dropped-frame gap uses predecessor and does not require an in-bound sample");
            ClipTimeline cutGap = new ClipTimeline(sparse.durationMillis());
            cutGap.setBounds(500, 1400);
            cutGap.addRemovedRange(750, 1250);
            ExportJob cutGapJob = engine.export(sparse, cutGap, new ExportOptions(64, 48, 10, false));
            await(cutGapJob);
            check(cutGapJob.state() == ExportJob.State.COMPLETED && cutGapJob.totalFrames() == 4,
                    "cuts across sparse source frames retain exact edited duration");
        } finally {
            engine.shutdown();
            check(engine.awaitFinished(10_000), "export worker shuts down cleanly");
        }
    }

    private static RecordingEntry fixture(RecordingStore store, String name, int count, long interval, Map<Long, String> kills) throws Exception {
        RecordingEntry initial = store.create("Local test server", 1_700_000_000_000L, 64, 48, (int) (1000 / interval));
        List<RecordingStore.FrameRef> frames = new ArrayList<>();
        long bytes = 0;
        Color[] colors = {Color.RED, Color.GREEN, Color.BLUE};
        for (int index = 0; index < count; index++) {
            RecordingStore.FrameRef frame = writeFrame(store, initial, index, index * interval, colors[index % 3], colors[(index + 1) % 3]);
            frames.add(frame);
            bytes += frame.header().fileSize();
        }
        RecordingEntry complete = new RecordingEntry(initial.id, name, initial.server, initial.createdAt, count * interval,
                initial.width, initial.height, initial.fps, count, new ArrayList<>(kills.keySet()), kills, true);
        store.checkpoint(complete, true, frames, bytes);
        return complete;
    }
    private static RecordingStore.FrameRef writeFrame(RecordingStore store, RecordingEntry entry, int index, long timestamp,
                                                       Color cleanColor, Color hudColor) throws Exception {
        byte[] clean = FrameCodec.jpeg(image(entry.width, entry.height, cleanColor), .9f);
        byte[] hud = FrameCodec.jpeg(image(entry.width, entry.height, hudColor), .9f);
        Path path = store.framePath(entry.id, index);
        long size = FrameCodec.encodedSize(clean, hud);
        store.reserveBytes(size);
        FrameCodec.write(path, timestamp, entry.width, entry.height, entry.fps, clean, hud);
        return new RecordingStore.FrameRef(path, FrameCodec.header(path));
    }
    private static BufferedImage image(int width, int height, Color color) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try { graphics.setColor(color); graphics.fillRect(0, 0, width, height); } finally { graphics.dispose(); }
        return image;
    }
    private static int dominant(BufferedImage image) {
        int color = image.getRGB(image.getWidth() / 2, image.getHeight() / 2);
        int red = (color >>> 16) & 255, green = (color >>> 8) & 255, blue = color & 255;
        return red > green && red > blue ? 0 : green > blue ? 1 : 2;
    }
    private static int firstAviColor(Path path) throws Exception {
        byte[] bytes = Files.readAllBytes(path);
        return dominant(ImageIO.read(new ByteArrayInputStream(bytes, 232, le(bytes, 228))));
    }
    private static void await(ExportJob job) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!job.isDone() && System.nanoTime() < deadline) {
            // A short park allows the real worker to run; no game ticks or busy spin are needed.
            java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));
        }
        check(job.isDone(), "export finishes or cancels within bounded test deadline");
    }
    private static int le(byte[] bytes, int offset) {
        return (bytes[offset] & 255) | ((bytes[offset + 1] & 255) << 8) | ((bytes[offset + 2] & 255) << 16) | ((bytes[offset + 3] & 255) << 24);
    }
    private static String ascii(byte[] bytes, int offset, int count) { return new String(bytes, offset, count, StandardCharsets.US_ASCII); }
    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
    private static void expect(Class<? extends Throwable> type, Throwing action) throws Exception {
        assertions++;
        try { action.run(); }
        catch (Throwable failure) {
            if (type.isInstance(failure)) return;
            throw new AssertionError("Expected " + type.getSimpleName() + " but got " + failure, failure);
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
    @FunctionalInterface private interface Throwing { void run() throws Exception; }
}
