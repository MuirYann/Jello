package com.mentalfrostbyte.jello.util.client.recording;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** JDK-only settings/command regression; optionally pass an isolated FFmpeg executable for real bitrate encoding. */
public final class RecordingSettingsCheck {
    private static int assertions;
    private static Path fixtures;

    public static void main(String[] args) throws Exception {
        if (args.length > 1) throw new IllegalArgumentException("Optionally pass one isolated FFmpeg executable");
        Files.createDirectories(Path.of("target"));
        fixtures = Files.createTempDirectory(Path.of("target").toAbsolutePath().normalize(), "recording-settings-check-");
        optionsAndValidation();
        preferences();
        commands();
        jpegFallback();
        if (args.length == 1) realBitrate(Path.of(args[0]));
        System.out.println("PASSED: " + assertions + " recording settings assertions; isolated fixtures: " + fixtures);
    }

    private static void optionsAndValidation() throws Exception {
        check(CaptureOptions.DEFAULT.equals(new CaptureOptions(1920, 1080, 60, 0)), "default is 1080p60 Auto");
        check(new CaptureOptions(1280, 720, 144).bitrateKbps() == 0, "old constructor uses Auto");
        for (int bitrate : new int[]{0, 1, 8000, 16000, 32000, 50000, 100000, 200000}) {
            check(new CaptureOptions(3840, 2160, 200, bitrate).bitrateKbps() == bitrate, "supported bitrate " + bitrate);
        }
        expect(IllegalArgumentException.class, () -> new CaptureOptions(1920, 1080, 60, -1));
        expect(IllegalArgumentException.class, () -> new CaptureOptions(1920, 1080, 60, 200001));
        expect(IllegalArgumentException.class, () -> new CaptureOptions(1920, 1080, 201, 16));
        expect(NullPointerException.class, () -> new RecordingPreferences(null, -1, ""));
        expect(NullPointerException.class, () -> new RecordingPreferences(CaptureOptions.DEFAULT, -1, null));
        for (int key : new int[]{-2, 0, 31, 349, Integer.MAX_VALUE}) {
            expect(IllegalArgumentException.class, () -> new RecordingPreferences(CaptureOptions.DEFAULT, key, ""));
        }
        for (int key : new int[]{-1, 32, 65, 290, 348}) {
            check(new RecordingPreferences(CaptureOptions.DEFAULT, key, "").toggleKey() == key, "valid shortcut " + key);
        }
        for (String directory : new String[]{" ", "bad\0path", "bad\npath", "bad\uFFFDpath", "bad\uD800path", "bad\uDC00path"}) {
            expect(IllegalArgumentException.class, () -> new RecordingPreferences(CaptureOptions.DEFAULT, -1, directory));
        }
        Path expectedDefault = fixtures.resolve("default/../recordings").toAbsolutePath().normalize();
        check(RecordingPreferences.DEFAULT.resolveDirectory(fixtures.resolve("default/../recordings")).equals(expectedDefault), "empty directory resolves normalized default");
        RecordingPreferences relative = new RecordingPreferences(CaptureOptions.DEFAULT, -1, "captures/../clips");
        check(relative.resolveDirectory(fixtures).equals(Path.of("clips").toAbsolutePath().normalize()), "relative directory resolves to an absolute normalized filesystem path");
    }

    private static void preferences() throws Exception {
        Path file = fixtures.resolve("config/sigma5/recording.properties");
        check(RecordingPreferences.load(file).equals(RecordingPreferences.DEFAULT), "missing preferences use defaults");
        check(RecordingPreferences.load(fixtures).equals(RecordingPreferences.DEFAULT), "unreadable settings file uses defaults");
        String unicodeDirectory = fixtures.resolve("录制 空间 #=😀").toString();
        RecordingPreferences selected = new RecordingPreferences(new CaptureOptions(2560, 1440, 165, 32000), 299, unicodeDirectory);
        selected.save(file);
        check(selected.equals(RecordingPreferences.load(file)), "all settings round trip through properties");
        check(Files.readString(file, StandardCharsets.UTF_8).contains("录制 空间"), "properties are stored as actual UTF-8");
        check(selected.resolveDirectory(fixtures).equals(Path.of(unicodeDirectory).toAbsolutePath().normalize()), "Unicode directory resolves exactly");
        try (var files = Files.list(file.getParent())) {
            check(files.count() == 1, "atomic save leaves only the published settings file");
        }
        check(Files.readString(file, StandardCharsets.UTF_8).contains("bitrateKbps=32000")
                && !Files.readString(file, StandardCharsets.UTF_8).contains("bitrateMbps"), "new saves use only the explicit Kbps key");
        Files.writeString(file, "bitrateMbps=32\n", StandardCharsets.UTF_8);
        RecordingPreferences migrated = RecordingPreferences.load(file);
        check(migrated.capture().bitrateKbps() == 32000, "legacy 32 Mbps retains 32000 Kbps semantics");
        migrated.save(file);
        check(RecordingPreferences.load(file).capture().bitrateKbps() == 32000
                && Files.readString(file).contains("bitrateKbps=32000") && !Files.readString(file).contains("bitrateMbps"), "legacy save migrates without double conversion");
        Files.writeString(file, "bitrateMbps=32\nbitrateKbps=12500\n", StandardCharsets.UTF_8);
        check(RecordingPreferences.load(file).capture().bitrateKbps() == 12500, "new unit wins when both keys exist");
        Files.writeString(file, "bitrateMbps=32\nbitrateKbps=bad\n", StandardCharsets.UTF_8);
        check(RecordingPreferences.load(file).capture().bitrateKbps() == 0, "damaged new unit never revives an ambiguous legacy value");
        RecordingPreferences.DEFAULT.save(file);
        check(RecordingPreferences.load(file).equals(RecordingPreferences.DEFAULT), "atomic replacement updates existing settings");

        Files.writeString(file, "width=1280\nheight=720\nfps=144\ntoggleKey=290\n", StandardCharsets.UTF_8);
        RecordingPreferences old = RecordingPreferences.load(file);
        check(old.capture().equals(new CaptureOptions(1280, 720, 144, 0)) && old.toggleKey() == 290, "old settings without bitrate retain valid fields and use Auto");
        Files.writeString(file, "width=bad\nheight=1440\nsaveDirectory=bad\\uZZZZ\nfps=165\nbitrateMbps=32\ntoggleKey=298\n", StandardCharsets.UTF_8);
        RecordingPreferences damaged = RecordingPreferences.load(file);
        check(damaged.capture().equals(new CaptureOptions(1920, 1440, 165, 32000)), "bad width and Unicode entry preserve valid capture fields, including later entries");
        check(damaged.saveDirectory().isEmpty() && damaged.toggleKey() == 298, "bad directory falls back independently of shortcut");
        Files.writeString(file, "width=3841\nheight=15\nfps=0\nbitrateMbps=201\ntoggleKey=0\nsaveDirectory=bad\\u0000path\n", StandardCharsets.UTF_8);
        check(RecordingPreferences.load(file).equals(RecordingPreferences.DEFAULT), "out-of-range values and invalid path use per-field defaults");
        Files.writeString(file, "\uFEFFwidth=2560\n# comment ending with slash \\\nfps=1\\\n  65\nheight=1440\nbitrateMbps=200\ntoggleKey=348\n", StandardCharsets.UTF_8);
        RecordingPreferences continued = RecordingPreferences.load(file);
        check(continued.capture().equals(new CaptureOptions(2560, 1440, 165, 200000)) && continued.toggleKey() == 348, "BOM, comments, and standard properties continuation are accepted");
        ByteArrayOutputStream malformed = new ByteArrayOutputStream();
        malformed.write("width=1280\nsaveDirectory=bad".getBytes(StandardCharsets.UTF_8));
        malformed.write(0xC3); malformed.write(0x28);
        malformed.write("\nheight=720\nfps=120\nbitrateMbps=16\ntoggleKey=301\n".getBytes(StandardCharsets.UTF_8));
        Files.write(file, malformed.toByteArray());
        RecordingPreferences salvaged = RecordingPreferences.load(file);
        check(salvaged.capture().equals(new CaptureOptions(1280, 720, 120, 16000)) && salvaged.toggleKey() == 301 && salvaged.saveDirectory().isEmpty(), "malformed UTF-8 directory does not discard valid fields");
        Path blocked = Files.createDirectory(file.getParent().resolve("blocked.properties"));
        expect(IOException.class, () -> selected.save(blocked));
        check(Files.isDirectory(blocked) && RecordingPreferences.load(file).equals(salvaged), "failed atomic save preserves other existing data");
        try (var files = Files.list(file.getParent())) {
            check(files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")), "failed atomic publication cleans its temporary file");
        }
    }

    private static void commands() throws Exception {
        Constructor<EncoderCapabilities> constructor = EncoderCapabilities.class.getDeclaredConstructor(String.class, String.class, List.class, String.class);
        constructor.setAccessible(true);
        for (String encoder : List.of("h264_nvenc", "h264_amf", "h264_qsv", "libx264")) {
            List<String> automatic = EncoderCapabilities.codecArguments(encoder);
            check(automatic.equals(EncoderCapabilities.codecArguments(encoder, 0)), "old codec overload preserves Auto for " + encoder);
            check(switch (encoder) {
                case "h264_nvenc" -> "23".equals(value(automatic, "-cq")) && "0".equals(value(automatic, "-b:v"));
                case "h264_amf" -> "cqp".equals(value(automatic, "-rc")) && "22".equals(value(automatic, "-qp_i"));
                case "h264_qsv" -> "23".equals(value(automatic, "-global_quality"));
                default -> "23".equals(value(automatic, "-crf"));
            }, "Auto retains existing quality mode for " + encoder);
            for (int bitrate : new int[]{1, 16000, 200000}) {
                List<String> custom = EncoderCapabilities.codecArguments(encoder, bitrate);
                check((bitrate + "k").equals(value(custom, "-b:v")) && (bitrate + "k").equals(value(custom, "-maxrate")), "custom bitrate is passed to " + encoder + "/" + bitrate);
                check(((bitrate * 2) + "k").equals(value(custom, "-bufsize")), "bounded bitrate buffer for " + encoder + "/" + bitrate);
                check(List.of("-cq", "-crf", "-global_quality", "-qp_i", "-qp_p").stream().noneMatch(custom::contains), "quality flags cannot override custom bitrate for " + encoder);
                if (encoder.equals("h264_amf") || encoder.equals("h264_nvenc")) check("cbr".equals(value(custom, "-rc")), "hardware bitrate mode for " + encoder);
            }
            EncoderCapabilities fixture = constructor.newInstance("isolated-ffmpeg", encoder, List.of(encoder), null);
            Path output = fixtures.resolve("output with spaces.mkv");
            List<String> capture = fixture.encodeCommand(64, 48, 60, output, false, 16000);
            check("16000k".equals(value(capture, "-b:v")) && capture.get(capture.size() - 1).equals(output.toString()), "recording command applies custom bitrate without shell quoting for " + encoder);
            check("passthrough".equals(value(capture, "-fps_mode")), "dense video ordinals remain one-to-one with external capture timestamps for " + encoder);
            check(fixture.encodeCommand(64, 48, 60, output, true).equals(fixture.encodeCommand(64, 48, 60, output, true, 0)), "existing export command stays Auto for " + encoder);
            expect(IllegalArgumentException.class, () -> fixture.encodeCommand(64, 48, 60, output, false, 200001));
        }
        expect(IllegalArgumentException.class, () -> EncoderCapabilities.codecArguments("libx264", -1));
        expect(IllegalArgumentException.class, () -> EncoderCapabilities.codecArguments("unknown", 16000));
        hardwareEncoderSelection();
    }

    private static void hardwareEncoderSelection() {
        List<String> attempts = new ArrayList<>();
        List<EncoderCapabilities.ToolEncoders> tools = List.of(
                new EncoderCapabilities.ToolEncoders("new-ffmpeg", List.of("h264_nvenc", "libx264")),
                new EncoderCapabilities.ToolEncoders("compatible-ffmpeg", List.of("h264_nvenc", "libx264")));
        EncoderCapabilities selected = EncoderCapabilities.chooseEncoder(tools, (tool, encoder) -> {
            attempts.add(tool + "/" + encoder);
            if (tool.equals("new-ffmpeg")) return EncoderCapabilities.ProbeResult.failed(
                    "Driver does not support the required nvenc API version. Required: 13.1 Found: 11.1\\nThe minimum required Nvidia driver for nvenc is 610.00 or newer");
            return encoder.equals("h264_nvenc") ? EncoderCapabilities.ProbeResult.passed()
                    : EncoderCapabilities.ProbeResult.failed("unexpected software probe");
        });
        check(selected.available() && selected.encoder().equals("h264_nvenc")
                && selected.executable().equals("compatible-ffmpeg"), "compatible FFmpeg NVENC wins over newer software fallback");
        check(attempts.equals(List.of("new-ffmpeg/h264_nvenc", "compatible-ffmpeg/h264_nvenc")),
                "all hardware candidates are attempted before any software encoder");
        EncoderCapabilities software = EncoderCapabilities.chooseEncoder(List.of(tools.get(0)), (tool, encoder) ->
                encoder.equals("h264_nvenc") ? EncoderCapabilities.ProbeResult.failed(
                        "Driver does not support the required nvenc API version. Required: 13.1 Found: 11.1\\nThe minimum required Nvidia driver for nvenc is 610.00 or newer")
                        : EncoderCapabilities.ProbeResult.passed());
        check(software.encoder().equals("libx264") && software.description().contains("Software H.264")
                && software.description().contains("NVENC API mismatch") && software.description().contains("610.00"),
                "software status explains the exact stale NVENC driver requirement");
        check(EncoderCapabilities.configuredExecutables("custom-ffmpeg", "environment-ffmpeg")
                .equals(List.of("custom-ffmpeg", "environment-ffmpeg")), "explicit FFmpeg paths retain precedence order");
    }

    private static void jpegFallback() throws Exception {
        List<String> errors = new ArrayList<>();
        RecordingStore store = new RecordingStore(fixtures.resolve("jpeg"), errors::add);
        RecordingEntry initial = store.create("settings test", 1_700_000_000_000L, 64, 48, 60);
        RecordingSession session = new RecordingSession(store, initial, errors::add,
                CompletableFuture.completedFuture(EncoderCapabilities.unavailable("isolated JPEG fallback")), new CaptureOptions(64, 48, 60, 16000));
        BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
        check(session.submit(0, image, image), "custom-bitrate JPEG fallback accepts frames");
        session.requestStop(100);
        check(session.awaitFinished(10_000), "custom-bitrate JPEG fallback finishes");
        check(errors.isEmpty() && session.writtenFrames() == 1, "JPEG fallback preserves recording data");
        check(session.encoderDescription().contains("isolated JPEG fallback") && session.encoderDescription().contains("video bitrate does not apply"), "JPEG fallback explicitly explains that video bitrate is unavailable");
        store.closeReaders();
    }

    private static void realBitrate(Path executable) throws Exception {
        if (!Files.isRegularFile(executable)) throw new IllegalArgumentException("Pass an isolated test FFmpeg executable");
        System.setProperty("sigma.ffmpeg", executable.toAbsolutePath().normalize().toString());
        List<String> errors = new ArrayList<>();
        RecordingStore store = new RecordingStore(fixtures.resolve("real-bitrate"), errors::add);
        EncoderCapabilities detected = EncoderCapabilities.detectAsync(store.directory(), "NVIDIA").get(35, TimeUnit.SECONDS);
        check(detected.available(), "real FFmpeg encoder detection succeeds");
        EncoderCapabilities software = detected.softwareFallback(320, 180, 30, 2, 8000);
        check(software.available() && software.encoder().equals("libx264"), "software fallback probe accepts the selected bitrate");
        check(software.forFormat(320, 180, 30, 2, 1000).available(), "format probe accepts the selected bitrate");
        long low = recordNoise(store, software, 1000), high = recordNoise(store, software, 8000);
        check(high > low * 1.5, "real encoded output size responds to bitrate: 1000 Kbps=" + low + " bytes, 8000 Kbps=" + high + " bytes");
        EncoderCapabilities selected = detected.forFormat(320, 180, 30, 2, 16000);
        check(selected.available(), "selected encoder format probe accepts custom bitrate");
        if (selected.hardwareAccelerated()) {
            long hardwareBytes = recordNoise(store, selected, 16000);
            check(hardwareBytes > 0, "selected hardware encoder produces custom-bitrate video");
            System.out.println("Real selected hardware output: " + selected.description() + "; 16000 Kbps=" + hardwareBytes + " bytes");
        }
        check(errors.isEmpty(), "real bitrate recording has no storage errors: " + errors);
        store.closeReaders();
        System.out.println("Real dual-track libx264 output: 1000 Kbps=" + low + " bytes; 8000 Kbps=" + high + " bytes; detected=" + detected.description());
    }

    private static long recordNoise(RecordingStore store, EncoderCapabilities capabilities, int bitrate) throws Exception {
        List<String> errors = new ArrayList<>();
        RecordingEntry initial = store.create("bitrate " + bitrate, System.currentTimeMillis(), 320, 180, 30);
        RecordingSession session = new RecordingSession(store, initial, errors::add,
                CompletableFuture.completedFuture(capabilities), new CaptureOptions(320, 180, 30, bitrate));
        Random random = new Random(7);
        for (int index = 0; index < 60; index++) {
            byte[] pixels = new byte[320 * 180 * 4]; random.nextBytes(pixels);
            CountDownLatch released = new CountDownLatch(2);
            check(session.submit(index * 1000L / 30, new RawFrame(320, 180, pixels, released::countDown),
                    new RawFrame(320, 180, pixels, released::countDown)), "real frame admission " + bitrate + "/" + index);
            check(released.await(20, TimeUnit.SECONDS), "real frame ownership returned " + bitrate + "/" + index);
        }
        session.requestStop(2000);
        check(session.awaitFinished(20_000), "real bitrate session finishes " + bitrate);
        check(errors.isEmpty(), "real bitrate encoder succeeds " + bitrate + ": " + errors);
        RecordingEntry saved = store.list().stream().filter(entry -> entry.id().equals(initial.id())).findFirst().orElseThrow();
        check(saved.frameCount() == 60 && store.frames(saved).get(0).isVideo(), "custom bitrate uses H.264 storage rather than JPEG " + bitrate);
        check(session.encoderDescription().contains(bitrate + " Kbps target"), "active encoder reports selected bitrate " + bitrate);
        check(session.encoderDescription().startsWith(capabilities.description()), "selected encoder actually handles the custom bitrate " + capabilities.description());
        return Files.size(store.videoPath(initial.id, VideoFrameIndex.CLEAN)) + Files.size(store.videoPath(initial.id, VideoFrameIndex.HUD));
    }

    private static String value(List<String> arguments, String flag) {
        int index = arguments.indexOf(flag);
        return index < 0 ? null : arguments.get(index + 1);
    }
    private static void check(boolean condition, String message) {
        assertions++; if (!condition) throw new AssertionError(message);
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
