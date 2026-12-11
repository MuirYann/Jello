package com.mentalfrostbyte.jello.util.client.recording;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Reuses one sequential FFmpeg decoder for playback/export; seeks restart only after discontinuities. */
final class VideoFrameReader implements AutoCloseable {
    private final String executable;
    private final int outputWidth, outputHeight;
    private FfmpegProcess process;
    private Path track;
    private int nextIndex;
    private int lastIndex = -1;
    private byte[] pixels;
    private boolean hardwareDecode = true;

    VideoFrameReader(RecordingStore store, int outputWidth, int outputHeight) throws IOException {
        this.outputWidth = outputWidth; this.outputHeight = outputHeight;
        try {
            EncoderCapabilities capabilities = EncoderCapabilities.detectAsync(store.directory(), "").get(EncoderCapabilities.PREPARATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            executable = capabilities.executable();
            if (executable == null) throw new IOException("Cannot read this video recording: " + capabilities.description());
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
            throw new IOException("FFmpeg detection did not complete", failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); throw new IOException("Video decoding was interrupted", interrupted);
        }
    }
    byte[] read(RecordingStore.FrameRef frame, boolean includeHud) throws IOException {
        if (!frame.isVideo()) throw new IOException("Expected a video recording frame");
        Path selected = includeHud ? frame.path().resolveSibling(VideoFrameIndex.HUD) : frame.path();
        int index = frame.videoIndex();
        if (process == null || !selected.equals(track) || index < lastIndex || index - nextIndex > frame.header().fps() * 2) {
            restart(frame, selected, index);
        }
        if (index == lastIndex) return pixels;
        try {
            return readThrough(index);
        } catch (IOException hardwareFailure) {
            if (!hardwareDecode) throw hardwareFailure;
            // Drop any partial frame and restart at the requested video ordinal in software.
            hardwareDecode = false;
            try {
                restart(frame, selected, index);
                return readThrough(index);
            } catch (IOException softwareFailure) {
                softwareFailure.addSuppressed(hardwareFailure);
                throw softwareFailure;
            }
        }
    }
    private byte[] readThrough(int index) throws IOException {
        InputStream input = process.output();
        while (nextIndex <= index) {
            int offset = 0;
            while (offset < pixels.length) {
                int count = input.read(pixels, offset, pixels.length - offset);
                if (count < 0) throw process.failure("Video track ended before the timestamp index (frame " + nextIndex + ")");
                if (count == 0) continue;
                offset += count;
            }
            lastIndex = nextIndex++;
        }
        return pixels;
    }
    private void restart(RecordingStore.FrameRef frame, Path selected, int index) throws IOException {
        close();
        if (!Files.isRegularFile(selected) || Files.isSymbolicLink(selected)) throw new IOException("Video track is unavailable");
        List<String> command = new ArrayList<>(List.of(executable, "-hide_banner", "-loglevel", "error", "-nostdin",
                "-threads", "2", "-filter_threads", "1"));
        if (hardwareDecode) command.addAll(List.of("-hwaccel", "auto"));
        else command.addAll(List.of("-hwaccel", "none"));
        if (index > 0) command.addAll(List.of("-ss", String.format(Locale.ROOT, "%.3f", Math.floor(index * 1000.0 / frame.header().fps()) / 1000.0)));
        command.addAll(List.of("-i", selected.toString(), "-map", "0:v:0", "-an", "-sn", "-dn",
                "-vf", "crop=" + frame.header().width() + ":" + frame.header().height() + ":0:0:exact=1,scale="
                        + outputWidth + ":" + outputHeight + ":flags=bilinear"));
        command.addAll(EncoderCapabilities.frameSyncArguments(executable));
        command.addAll(List.of("-pix_fmt", "bgra", "-f", "rawvideo", "pipe:1"));
        process = new FfmpegProcess(command, true);
        process.input().close();
        track = selected; nextIndex = index; lastIndex = -1;
        pixels = new byte[Math.multiplyExact(Math.multiplyExact(outputWidth, outputHeight), 4)];
    }
    BufferedImage image(RecordingStore.FrameRef frame, boolean includeHud) throws IOException {
        return image(read(frame, includeHud), outputWidth, outputHeight);
    }
    static BufferedImage image(byte[] bgra, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] target = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int pixel = 0, offset = 0; pixel < target.length; pixel++, offset += 4) {
            target[pixel] = ((bgra[offset + 2] & 255) << 16) | ((bgra[offset + 1] & 255) << 8) | (bgra[offset] & 255);
        }
        return image;
    }
    static byte[] bgra(BufferedImage image) {
        int width = image.getWidth(), height = image.getHeight();
        int[] rgb = image.getRGB(0, 0, width, height, null, 0, width);
        byte[] pixels = new byte[Math.multiplyExact(rgb.length, 4)];
        for (int index = 0, offset = 0; index < rgb.length; index++, offset += 4) {
            int color = rgb[index];
            pixels[offset] = (byte) color; pixels[offset + 1] = (byte) (color >>> 8); pixels[offset + 2] = (byte) (color >>> 16); pixels[offset + 3] = (byte) 255;
        }
        return pixels;
    }
    @Override public void close() {
        if (process != null) { process.close(); process = null; }
        track = null; lastIndex = -1; pixels = null;
    }
}
