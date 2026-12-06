package com.mentalfrostbyte.jello.util.client.render.text;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.font.TextAttribute;
import java.text.AttributedString;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Pure CPU layout service. No Graphics2D allocation, Minecraft or GL initialization is needed. */
public final class TextLayouts {
    private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, false);
    private static final int MAX_ENTRIES = 2048;
    private static final long MAX_BYTES = 4L * 1024 * 1024;
    private static final Map<Key, TextLayout> CACHE = new LinkedHashMap<>(128, 0.75F, true);
    private static long cacheBytes;

    private TextLayouts() { }

    public static synchronized TextLayout layout(FontSpec spec, String value) {
        Objects.requireNonNull(spec, "spec");
        String text = value == null ? "" : value;
        Key key = new Key(spec, text, null, 0, 0);
        TextLayout cached = CACHE.get(key);
        if (cached != null) return cached;
        TextLayout result;
        if (text.isEmpty()) {
            LineMetrics metrics = spec.primary().getLineMetrics(" ", CONTEXT);
            result = new TextLayout(spec, text, null, null, 0, metrics.getAscent(),
                    metrics.getDescent(), metrics.getLeading());
        } else {
            AttributedString attributed = new AttributedString(text);
            Font previous = null;
            int runStart = 0;
            for (int i = 0; i < text.length();) {
                int cp = text.codePointAt(i);
                Font next = spec.fontFor(cp);
                if (previous != null && !next.equals(previous)) {
                    attributed.addAttribute(TextAttribute.FONT, previous, runStart, i);
                    runStart = i;
                }
                previous = next;
                i += Character.charCount(cp);
            }
            attributed.addAttribute(TextAttribute.FONT, previous, runStart, text.length());
            java.awt.font.TextLayout shaped = new java.awt.font.TextLayout(attributed.getIterator(), CONTEXT);
            result = new TextLayout(spec, text, shaped, null, shaped.getAdvance(), shaped.getAscent(),
                    shaped.getDescent(), shaped.getLeading());
        }
        store(key, result);
        return result;
    }

    /** Keeps the existing ASCII/Latin-1 atlas's integer advances and original appearance. */
    public static synchronized TextLayout layoutAtlas(FontSpec spec, String value, float[] advances,
                                                       float height, float ascent) {
        String text = value == null ? "" : value;
        Key key = new Key(spec, text, advances, height, ascent);
        TextLayout cached = CACHE.get(key);
        if (cached != null) return cached;
        float[] carets = new float[text.length() + 1];
        for (int i = 0; i < text.length(); ++i) {
            int ch = text.charAt(i);
            if (ch >= advances.length) throw new IllegalArgumentException("Text is outside atlas");
            carets[i + 1] = carets[i] + advances[ch];
        }
        TextLayout result = new TextLayout(spec, text, null, carets, carets[text.length()],
                Math.min(height, ascent), Math.max(0, height - ascent), 0);
        store(key, result);
        return result;
    }

    private static void store(Key key, TextLayout result) {
        long bytes = result.estimatedBytes();
        if (bytes > MAX_BYTES) return;
        CACHE.put(key, result);
        cacheBytes += bytes;
        Iterator<Map.Entry<Key, TextLayout>> entries = CACHE.entrySet().iterator();
        while ((CACHE.size() > MAX_ENTRIES || cacheBytes > MAX_BYTES) && entries.hasNext()) {
            Map.Entry<Key, TextLayout> entry = entries.next();
            cacheBytes -= entry.getValue().estimatedBytes();
            entries.remove();
        }
    }

    public static synchronized void clear() { CACHE.clear(); cacheBytes = 0; }
    public static synchronized int cacheSize() { return CACHE.size(); }
    public static synchronized long cacheBytes() { return cacheBytes; }

    private record Key(FontSpec spec, String text, Object atlasIdentity, float height, float ascent) { }
}
