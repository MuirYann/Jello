package com.mentalfrostbyte.jello.util.client.render;

import com.mentalfrostbyte.jello.util.client.render.text.FontSpec;
import com.mentalfrostbyte.jello.util.client.render.text.TextLayout;
import com.mentalfrostbyte.jello.util.client.render.text.TextLayouts;
import com.mentalfrostbyte.jello.util.client.render.text.TextRenderer;

import java.awt.Font;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Compatibility name retained for existing music/UI callers. The implementation uses
 * shared AWT shaping and bounded OpenGL text textures, not a native Skija context.
 */
public final class SkijaFontRenderer {
    public enum FontWeight { LIGHT, MEDIUM, REGULAR }

    private static boolean initialized;
    private static Font regularFont;
    private static Font customFont;
    private static String customTypefaceKey = "";

    private SkijaFontRenderer() { }

    public static void init(int width, int height) {
        if (regularFont == null) regularFont = FontSpec.fallbackFont();
        initialized = true;
    }

    public static boolean ensureInitialized(int width, int height) {
        if (!initialized) init(width, height);
        return initialized;
    }

    public static boolean ensureInitialized() { return ensureInitialized(0, 0); }
    public static boolean isInitialized() { return initialized; }
    public static void beginFrame(int width, int height) { ensureInitialized(width, height); }
    public static void endFrame() { }

    /** Must be called on the render thread. The shared cache owns all text textures. */
    public static void cleanup() { TextRenderer.cleanup(); }

    public static boolean setCustomTypeface(byte[] bytes, String key) {
        if (bytes == null || bytes.length == 0 || key == null || key.isEmpty()) return false;
        try {
            Font font = Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(bytes));
            customFont = font;
            customTypefaceKey = key;
            cleanup();
            return true;
        } catch (java.awt.FontFormatException | IOException exception) {
            return false;
        }
    }

    public static void clearCustomTypeface() {
        if (customFont != null) cleanup();
        customFont = null;
        customTypefaceKey = "";
    }

    public static boolean hasCustomTypeface(String key) {
        return customFont != null && key != null && key.equals(customTypefaceKey);
    }

    public static boolean hasCustomTypeface() { return customFont != null; }

    public static TextLayout layout(String text, float fontSize, FontWeight weight) {
        ensureInitialized();
        Font base = customFont != null ? customFont : regularFont;
        int style = weight == FontWeight.MEDIUM ? Font.BOLD : Font.PLAIN;
        return TextLayouts.layout(FontSpec.of(base.deriveFont(style, Math.max(1.0F, fontSize))), text);
    }

    public static void drawText(String text, float x, float y, float fontSize, int color) {
        TextLayout layout = layout(text, fontSize, FontWeight.REGULAR);
        // Preserve the existing music caller's y + 0.8 * size baseline convention.
        TextRenderer.draw(layout, x, y + fontSize * 0.8F - layout.getAscent(), color);
    }

    public static void drawCustomText(String text, float x, float y, float fontSize, int color) {
        drawText(text, x, y, fontSize, color);
    }

    public static void drawGuiText(String text, float x, float top, float fontSize, int color, FontWeight weight) {
        TextRenderer.draw(layout(text, fontSize, weight), x, top, color);
    }

    public static float getTextWidth(String text, float fontSize) {
        return getTextWidth(text, fontSize, FontWeight.REGULAR);
    }

    public static float getTextWidth(String text, float fontSize, FontWeight weight) {
        return layout(text, fontSize, weight).getAdvance();
    }

    public static float getCustomTextWidth(String text, float fontSize) {
        return getTextWidth(text, fontSize, FontWeight.REGULAR);
    }
}
