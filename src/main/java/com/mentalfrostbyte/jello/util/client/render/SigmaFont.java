package com.mentalfrostbyte.jello.util.client.render;

import com.mentalfrostbyte.jello.util.client.render.text.FontSpec;
import com.mentalfrostbyte.jello.util.client.render.text.TextLayout;
import com.mentalfrostbyte.jello.util.client.render.text.TextLayouts;
import com.mentalfrostbyte.jello.util.client.render.text.TextRenderer;

/** Compatibility entry point for Unicode HUD text, using the shared layout/texture services. */
public final class SigmaFont {
    private static final FontSpec DEFAULT_FONT = FontSpec.of(FontSpec.fallbackFont());

    private SigmaFont() { }

    public static TextLayout layout(String text, int size) {
        return TextLayouts.layout(DEFAULT_FONT.withSize(Math.max(1, size)), text);
    }

    public static int width(String text, int size) {
        return Math.round(layout(text, size).getAdvance());
    }

    public static int height(int size) {
        return Math.round(layout("", size).getHeight());
    }

    public static int lineHeight(int size) {
        return Math.round(layout("", size).getLineHeight());
    }

    public static void draw(String text, float x, float y, int size, int color) {
        draw(text, x, y, size, color, 1.0F);
    }

    public static void draw(String text, float x, float y, int size, int color, float opacity) {
        float alpha = Math.max(0.0F, Math.min(1.0F, opacity));
        int tint = (Math.round((color >>> 24) * alpha) << 24) | (color & 0xFFFFFF);
        TextRenderer.draw(layout(text, size), x, y, tint);
    }

    public static void drawBottomAligned(String text, float x, float bottomY, int size, int color) {
        TextLayout layout = layout(text, size);
        TextRenderer.draw(layout, x, bottomY - layout.getHeight(), color);
    }

    /** Render-thread release, also used by the resource-reload/shutdown owner. */
    public static void cleanup() { TextRenderer.cleanup(); }
}
