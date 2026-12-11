package com.mentalfrostbyte.jello.util.client.recording;

import java.util.ArrayList;
import java.util.List;

/** Package-level selection regression; it uses synthetic probe results and never starts FFmpeg. */
public final class EncoderCompatibilityCheck {
    private static int assertions;

    public static void main(String[] args) {
        executableOrder();
        hardwareAcrossToolsPrecedesSoftware();
        softwareFallbackRetainsSafeHardwareDiagnostics();
        System.out.println("PASSED: " + assertions + " encoder compatibility assertions");
    }

    private static void executableOrder() {
        List<String> paths = EncoderCapabilities.configuredExecutables("\"C:\\custom\\ffmpeg.exe\"", "D:\\env\\ffmpeg.exe");
        check(paths.equals(List.of("C:\\custom\\ffmpeg.exe", "D:\\env\\ffmpeg.exe")),
                "sigma.ffmpeg precedes SIGMA_FFMPEG and quotes are normalized");
        check(EncoderCapabilities.configuredExecutables("same.exe", "same.exe").equals(List.of("same.exe")),
                "duplicate configured paths are probed once");
    }

    private static void hardwareAcrossToolsPrecedesSoftware() {
        List<EncoderCapabilities.ToolEncoders> tools = List.of(
                new EncoderCapabilities.ToolEncoders("ffmpeg-9.1", List.of("h264_nvenc", "h264_amf", "h264_qsv", "libx264")),
                new EncoderCapabilities.ToolEncoders("ffmpeg-4.4", List.of("h264_nvenc", "h264_amf", "h264_qsv", "libx264")));
        List<String> attempts = new ArrayList<>();
        EncoderCapabilities selected = EncoderCapabilities.chooseEncoder(tools, (tool, encoder) -> {
            attempts.add(tool + ":" + encoder);
            if (tool.equals("ffmpeg-9.1") && encoder.equals("h264_nvenc")) {
                return EncoderCapabilities.ProbeResult.failed("Driver does not support the required nvenc API version. Required: 13.1 Found: 11.1");
            }
            if (tool.equals("ffmpeg-9.1") && encoder.equals("h264_amf")) {
                return EncoderCapabilities.ProbeResult.failed("DLL amfrt64.dll failed to open; credential=must-not-appear");
            }
            if (tool.equals("ffmpeg-9.1") && encoder.equals("h264_qsv")) {
                return EncoderCapabilities.ProbeResult.failed("Error creating a MFX session: -9");
            }
            if (tool.equals("ffmpeg-9.1") && encoder.equals("libx264")) return EncoderCapabilities.ProbeResult.passed();
            if (tool.equals("ffmpeg-4.4") && encoder.equals("h264_nvenc")) return EncoderCapabilities.ProbeResult.passed();
            return EncoderCapabilities.ProbeResult.failed("synthetic failure");
        });
        check(selected != null && selected.executable().equals("ffmpeg-4.4") && selected.encoder().equals("h264_nvenc"),
                "later FFmpeg hardware encoder is preferred to first FFmpeg software encoder");
        check(!attempts.contains("ffmpeg-9.1:libx264"), "software probing waits until every tool hardware candidate is checked");
    }

    private static void softwareFallbackRetainsSafeHardwareDiagnostics() {
        List<EncoderCapabilities.ToolEncoders> tools = List.of(
                new EncoderCapabilities.ToolEncoders("ffmpeg-9.1", List.of("h264_nvenc", "h264_amf", "h264_qsv", "libx264")));
        EncoderCapabilities selected = EncoderCapabilities.chooseEncoder(tools, (tool, encoder) -> {
            if (encoder.equals("h264_nvenc")) return EncoderCapabilities.ProbeResult.failed(
                    "Driver does not support the required nvenc API version. Required: 13.1 Found: 11.1. The minimum required Nvidia driver for nvenc is 610.00 or newer.");
            if (encoder.equals("h264_amf")) return EncoderCapabilities.ProbeResult.failed("DLL amfrt64.dll failed to open; credential=must-not-appear");
            if (encoder.equals("h264_qsv")) return EncoderCapabilities.ProbeResult.failed("Error creating a MFX session: -9");
            return EncoderCapabilities.ProbeResult.passed();
        });
        String description = selected.description();
        check(selected.encoder().equals("libx264") && description.contains("Software H.264"), "software is selected after hardware probes fail");
        check(description.contains("NVENC API mismatch") && description.contains("13.1") && description.contains("11.1")
                        && description.contains("610.00"), "software description gives a readable NVENC driver/API reason");
        check(description.contains("AMF runtime DLL") && description.contains("Quick Sync / Media SDK"),
                "software description summarizes AMF and QSV failures");
        check(!description.contains("must-not-appear") && description.length() <= 600,
                "diagnostic is bounded and does not echo arbitrary probe text");
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
