package com.mentalfrostbyte.jello.util.client.recording;

/** Limits for real source capture. Smaller windows are kept at their native size; zero bitrate means Auto. */
public record CaptureOptions(int width, int height, int fps, int bitrateKbps) {
    public static final int MAX_WIDTH = 3840;
    public static final int MAX_HEIGHT = 2160;
    public static final int MAX_FPS = 200;
    public static final int MAX_BITRATE_KBPS = 200_000;
    public static final CaptureOptions DEFAULT = new CaptureOptions(1920, 1080, 60, 0);

    /** Existing three-argument callers retain automatic quality settings. */
    public CaptureOptions(int width, int height, int fps) { this(width, height, fps, 0); }

    public CaptureOptions {
        if (width < 16 || width > MAX_WIDTH || height < 16 || height > MAX_HEIGHT) {
            throw new IllegalArgumentException("Capture dimensions must be 16x16 through 3840x2160");
        }
        if (fps < 1 || fps > MAX_FPS) throw new IllegalArgumentException("Capture frame rate must be 1 through 200");
        validateBitrate(bitrateKbps);
    }

    static void validateBitrate(int bitrateKbps) {
        if (bitrateKbps < 0 || bitrateKbps > MAX_BITRATE_KBPS) {
            throw new IllegalArgumentException("Video bitrate must be Auto (0) or 1 through 200000 Kbps");
        }
    }

    /** Preserve aspect ratio, use codec-friendly even sizes and never upscale the game. */
    public int[] fit(int sourceWidth, int sourceHeight) {
        if (sourceWidth < 2 || sourceHeight < 2) throw new IllegalArgumentException("The game window is minimized");
        double scale = Math.min(1.0, Math.min(width / (double) sourceWidth, height / (double) sourceHeight));
        return new int[] { Math.max(2, ((int) Math.floor(sourceWidth * scale)) & ~1),
                Math.max(2, ((int) Math.floor(sourceHeight * scale)) & ~1) };
    }
}
