package com.mentalfrostbyte.jello.util.client.render.text;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Immutable logical font identity. Font size is expressed in Jello logical pixels. */
public record FontSpec(Font primary, Font fallback) {
    public FontSpec {
        primary = Objects.requireNonNull(primary, "primary");
        fallback = Objects.requireNonNull(fallback, "fallback").deriveFont(primary.getStyle(), primary.getSize2D());
    }

    public static FontSpec of(Font primary) {
        return new FontSpec(primary, fallbackFont());
    }

    public static Font fallbackFont() {
        return FallbackHolder.FONT;
    }

    public FontSpec withSize(float size) {
        if (!Float.isFinite(size) || size <= 0.0F) {
            throw new IllegalArgumentException("Font size must be finite and positive");
        }
        return new FontSpec(primary.deriveFont(size), fallback.deriveFont(size));
    }

    Font fontFor(int codePoint) {
        if (primary.canDisplay(codePoint)) return primary;
        if (fallback.canDisplay(codePoint)) return fallback;
        // Logical Dialog delegates missing characters to the platform composite font.
        return new Font(Font.DIALOG, primary.getStyle(), 1).deriveFont(primary.getSize2D());
    }

    private static final class FallbackHolder {
        private static final Font FONT = resolve();

        private static Font resolve() {
            Set<String> available = new HashSet<>(Arrays.asList(
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
            for (String family : new String[]{"Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC",
                    "Noto Sans CJK SC", "Source Han Sans SC", "WenQuanYi Micro Hei", "Arial Unicode MS"}) {
                if (available.contains(family)) return new Font(family, Font.PLAIN, 16);
            }
            return new Font(Font.DIALOG, Font.PLAIN, 16);
        }
    }
}
