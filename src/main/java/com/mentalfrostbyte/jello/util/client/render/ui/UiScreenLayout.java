package com.mentalfrostbyte.jello.util.client.render.ui;

import com.mentalfrostbyte.jello.util.system.math.smoothing.EasingFunctions;
import com.mentalfrostbyte.jello.util.system.math.smoothing.QuadraticEasing;

/** Pure layout math shared by screen contents and their pointer transforms. */
public final class UiScreenLayout {
    private UiScreenLayout() { }

    public record Fit(float scale, int x, int y) { }
    public record Window(int x, int y, int width, int height) { }

    /** The compact Jello Maps window, shared by the Client apps. Tiny viewports remain bounded. */
    public static Window jelloWindow(int viewportWidth, int viewportHeight) {
        int width = Math.min(Math.max(1, viewportWidth), Math.max(300, Math.min(850, viewportWidth - 40)));
        int height = Math.min(Math.max(1, viewportHeight), Math.max(200, Math.min(550, viewportHeight - 80)));
        return new Window((viewportWidth - width) / 2, (viewportHeight - height) / 2, width, height);
    }

    /** Fit content plus asymmetric decoration insets without changing its logical dimensions. */
    public static Fit fit(int viewportWidth, int viewportHeight, int width, int height,
                          float left, float top, float right, float bottom, float margin) {
        float totalWidth = Math.max(1.0F, width + left + right);
        float totalHeight = Math.max(1.0F, height + top + bottom);
        float scale = Math.min(1.0F, Math.min(
                Math.max(1.0F, viewportWidth - margin * 2) / totalWidth,
                Math.max(1.0F, viewportHeight - margin * 2) / totalHeight));
        double centerX = viewportWidth * 0.5 + (left - right) * scale * 0.5;
        double centerY = viewportHeight * 0.5 + (top - bottom) * scale * 0.5;
        return new Fit(scale, (int) Math.round(centerX - width * 0.5),
                (int) Math.round(centerY - height * 0.5));
    }

    /** The full-screen dim layer remains outside this content-only opening zoom. */
    public static UiTransform openingTransform(int width, int height, float progress) {
        return modalTransform(width, height, progress, false);
    }

    public static UiTransform modalTransform(int width, int height, float progress, boolean closing) {
        float clamped = Float.isFinite(progress) ? Math.max(0.0F, Math.min(1.0F, progress)) : 0.0F;
        float eased = closing ? QuadraticEasing.easeOutQuad(clamped, 0.0F, 1.0F, 1.0F)
                : EasingFunctions.easeOutBack(clamped, 0.0F, 1.0F, 1.0F);
        float scale = 0.8F + eased * 0.2F;
        return UiTransform.IDENTITY.translate(width * 0.5, height * 0.5)
                .scale(scale, scale).translate(-width * 0.5, -height * 0.5);
    }
}
