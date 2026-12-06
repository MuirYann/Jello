package com.mentalfrostbyte.jello.util.client.render.text;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;

/** Standalone CPU checks; no Minecraft, GLFW natives, OpenGL or installed test framework. */
public final class TextLayoutCheck {
    private static int checks;

    public static void main(String[] args) {
        FontSpec font = FontSpec.of(new Font(Font.SANS_SERIF, Font.PLAIN, 20));
        checkEmptyAndCache(font);
        checkMixedCarets(font);
        checkCodePointBoundaries(font);
        checkPasswordMapping(font);
        checkAtlasCompatibility(font);
        checkAtlasRasterScale(font);
        checkRasterMatchesLayout(font);
        checkCacheBudget(font);
        System.out.println("PASSED: " + checks + " shared text layout assertions");
    }

    private static void checkEmptyAndCache(FontSpec font) {
        TextLayouts.clear();
        TextLayout empty = TextLayouts.layout(font, null);
        require(empty.getAdvance() == 0 && empty.caretX(0) == 0 && empty.hitTest(100) == 0, "empty carets");
        require(empty.getAscent() > 0 && empty.getHeight() >= empty.getAscent(), "empty line metrics");
        TextLayout first = TextLayouts.layout(font, "Jello 中文");
        require(first == TextLayouts.layout(font, "Jello 中文"), "layout cache identity");
        require(first != TextLayouts.layout(font.withSize(24), "Jello 中文"), "size in cache identity");
        FontSpec bold = FontSpec.of(font.primary().deriveFont(Font.BOLD));
        require(first != TextLayouts.layout(bold, "Jello 中文"), "weight in cache identity");
    }

    private static void checkMixedCarets(FontSpec font) {
        String text = "ABC中文 123";
        TextLayout layout = TextLayouts.layout(font, text);
        require(!layout.isAtlas(), "mixed string uses one shaped layout");
        require(layout.getAdvance() > 0, "mixed advance");
        float previous = -1;
        for (int i = 0; i <= text.length(); ++i) {
            float caret = layout.caretX(i);
            require(Float.isFinite(caret) && caret >= previous, "LTR carets stay ordered");
            require(layout.hitTest(caret) == i, "hit at complete-layout caret " + i);
            previous = caret;
        }
        Rectangle2D selection = layout.selectionShape(3, 5).getBounds2D();
        near((float) selection.getMinX(), layout.caretX(3), 0.01F, "selection begins at shaped caret");
        near((float) selection.getMaxX(), layout.caretX(5), 0.01F, "selection ends at shaped caret");
        require(layout.hitTest(-100) == 0 && layout.hitTest(10000) == text.length(), "mouse clamps outside field");

        TextLayout rtl = TextLayouts.layout(font, "ABC אבג 123");
        for (int i = 0; i <= rtl.getText().length(); ++i) {
            require(Float.isFinite(rtl.caretX(i)), "bidi caret is finite");
            int hit = rtl.hitTest(rtl.caretX(i));
            require(hit >= 0 && hit <= rtl.getText().length(), "bidi hit is legal");
        }
    }

    private static void checkCodePointBoundaries(FontSpec font) {
        String text = "A\uD83D\uDE03中";
        TextLayout layout = TextLayouts.layout(font, text);
        require(layout.clampBoundary(2) == 1, "surrogate interior clamps before pair");
        require(TextLayout.nextCodePointBoundary(text, 1) == 3, "right crosses full pair");
        require(TextLayout.previousCodePointBoundary(text, 3) == 1, "left crosses full pair");
        require(TextLayout.nextCodePointBoundary(text, text.length()) == text.length(), "right at end");
        require(TextLayout.previousCodePointBoundary(text, 0) == 0, "left at start");
        for (int x = -2; x < Math.ceil(layout.getAdvance()) + 2; ++x) {
            int hit = layout.hitTest(x);
            require(hit != 2, "mouse never splits surrogate pair");
        }
        String afterBackspace = text.substring(0, TextLayout.previousCodePointBoundary(text, 3)) + text.substring(3);
        require(afterBackspace.equals("A中"), "backspace removes complete supplementary code point");
        TextLayout combining = TextLayouts.layout(font, "e\u0301中文");
        require(combining.getAdvance() > 0 && Float.isFinite(combining.caretX(2)), "combining sequence shaped as a whole");
    }

    private static void checkPasswordMapping(FontSpec font) {
        String source = "A\uD83D\uDE03中";
        TextDisplay masked = TextDisplay.of(source, true, "\u00b7");
        require(masked.text().equals("\u00b7\u00b7\u00b7"), "one mask per code point");
        require(masked.displayOffset(3) == 2 && masked.sourceOffset(2) == 3, "mask maps complete pair");
        require(masked.displayOffset(2) == 1, "mask clamps source surrogate interior");
        TextDisplay multi = TextDisplay.of(source, true, "**");
        require(multi.displayOffset(3) == 4 && multi.sourceOffset(4) == 3, "multi-character mask mapping");
        TextDisplay plain = TextDisplay.of(source, false, "*");
        require(plain.text().equals(source) && plain.sourceOffset(2) == 1, "unmasked mapping uses code points");
        TextLayout layout = TextLayouts.layout(font, masked.text());
        require(masked.sourceOffset(layout.hitTest(layout.caretX(2))) == 3, "masked mouse hit returns source offset");
    }

    private static void checkAtlasCompatibility(FontSpec font) {
        float[] advances = new float[256];
        advances['A'] = 11; advances['B'] = 12; advances[' '] = 5;
        TextLayout atlas = TextLayouts.layoutAtlas(font, "AB A", advances, 24, 19);
        require(atlas.isAtlas(), "atlas mode retained");
        require(atlas.getAdvance() == 39 && atlas.caretX(2) == 23, "atlas keeps original integer advances");
        require(atlas.hitTest(24) == 2 && atlas.hitTest(28) == 3, "atlas nearest caret");
        require(atlas == TextLayouts.layoutAtlas(font, "AB A", advances, 24, 19), "atlas layouts cached");
        require(atlas.getHeight() == 24 && atlas.getAscent() == 19, "atlas metrics retained");
    }

    private static void checkAtlasRasterScale(FontSpec font) {
        float[] advances = new float[256];
        advances['A'] = 17; advances['B'] = 18; advances[' '] = 7;
        TextLayout layout = TextLayouts.layoutAtlas(font, "AB A", advances, 24, 19);
        float expectedAdvance = layout.getAdvance();
        for (float scale : new float[]{1, 1.5F, 2, 4}) {
            BufferedImage image = new BufferedImage(400, 160, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.setColor(Color.WHITE);
                graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                graphics.scale(scale, scale);
                layout.draw(graphics, 8, 8);
            } finally { graphics.dispose(); }
            int minX = image.getWidth(), maxX = -1;
            for (int y = 0; y < image.getHeight(); ++y) {
                for (int x = 0; x < image.getWidth(); ++x) {
                    if ((image.getRGB(x, y) >>> 24) > 0) {
                        minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                    }
                }
            }
            Rectangle2D ink = layout.getInkBounds();
            require(maxX >= minX, "atlas raster exists at scale " + scale);
            near(minX / scale, 8 + (float) ink.getMinX(), 2, "atlas raster origin invariant");
            near(maxX / scale, 8 + (float) ink.getMaxX(), 2, "atlas raster advances invariant");
            require(layout.getAdvance() == expectedAdvance && layout.caretX(2) == 35,
                    "DPI rasterization preserves atlas measurement and caret");
        }
    }

    private static void checkRasterMatchesLayout(FontSpec font) {
        TextLayout layout = TextLayouts.layout(font, "Jello 中文 e\u0301");
        BufferedImage image = new BufferedImage(400, 80, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
            layout.draw(graphics, 10, 10);
        } finally { graphics.dispose(); }
        int minX = image.getWidth(), maxX = -1, minY = image.getHeight(), maxY = -1;
        for (int y = 0; y < image.getHeight(); ++y) {
            for (int x = 0; x < image.getWidth(); ++x) {
                if ((image.getRGB(x, y) >>> 24) > 0) {
                    minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y); maxY = Math.max(maxY, y);
                }
            }
        }
        Rectangle2D ink = layout.getInkBounds();
        require(maxX >= minX && maxY >= minY, "layout raster contains ink");
        near(minX, 10 + (float) ink.getMinX(), 2, "raster x shares layout bounds");
        near(minY, 10 + layout.getAscent() + (float) ink.getMinY(), 2, "raster baseline shares layout metrics");
    }

    private static void checkCacheBudget(FontSpec font) {
        for (int i = 0; i < 2200; ++i) TextLayouts.layout(font, "changing label " + i);
        require(TextLayouts.cacheSize() <= 2048, "CPU cache entry budget");
        require(TextLayouts.cacheBytes() <= 4L * 1024 * 1024, "CPU cache byte budget");
        String longLabel = "budget".repeat(512);
        for (int i = 0; i < 70; ++i) TextLayouts.layout(font, longLabel + i);
        require(TextLayouts.cacheBytes() <= 4L * 1024 * 1024 && TextLayouts.cacheSize() < 70,
                "byte budget evicts even below entry limit");
        TextLayouts.clear();
        require(TextLayouts.cacheSize() == 0 && TextLayouts.cacheBytes() == 0, "CPU cache cleanup");
    }

    private static void near(float actual, float expected, float tolerance, String message) {
        require(Math.abs(actual - expected) <= tolerance, message + " expected=" + expected + " actual=" + actual);
    }

    private static void require(boolean condition, String message) {
        ++checks;
        if (!condition) throw new AssertionError(message);
    }
}
