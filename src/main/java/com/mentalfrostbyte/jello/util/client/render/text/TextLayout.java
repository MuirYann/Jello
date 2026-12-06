package com.mentalfrostbyte.jello.util.client.render.text;

import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.font.TextHitInfo;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;

/** One immutable single-line layout, shared by measurement, rasterization and editing. */
public final class TextLayout {
    private static final FontRenderContext ATLAS_CONTEXT = new FontRenderContext(null, true, false);
    private final FontSpec font;
    private final GlyphVector atlasGlyphs;
    private final String text;
    private final java.awt.font.TextLayout shaped;
    private final float[] atlasCarets;
    private final float advance;
    private final float ascent;
    private final float descent;
    private final float leading;
    private final Rectangle2D inkBounds;

    TextLayout(FontSpec font, String text, java.awt.font.TextLayout shaped, float[] atlasCarets,
               float advance, float ascent, float descent, float leading) {
        this.font = font;
        this.text = text;
        this.shaped = shaped;
        this.atlasCarets = atlasCarets;
        this.advance = advance;
        this.ascent = ascent;
        this.descent = descent;
        this.leading = leading;
        if (atlasCarets != null && !text.isEmpty()) {
            this.atlasGlyphs = font.primary().createGlyphVector(ATLAS_CONTEXT, text);
            // Preserve Slick's original logical advances even when rasterized at 2x/4x.
            for (int i = 0; i <= atlasGlyphs.getNumGlyphs(); ++i) {
                atlasGlyphs.setGlyphPosition(i, new Point2D.Float(atlasCarets[i], 0));
            }
            this.inkBounds = atlasGlyphs.getVisualBounds();
        } else {
            this.atlasGlyphs = null;
            this.inkBounds = shaped == null ? new Rectangle2D.Float(0, -ascent, advance, ascent + descent)
                    : shaped.getBounds();
        }
    }

    public FontSpec getFont() { return font; }
    public String getText() { return text; }
    public float getAdvance() { return advance; }
    public float getAscent() { return ascent; }
    public float getDescent() { return descent; }
    public float getHeight() { return ascent + descent; }
    public float getLineHeight() { return ascent + descent + leading; }
    public boolean isAtlas() { return atlasCarets != null; }
    public boolean isEmpty() { return text.isEmpty(); }
    public Rectangle2D getInkBounds() { return (Rectangle2D) inkBounds.clone(); }

    /** Insertion positions use UTF-16 offsets but never split a surrogate pair. */
    public int clampBoundary(int offset) { return clampCodePointBoundary(text, offset); }

    public float caretX(int utf16Offset) {
        int offset = clampBoundary(utf16Offset);
        if (atlasCarets != null) return atlasCarets[offset];
        if (shaped == null) return 0.0F;
        return shaped.getCaretInfo(TextHitInfo.leading(offset))[0];
    }

    /** Finds the closest legal caret in this complete layout, not a separately shaped prefix. */
    public int hitTest(float x) {
        if (text.isEmpty()) return 0;
        if (shaped != null) {
            return clampBoundary(shaped.hitTestChar(x, 0).getInsertionIndex());
        }
        int best = 0;
        float distance = Float.POSITIVE_INFINITY;
        for (int i = 0; i <= text.length(); i = nextBoundaryAfter(i)) {
            float candidate = Math.abs(caretX(i) - x);
            if (candidate < distance) { best = i; distance = candidate; }
            if (i == text.length()) break;
        }
        return best;
    }

    /** Logical selection shape expressed relative to the layout's top edge. */
    public Shape selectionShape(int first, int last) {
        int start = clampBoundary(Math.min(first, last));
        int end = clampBoundary(Math.max(first, last));
        if (shaped != null) {
            return java.awt.geom.AffineTransform.getTranslateInstance(0, ascent)
                    .createTransformedShape(shaped.getLogicalHighlightShape(start, end));
        }
        return new Rectangle2D.Float(caretX(start), 0, caretX(end) - caretX(start), getHeight());
    }

    /** Called by the raster backend; mixed scripts retain their complete shaped runs. */
    public void draw(Graphics2D graphics, float x, float top) {
        if (shaped != null) shaped.draw(graphics, x, top + ascent);
        else if (atlasGlyphs != null) graphics.drawGlyphVector(atlasGlyphs, x, top + ascent);
    }

    long estimatedBytes() { return 192L + text.length() * (atlasCarets == null ? 24L : 36L); }

    private int nextBoundaryAfter(int offset) { return nextCodePointBoundary(text, offset); }

    public static int clampCodePointBoundary(String value, int offset) {
        int at = Math.max(0, Math.min(value.length(), offset));
        if (at > 0 && at < value.length() && Character.isHighSurrogate(value.charAt(at - 1))
                && Character.isLowSurrogate(value.charAt(at))) --at;
        return at;
    }

    public static int previousCodePointBoundary(String value, int offset) {
        int at = clampCodePointBoundary(value, offset);
        return at == 0 ? 0 : value.offsetByCodePoints(at, -1);
    }

    public static int nextCodePointBoundary(String value, int offset) {
        int at = clampCodePointBoundary(value, offset);
        return at == value.length() ? at : value.offsetByCodePoints(at, 1);
    }
}
