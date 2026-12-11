package com.mentalfrostbyte.jello.util.client.recording;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

/** Immutable result of real, bounded encode probes; a GPU name alone never enables hardware encoding. */
public final class EncoderCapabilities {
    private static final ExecutorService DETECTOR = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0,
            java.util.concurrent.TimeUnit.MILLISECONDS, new java.util.concurrent.ArrayBlockingQueue<>(16), task -> {
        Thread thread = new Thread(task, "sigma-recording-encoder-probe");
        thread.setDaemon(true);
        return thread;
    });
    static final int PREPARATION_TIMEOUT_SECONDS = 240;
    private static final ConcurrentHashMap<Path, String> STATUS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, CompletableFuture<EncoderCapabilities>> FORMATS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, CompletableFuture<EncoderCapabilities>> DETECTIONS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Boolean> LEGACY_FRAME_SYNC = new ConcurrentHashMap<>();
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(6);
    private static final int MAX_HARDWARE_FAILURES = 4;
    private static final int MAX_HARDWARE_DIAGNOSTIC_CHARS = 512;
    private final String executable;
    private final String encoder;
    private final List<String> candidates;
    private final String detail;

    record ToolEncoders(String executable, List<String> encoders) {
        ToolEncoders { encoders = List.copyOf(encoders); }
    }
    record ProbeResult(boolean success, String diagnostic) {
        static ProbeResult passed() { return new ProbeResult(true, null); }
        static ProbeResult failed(String diagnostic) { return new ProbeResult(false, diagnostic); }
    }
    @FunctionalInterface interface EncoderProbe {
        ProbeResult test(String executable, String encoder);
    }

    private EncoderCapabilities(String executable, String encoder, List<String> candidates, String detail) {
        this.executable = executable;
        this.encoder = encoder;
        this.candidates = List.copyOf(candidates);
        this.detail = detail;
    }
    public static CompletableFuture<EncoderCapabilities> detectAsync(Path recordingDirectory, String gpuVendor) {
        Path directory = recordingDirectory.toAbsolutePath().normalize();
        String vendor = gpuVendor == null ? "" : gpuVendor.toLowerCase(Locale.ROOT);
        String configured = System.getProperty("sigma.ffmpeg", "");
        String environment = System.getenv("SIGMA_FFMPEG");
        // The first probe uses the render thread's vendor hint. Readers/exports share that result
        // instead of probing the same native tool again just because they have no GL context.
        String key = directory + "\n" + configured + "\n" + environment;
        trim(DETECTIONS);
        return DETECTIONS.computeIfAbsent(key, ignored -> {
            try { return CompletableFuture.supplyAsync(() -> detect(directory, vendor), DETECTOR); }
            catch (java.util.concurrent.RejectedExecutionException busy) {
                String reason = "Encoder preparation queue is full; wait for settings checks to finish and retry";
                STATUS.put(directory, reason);
                return CompletableFuture.completedFuture(unavailable(reason));
            }
        });
    }
    public static CompletableFuture<EncoderCapabilities> prepareAsync(Path recordingDirectory, String gpuVendor,
                                                                     int width, int height, int fps, int bitrateKbps) {
        if (width < 2 || width > CaptureOptions.MAX_WIDTH || height < 2 || height > CaptureOptions.MAX_HEIGHT
                || fps < 1 || fps > CaptureOptions.MAX_FPS) throw new IllegalArgumentException("Invalid encoder preparation format");
        CaptureOptions.validateBitrate(bitrateKbps);
        Path directory = recordingDirectory.toAbsolutePath().normalize();
        CompletableFuture<EncoderCapabilities> detection = detectAsync(directory, gpuVendor);
        trim(FORMATS);
        String key = directory + "\n" + gpuVendor + "\n" + System.getProperty("sigma.ffmpeg", "") + "\n"
                + System.getenv("SIGMA_FFMPEG") + "\n" + width + ":" + height + ":" + fps + ":" + bitrateKbps;
        return FORMATS.computeIfAbsent(key, ignored -> detection.thenApplyAsync(capabilities -> {
            if (!capabilities.available()) return capabilities;
            STATUS.put(directory, "Checking dual-track encoder at " + width + "×" + height + " / " + fps + " FPS…");
            EncoderCapabilities result = capabilities.forFormat(width, height, fps, 2, bitrateKbps);
            STATUS.put(directory, result.description());
            return result;
        }, DETECTOR).exceptionally(failure -> {
            String detail = "Encoder preparation could not complete: " + failure.getMessage() + "; using compatible JPEG capture";
            STATUS.put(directory, detail);
            return unavailable(detail);
        }));
    }

    private static void trim(ConcurrentHashMap<String, CompletableFuture<EncoderCapabilities>> cache) {
        if (cache.size() >= 64) cache.entrySet().removeIf(entry -> entry.getValue().isDone());
    }

    public static String status(Path directory) {
        return STATUS.getOrDefault(directory.toAbsolutePath().normalize(), "Checking available FFmpeg encoders…");
    }

    static EncoderCapabilities unavailable(String reason) { return new EncoderCapabilities(null, null, List.of(), reason); }
    private static EncoderCapabilities detect(Path directory, String vendor) {
        STATUS.put(directory, "Checking local FFmpeg encoders…");
        List<String> encoders = encoderOrder(vendor);
        EncoderCapabilities usable = detectTools(findExecutables(directory), encoders, Duration.ofSeconds(24));
        if (usable != null) {
            STATUS.put(directory, usable.description());
            return usable;
        }
        try {
            Path installed = FfmpegBootstrap.install(directory, text -> STATUS.put(directory, text));
            STATUS.put(directory, "Checking installed FFmpeg encoders…");
            usable = detectTools(List.of(installed.toString()), encoders, Duration.ofSeconds(24));
            if (usable != null) { STATUS.put(directory, usable.description()); return usable; }
            throw new IOException("The verified FFmpeg executable could not start");
        } catch (IOException | RuntimeException failure) {
            String detail = "FFmpeg setup failed: " + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage())
                    + "; using compatible JPEG capture (video bitrate unavailable)";
            STATUS.put(directory, detail);
            return unavailable(detail);
        }
    }

    private static EncoderCapabilities detectTools(List<String> tools, List<String> encoders, Duration budget) {
        long deadline = System.nanoTime() + budget.toNanos();
        List<ToolEncoders> available = new ArrayList<>();
        for (String tool : tools) {
            if (System.nanoTime() >= deadline) break;
            try {
                String version = FfmpegProcess.capture(List.of(tool, "-hide_banner", "-version"), Duration.ofSeconds(3));
                if (!version.startsWith("ffmpeg version ")) continue;
                LEGACY_FRAME_SYNC.put(tool, legacyFrameSync(version));
            } catch (IOException | RuntimeException unavailable) { continue; }
            String compiled;
            try { compiled = FfmpegProcess.capture(List.of(tool, "-hide_banner", "-encoders"), Duration.ofSeconds(3)); }
            catch (IOException | RuntimeException unreadable) { continue; }
            List<String> present = encoders.stream().filter(name -> compiled.contains(" " + name + " ")).toList();
            available.add(new ToolEncoders(tool, present));
        }
        return chooseEncoder(available, (tool, encoder) -> {
            if (System.nanoTime() >= deadline) return ProbeResult.failed("Detection time budget exhausted");
            return probeResult(tool, encoder, 128, 128, 30, 1);
        });
    }

    /** Tests all usable hardware candidates across tools before accepting software from any tool. */
    static EncoderCapabilities chooseEncoder(List<ToolEncoders> tools, EncoderProbe probe) {
        List<String> hardwareFailures = new ArrayList<>();
        ToolEncoders decoderOnly = null;
        for (ToolEncoders tool : tools) {
            if (decoderOnly == null) decoderOnly = tool;
            for (String encoder : tool.encoders()) {
                if (encoder.equals("libx264")) continue;
                ProbeResult result = probe.test(tool.executable(), encoder);
                if (result.success()) return new EncoderCapabilities(tool.executable(), encoder, tool.encoders(), null);
                addHardwareFailure(hardwareFailures, encoder, result.diagnostic());
            }
        }
        for (ToolEncoders tool : tools) {
            if (!tool.encoders().contains("libx264")) continue;
            ProbeResult result = probe.test(tool.executable(), "libx264");
            if (result.success()) return new EncoderCapabilities(tool.executable(), "libx264", tool.encoders(), hardwareFailureSummary(hardwareFailures));
        }
        if (decoderOnly != null) {
            String detail = hardwareFailures.isEmpty() ? "FFmpeg has no working H.264 encoder; using compatible JPEG capture"
                    : "No hardware or software H.264 encoder passed its probe; " + hardwareFailureSummary(hardwareFailures)
                    + "; using compatible JPEG capture";
            return new EncoderCapabilities(decoderOnly.executable(), null, decoderOnly.encoders(), boundedDiagnostic(detail));
        }
        return null;
    }

    private static void addHardwareFailure(List<String> failures, String encoder, String diagnostic) {
        String detail = friendlyHardwareFailure(encoder, diagnostic);
        if (!failures.contains(detail) && failures.size() < MAX_HARDWARE_FAILURES) failures.add(detail);
    }

    private static String friendlyHardwareFailure(String encoder, String diagnostic) {
        String text = diagnostic == null ? "" : diagnostic;
        java.util.regex.Matcher api = java.util.regex.Pattern.compile(
                "(?is)driver does not support the required nvenc api version\\.\\s*required:\\s*([0-9]+(?:\\.[0-9]+)*)\\s*found:\\s*([0-9]+(?:\\.[0-9]+)*)").matcher(text);
        if (api.find()) {
            String reason = "NVENC API mismatch (FFmpeg requires " + api.group(1) + ", driver provides " + api.group(2);
            java.util.regex.Matcher minimum = java.util.regex.Pattern.compile(
                    "(?i)minimum required nvidia driver for nvenc is ([0-9]+(?:\\.[0-9]+)*) or newer").matcher(text);
            if (minimum.find()) reason += "; NVIDIA driver " + minimum.group(1) + " or newer is required";
            return encoder + ": " + reason + ")";
        }
        if (text.toLowerCase(Locale.ROOT).contains("amfrt64.dll")) return encoder + ": AMF runtime DLL is unavailable";
        if (text.toLowerCase(Locale.ROOT).contains("mfx session") || text.toLowerCase(Locale.ROOT).contains("media sdk")) {
            return encoder + ": Quick Sync / Media SDK session initialization failed";
        }
        return encoder + ": hardware initialization or format probe failed";
    }

    private static String hardwareFailureSummary(List<String> failures) {
        if (failures.isEmpty()) return null;
        return boundedDiagnostic("Hardware encoder probes failed: " + String.join("; ", failures));
    }
    private static String boundedDiagnostic(String detail) {
        return detail.length() <= MAX_HARDWARE_DIAGNOSTIC_CHARS
                ? detail : detail.substring(0, MAX_HARDWARE_DIAGNOSTIC_CHARS - 1) + "…";
    }
    private static List<String> findExecutables(Path directory) {
        Set<String> paths = new LinkedHashSet<>(configuredExecutables(System.getProperty("sigma.ffmpeg"), System.getenv("SIGMA_FFMPEG")));
        try {
            Path installed = FfmpegBootstrap.existing(directory);
            if (installed != null) paths.add(installed.toString());
        } catch (IOException unsafe) { STATUS.put(directory, unsafe.getMessage()); }
        for (String name : List.of("ffmpeg.exe", "ffmpeg")) {
            Path tool = Path.of("sigma5", "tools", name).toAbsolutePath().normalize();
            if (Files.isRegularFile(tool)) paths.add(tool.toString());
        }
        Path parent = directory.getParent();
        if (parent != null) {
            for (String name : List.of("ffmpeg.exe", "ffmpeg")) {
                Path tool = parent.resolve("tools").resolve(name);
                if (Files.isRegularFile(tool)) paths.add(tool.toString());
            }
        }
        String search = System.getenv("PATH");
        if (search != null) for (String folder : search.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) {
            if (paths.size() >= 8) break;
            if (folder.isBlank()) continue;
            for (String name : List.of("ffmpeg.exe", "ffmpeg")) {
                try {
                    Path tool = Path.of(folder.replace("\"", "")).resolve(name);
                    if (Files.isRegularFile(tool)) paths.add(tool.toAbsolutePath().normalize().toString());
                } catch (RuntimeException ignored) { }
            }
        }
        return List.copyOf(paths);
    }
    static List<String> configuredExecutables(String property, String environment) {
        Set<String> configured = new LinkedHashSet<>();
        addConfigured(configured, property);
        addConfigured(configured, environment);
        return List.copyOf(configured);
    }
    private static void addConfigured(Set<String> paths, String value) {
        if (value == null || value.isBlank()) return;
        String path = value.strip();
        if (path.length() > 1 && path.startsWith("\"") && path.endsWith("\"")) path = path.substring(1, path.length() - 1);
        paths.add(path);
    }
    private static List<String> encoderOrder(String vendor) {
        List<String> order = new ArrayList<>();
        if (vendor.contains("amd") || vendor.contains("ati") || vendor.contains("radeon")) order.add("h264_amf");
        else if (vendor.contains("intel")) order.add("h264_qsv");
        else order.add("h264_nvenc");
        for (String encoder : List.of("h264_nvenc", "h264_amf", "h264_qsv", "libx264")) if (!order.contains(encoder)) order.add(encoder);
        return order;
    }
    /** Worker only. Tests the requested format and simultaneous track count, including session limits. */
    EncoderCapabilities forFormat(int width, int height, int fps, int tracks) {
        return forFormat(width, height, fps, tracks, 0);
    }
    EncoderCapabilities forFormat(int width, int height, int fps, int tracks, int bitrateKbps) {
        validateBitrate(bitrateKbps);
        if (!available()) return this;
        List<String> order = new ArrayList<>();
        if (!encoder.equals("libx264")) order.add(encoder);
        for (String candidate : candidates) if (!order.contains(candidate) && !candidate.equals("libx264")) order.add(candidate);
        List<String> hardwareFailures = new ArrayList<>();
        for (String candidate : order) {
            ProbeResult result = probeResult(executable, candidate, width, height, fps, tracks, bitrateKbps);
            if (result.success()) return new EncoderCapabilities(executable, candidate, candidates, null);
            addHardwareFailure(hardwareFailures, candidate, result.diagnostic());
        }
        if (candidates.contains("libx264")) {
            ProbeResult software = probeResult(executable, "libx264", width, height, fps, tracks, bitrateKbps);
            if (software.success()) return new EncoderCapabilities(executable, "libx264", candidates, hardwareFailureSummary(hardwareFailures));
        }
        String summary = hardwareFailureSummary(hardwareFailures);
        String reason = "No encoder supports this capture format; using compatible JPEG capture";
        if (summary != null) reason += "; " + summary;
        return new EncoderCapabilities(executable, null, candidates, boundedDiagnostic(reason));
    }
    EncoderCapabilities softwareFallback(int width, int height, int fps, int tracks) {
        return softwareFallback(width, height, fps, tracks, 0);
    }
    EncoderCapabilities softwareFallback(int width, int height, int fps, int tracks, int bitrateKbps) {
        validateBitrate(bitrateKbps);
        List<String> failures = new ArrayList<>();
        if (hardwareAccelerated()) failures.add(encoder + ": runtime initialization failed");
        if (detail != null && detail.startsWith("Hardware encoder probes failed:")) failures.add(detail);
        String reason = failures.isEmpty() ? null : boundedDiagnostic("Hardware encoder unavailable; using software H.264. " + String.join("; ", failures));
        if (executable != null && probeResult(executable, "libx264", width, height, fps, tracks, bitrateKbps).success()) {
            return new EncoderCapabilities(executable, "libx264", candidates, reason);
        }
        return new EncoderCapabilities(executable, null, candidates,
                boundedDiagnostic("Hardware encoder could not start and software H.264 is unavailable; using compatible JPEG capture"));
    }
    private static boolean probe(String tool, String encoder, int width, int height, int fps, int tracks) {
        return probeResult(tool, encoder, width, height, fps, tracks, 0).success();
    }
    private static boolean probe(String tool, String encoder, int width, int height, int fps, int tracks, int bitrateKbps) {
        return probeResult(tool, encoder, width, height, fps, tracks, bitrateKbps).success();
    }
    private static ProbeResult probeResult(String tool, String encoder, int width, int height, int fps, int tracks) {
        return probeResult(tool, encoder, width, height, fps, tracks, 0);
    }
    private static ProbeResult probeResult(String tool, String encoder, int width, int height, int fps, int tracks, int bitrateKbps) {
        List<FfmpegProcess> processes = new ArrayList<>();
        long deadline = System.nanoTime() + PROBE_TIMEOUT.toNanos();
        try {
            for (int index = 0; index < tracks; index++) {
                List<String> command = new ArrayList<>(List.of(tool, "-hide_banner", "-loglevel", "error", "-nostdin", "-filter_threads", "1",
                        "-f", "rawvideo", "-pixel_format", "bgra", "-video_size", width + "x" + height,
                        "-framerate", Integer.toString(fps), "-i", "pipe:0", "-an"));
                command.addAll(codecArguments(encoder, bitrateKbps));
                command.addAll(List.of("-vf", "pad=ceil(iw/2)*2:ceil(ih/2)*2", "-pix_fmt", inputPixelFormat(encoder), "-f", "null", "-"));
                FfmpegProcess process = new FfmpegProcess(command, false);
                process.ioTimeout(PROBE_TIMEOUT);
                process.deadline(Duration.ofNanos(Math.max(1, deadline - System.nanoTime())));
                processes.add(process);
            }
            // Keep stdin open in the first encoder while the second initializes: this catches hardware session limits.
            byte[] black = new byte[64 * 1024];
            long frameBytes = (long) width * height * 4;
            for (FfmpegProcess process : processes) {
                for (int frame = 0; frame < 2; frame++) {
                    for (long remaining = frameBytes; remaining > 0; remaining -= Math.min(remaining, black.length)) {
                        process.input().write(black, 0, (int) Math.min(remaining, black.length));
                    }
                }
                process.input().flush();
            }
            for (FfmpegProcess process : processes) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) return ProbeResult.failed("Hardware encode probe timed out");
                process.finish(Duration.ofNanos(remaining));
            }
            return ProbeResult.passed();
        } catch (IOException | RuntimeException failure) {
            String message = failure.getMessage();
            return ProbeResult.failed(message == null || message.isBlank() ? failure.getClass().getSimpleName() : message);
        } finally { for (FfmpegProcess process : processes) process.close(); }
    }
    static boolean legacyFrameSync(String version) {
        java.util.regex.Matcher match = java.util.regex.Pattern.compile("(?i)ffmpeg version\\s+n?(\\d+)\\.").matcher(version);
        return match.find() && Integer.parseInt(match.group(1)) < 5;
    }
    static List<String> frameSyncArguments(String executable) {
        return LEGACY_FRAME_SYNC.getOrDefault(executable, false) ? List.of("-vsync", "0") : List.of("-fps_mode", "passthrough");
    }
    static String inputPixelFormat(String encoder) {
        return switch (encoder) {
            case "h264_nvenc", "h264_amf" -> "bgra";
            case "h264_qsv" -> "nv12";
            default -> "yuv420p";
        };
    }
    static List<String> codecArguments(String encoder) { return codecArguments(encoder, 0); }
    static List<String> codecArguments(String encoder, int bitrateKbps) {
        validateBitrate(bitrateKbps);
        List<String> result = new ArrayList<>(List.of("-c:v", encoder, "-bf", "0"));
        if (bitrateKbps == 0) {
            switch (encoder) {
                case "h264_nvenc" -> result.addAll(List.of("-preset", "fast", "-rc", "vbr", "-cq", "23", "-b:v", "0"));
                case "h264_amf" -> result.addAll(List.of("-quality", "speed", "-rc", "cqp", "-qp_i", "22", "-qp_p", "24"));
                case "h264_qsv" -> result.addAll(List.of("-preset", "veryfast", "-global_quality", "23"));
                case "libx264" -> result.addAll(List.of("-preset", "ultrafast", "-tune", "zerolatency", "-crf", "23", "-threads", "4"));
                default -> throw new IllegalArgumentException("Unsupported recording encoder");
            }
        } else {
            switch (encoder) {
                case "h264_nvenc" -> result.addAll(List.of("-preset", "fast", "-rc", "cbr"));
                case "h264_amf" -> result.addAll(List.of("-quality", "speed", "-rc", "cbr"));
                case "h264_qsv" -> result.addAll(List.of("-preset", "veryfast"));
                case "libx264" -> result.addAll(List.of("-preset", "ultrafast", "-tune", "zerolatency", "-threads", "4"));
                default -> throw new IllegalArgumentException("Unsupported recording encoder");
            }
            String bitrate = bitrateKbps + "k";
            result.addAll(List.of("-b:v", bitrate, "-maxrate", bitrate, "-bufsize", (bitrateKbps * 2) + "k"));
        }
        return result;
    }
    private static void validateBitrate(int bitrateKbps) {
        CaptureOptions.validateBitrate(bitrateKbps);
    }
    List<String> encodeCommand(int width, int height, int fps, Path output, boolean mp4) {
        return encodeCommand(width, height, fps, output, mp4, 0);
    }
    List<String> encodeCommand(int width, int height, int fps, Path output, boolean mp4, int bitrateKbps) {
        if (!available()) throw new IllegalStateException("No H.264 encoder is available");
        List<String> command = new ArrayList<>(List.of(executable, "-hide_banner", "-loglevel", "error", "-nostdin", "-filter_threads", "1",
                "-f", "rawvideo", "-pixel_format", "bgra", "-video_size", width + "x" + height,
                "-framerate", Integer.toString(fps), "-i", "pipe:0", "-an"));
        command.addAll(codecArguments(encoder, bitrateKbps));
        command.addAll(frameSyncArguments(executable));
        // Padding preserves odd legacy dimensions, which H.264 4:2:0 cannot encode directly.
        command.addAll(List.of("-vf", "pad=ceil(iw/2)*2:ceil(ih/2)*2", "-pix_fmt", inputPixelFormat(encoder)));
        if (mp4) command.addAll(List.of("-movflags", "+faststart", "-f", "mp4"));
        else command.addAll(List.of("-cluster_time_limit", "1000", "-flush_packets", "1", "-f", "matroska"));
        command.addAll(List.of("-y", output.toString()));
        return command;
    }
    boolean available() { return executable != null && encoder != null; }
    String executable() { return executable; }
    String encoder() { return encoder; }
    public boolean hardwareAccelerated() { return available() && !encoder.equals("libx264"); }
    public String description() {
        if (!available()) return detail == null ? "Compatible JPEG capture" : detail;
        String base = switch (encoder) {
            case "h264_nvenc" -> "NVIDIA NVENC · H.264";
            case "h264_amf" -> "AMD AMF · H.264";
            case "h264_qsv" -> "Intel Quick Sync · H.264";
            default -> "Software H.264 · FFmpeg";
        };
        return encoder.equals("libx264") && detail != null && !detail.isBlank() ? base + " · " + detail : base;
    }
}
