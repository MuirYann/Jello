package com.mentalfrostbyte.jello.util.client.recording;

/** Silent video export settings. The original constructor retains exact MJPEG/AVI compatibility. */
public final class ExportOptions {
    public enum Format { AVI_MJPEG, MP4_H264, AUTO }
    public final int width;
    public final int height;
    public final int fps;
    public final boolean includeHud;
    public final Format format;

    public ExportOptions(int width, int height, int fps, boolean includeHud) {
        this(width, height, fps, includeHud, Format.AVI_MJPEG);
    }
    public ExportOptions(int width, int height, int fps, boolean includeHud, Format format) {
        if (width < 16 || height < 16 || width > 3840 || height > 2160
                || (long) width * height > 3840L * 2160L) {
            throw new IllegalArgumentException("Export dimensions must be 16x16 through 3840x2160");
        }
        if (fps < 1 || fps > 200) throw new IllegalArgumentException("Export frame rate must be 1 through 200");
        if (format == null) throw new IllegalArgumentException("Choose an export format");
        if (format == Format.MP4_H264 && ((width & 1) != 0 || (height & 1) != 0)) {
            throw new IllegalArgumentException("H.264 MP4 requires even output dimensions");
        }
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.includeHud = includeHud;
        this.format = format;
    }
    public int width() { return width; }
    public int height() { return height; }
    public int fps() { return fps; }
    public boolean includeHud() { return includeHud; }
    public Format format() { return format; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getFps() { return fps; }
    public boolean isIncludeHud() { return includeHud; }
}
