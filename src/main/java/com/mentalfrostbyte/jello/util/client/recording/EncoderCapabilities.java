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
import java.util.concurrent.Executors;

/** Immutable result of real, bounded encode probes; a GPU name alone never enables hardware encoding. */
public final class EncoderCapabilities {
    private static final ExecutorService DETECTOR = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "sigma-recording-encoder-probe");
        thread.setDaemon(true);
        return thread;
    });
    private static final ConcurrentHashMap<String, CompletableFuture<EncoderCapabilities>> DETECTIONS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Boolean> LEGACY_FRAME_SYNC = new ConcurrentHashMap<>();
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(6);
    private final String executable;
    private final String encoder;
    private final List<String> candidates;
    private final String detail;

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
        String key = directory + "\n" + vendor + "\n" + configured + "\n" + environment;
        return DETECTIONS.computeIfAbsent(key, ignored -> CompletableFuture.supplyAsync(() -> detect(directory, vendor), DETECTOR));
    }
    static EncoderCapabilities unavailable(String reason) { return new EncoderCapabilities(null, null, List.of(), reason); }
    private static EncoderCapabilities detect(Path directory, String vendor) {
        List<String> encoders = encoderOrder(vendor);
        for (String tool : findExecutables(directory)) {
            try {
                String version = FfmpegProcess.capture(List.of(tool, "-hide_banner", "-version"), Duration.ofSeconds(3));
                LEGACY_FRAME_SYNC.put(tool, legacyFrameSync(version));
            } catch (IOException | RuntimeException unavailable) { continue; }
            for (String candidate : encoders) {
                if (probe(tool, candidate, 128, 128, 30, 1)) return new EncoderCapabilities(tool, candidate, encoders, null);
            }
            return new EncoderCapabilities(tool, null, encoders, "FFmpeg has no working H.264 encoder; using compatible JPEG capture");
        }
        return unavailable("FFmpeg unavailable; using compatible JPEG capture");
    }
    private static List<String> findExecutables(Path directory) {
        Set<String> paths = new LinkedHashSet<>();
        addConfigured(paths, System.getProperty("sigma.ffmpeg"));
        addConfigured(paths, System.getenv("SIGMA_FFMPEG"));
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
    EncoderCapabilities forFormat(int width, int height, int fps, int tracks, int bitrateMbps) {
        validateBitrate(bitrateMbps);
        if (!available()) return this;
        List<String> order = new ArrayList<>();
        order.add(encoder);
        for (String candidate : candidates) if (!order.contains(candidate)) order.add(candidate);
        for (String candidate : order) {
            if (probe(executable, candidate, width, height, fps, tracks, bitrateMbps)) {
                return new EncoderCapabilities(executable, candidate, candidates, null);
            }
        }
        return new EncoderCapabilities(executable, null, candidates, "No encoder supports this capture format; using compatible JPEG capture");
    }
    EncoderCapabilities softwareFallback(int width, int height, int fps, int tracks) {
        return softwareFallback(width, height, fps, tracks, 0);
    }
    EncoderCapabilities softwareFallback(int width, int height, int fps, int tracks, int bitrateMbps) {
        validateBitrate(bitrateMbps);
        if (executable != null && probe(executable, "libx264", width, height, fps, tracks, bitrateMbps)) {
            return new EncoderCapabilities(executable, "libx264", candidates, null);
        }
        return new EncoderCapabilities(executable, null, candidates, "Hardware encoder could not start; using compatible JPEG capture");
    }
    private static boolean probe(String tool, String encoder, int width, int height, int fps, int tracks) {
        return probe(tool, encoder, width, height, fps, tracks, 0);
    }
    private static boolean probe(String tool, String encoder, int width, int height, int fps, int tracks, int bitrateMbps) {
        List<FfmpegProcess> processes = new ArrayList<>();
        long deadline = System.nanoTime() + PROBE_TIMEOUT.toNanos();
        try {
            for (int index = 0; index < tracks; index++) {
                List<String> command = new ArrayList<>(List.of(tool, "-hide_banner", "-loglevel", "error", "-nostdin", "-filter_threads", "1",
                        "-f", "rawvideo", "-pixel_format", "bgra", "-video_size", width + "x" + height,
                        "-framerate", Integer.toString(fps), "-i", "pipe:0", "-an"));
                command.addAll(codecArguments(encoder, bitrateMbps));
                command.addAll(List.of("-vf", "pad=ceil(iw/2)*2:ceil(ih/2)*2", "-pix_fmt", inputPixelFormat(encoder), "-f", "null", "-"));
                FfmpegProcess process = new FfmpegProcess(command, false);
                process.ioTimeout(PROBE_TIMEOUT);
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
                if (remaining <= 0) return false;
                process.finish(Duration.ofNanos(remaining));
            }
            return true;
        } catch (IOException | RuntimeException failure) { return false; }
        finally { for (FfmpegProcess process : processes) process.close(); }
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
    static List<String> codecArguments(String encoder, int bitrateMbps) {
        validateBitrate(bitrateMbps);
        List<String> result = new ArrayList<>(List.of("-c:v", encoder, "-bf", "0"));
        if (bitrateMbps == 0) {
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
            String bitrate = bitrateMbps + "M";
            result.addAll(List.of("-b:v", bitrate, "-maxrate", bitrate, "-bufsize", (bitrateMbps * 2) + "M"));
        }
        return result;
    }
    private static void validateBitrate(int bitrateMbps) {
        if (bitrateMbps < 0 || bitrateMbps > CaptureOptions.MAX_BITRATE_MBPS) {
            throw new IllegalArgumentException("Video bitrate must be Auto (0) or 1 through 200 Mbps");
        }
    }
    List<String> encodeCommand(int width, int height, int fps, Path output, boolean mp4) {
        return encodeCommand(width, height, fps, output, mp4, 0);
    }
    List<String> encodeCommand(int width, int height, int fps, Path output, boolean mp4, int bitrateMbps) {
        if (!available()) throw new IllegalStateException("No H.264 encoder is available");
        List<String> command = new ArrayList<>(List.of(executable, "-hide_banner", "-loglevel", "error", "-nostdin", "-filter_threads", "1",
                "-f", "rawvideo", "-pixel_format", "bgra", "-video_size", width + "x" + height,
                "-framerate", Integer.toString(fps), "-i", "pipe:0", "-an"));
        command.addAll(codecArguments(encoder, bitrateMbps));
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
        return switch (encoder) {
            case "h264_nvenc" -> "NVIDIA NVENC · H.264";
            case "h264_amf" -> "AMD AMF · H.264";
            case "h264_qsv" -> "Intel Quick Sync · H.264";
            default -> "Software H.264 · FFmpeg";
        };
    }
}
