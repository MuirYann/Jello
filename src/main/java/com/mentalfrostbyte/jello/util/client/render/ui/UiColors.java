package com.mentalfrostbyte.jello.util.client.render.ui;

/** Straight-alpha colors at the UI API boundary. */
public final class UiColors {
    private UiColors() { }
    public static float opacity(float value) {
        return Float.isFinite(value) ? Math.max(0.0F, Math.min(1.0F, value)) : 0.0F;
    }
    public static int multiplyAlpha(int color, float opacity) {
        int alpha = Math.round((color >>> 24) * opacity(opacity));
        return alpha << 24 | color & 0xFFFFFF;
    }
    public static int withAlpha(int color, float opacity) {
        return Math.round(255 * opacity(opacity)) << 24 | color & 0xFFFFFF;
    }
}
