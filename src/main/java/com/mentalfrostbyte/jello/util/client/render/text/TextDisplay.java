package com.mentalfrostbyte.jello.util.client.render.text;

/** Maps a password mask's caret positions back to complete source Unicode code points. */
public final class TextDisplay {
    private final String source;
    private final String text;
    private final int[] sourceOffsets;
    private final int maskLength;

    private TextDisplay(String source, String text, int[] sourceOffsets, int maskLength) {
        this.source = source;
        this.text = text;
        this.sourceOffsets = sourceOffsets;
        this.maskLength = maskLength;
    }

    public static TextDisplay of(String source, boolean masked, String mask) {
        source = source == null ? "" : source;
        if (!masked) return new TextDisplay(source, source, null, 0);
        if (mask == null || mask.isEmpty()) mask = "\u00b7";
        int count = source.codePointCount(0, source.length());
        int[] offsets = new int[count + 1];
        int sourceAt = 0;
        for (int i = 0; i < count; ++i) {
            offsets[i] = sourceAt;
            sourceAt = source.offsetByCodePoints(sourceAt, 1);
        }
        offsets[count] = source.length();
        return new TextDisplay(source, mask.repeat(count), offsets, mask.length());
    }

    public String text() { return text; }

    public int displayOffset(int sourceOffset) {
        int at = TextLayout.clampCodePointBoundary(source, sourceOffset);
        if (sourceOffsets == null) return at;
        return source.codePointCount(0, at) * maskLength;
    }

    public int sourceOffset(int displayOffset) {
        if (sourceOffsets == null) return TextLayout.clampCodePointBoundary(source, displayOffset);
        int item = Math.max(0, Math.min(sourceOffsets.length - 1,
                Math.round(displayOffset / (float) maskLength)));
        return sourceOffsets[item];
    }
}
