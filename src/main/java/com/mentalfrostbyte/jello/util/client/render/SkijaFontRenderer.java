package com.mentalfrostbyte.jello.util.client.render;

import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import org.newdawn.slick.opengl.Texture;
import org.newdawn.slick.util.BufferedImageUtil;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.LinkedHashMap;
import java.util.Map;

   
                                                                                                    
                                                     
  
                                                                                                   
                                                                                               
                                                                                  
   
public final class SkijaFontRenderer {
    public enum FontWeight { LIGHT, MEDIUM, REGULAR }

    private static final int MAX_CACHE_SIZE = 256;
    private static final float GLYPH_TOP_PADDING = 2.0F;
    private static final Map<String, CachedText> CACHE = new LinkedHashMap<>(64, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CachedText> eldest) {
            if (this.size() > MAX_CACHE_SIZE) {
                eldest.getValue().texture.release();
                return true;
            }

            return false;
        }
    };
    private static boolean initialized;
    private static int currentWidth;
    private static int currentHeight;
    private static Font lightFont;
    private static Font mediumFont;
    private static Font regularFont;
    private static Font customFont;
    private static String customTypefaceKey = "";

    private SkijaFontRenderer() {
    }

    public static void init(int width, int height) {
        currentWidth = width;
        currentHeight = height;
        loadFonts();
        initialized = lightFont != null || regularFont != null;
    }

    public static boolean ensureInitialized(int width, int height) {
        if (!initialized || width != currentWidth || height != currentHeight) {
            init(width, height);
        }

        return initialized;
    }

    public static boolean ensureInitialized() {
        if (!initialized) {
            init(currentWidth, currentHeight);
        }

        return initialized;
    }

    public static boolean isInitialized() {
        return initialized;
    }

    public static void beginFrame(int width, int height) {
        ensureInitialized(width, height);
    }

    public static void endFrame() {
    }

    public static void cleanup() {
        for (CachedText entry : CACHE.values()) {
            entry.texture.release();
        }

        CACHE.clear();
    }

    public static boolean setCustomTypeface(byte[] fontBytes, String key) {
        if (fontBytes == null || fontBytes.length == 0 || key == null || key.isEmpty()) {
            return false;
        }

        try {
            Font font = Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(fontBytes));
            customFont = font.deriveFont(Font.PLAIN, 16.0F);
            customTypefaceKey = key;
            cleanup();
            return true;
        } catch (Throwable throwable) {
            return false;
        }
    }

    public static void clearCustomTypeface() {
        customFont = null;
        customTypefaceKey = "";
    }

    public static boolean hasCustomTypeface(String key) {
        return customFont != null && key != null && key.equals(customTypefaceKey);
    }

    public static boolean hasCustomTypeface() {
        return customFont != null;
    }

    public static void drawText(String text, float x, float y, float fontSize, int color) {
        drawInternal(text, x, y, fontSize, color, false);
    }

    public static void drawCustomText(String text, float x, float y, float fontSize, int color) {
        drawInternal(text, x, y, fontSize, color, false);
    }

    public static void drawGuiText(String text, float x, float yTop, float fontSize, int color, FontWeight weight) {
        drawInternal(text, x, yTop, fontSize, color, true);
    }

    public static float getTextWidth(String text, float fontSize) {
        return getTextWidth(text, fontSize, FontWeight.REGULAR);
    }

    public static float getTextWidth(String text, float fontSize, FontWeight weight) {
        if (text == null || text.isEmpty()) {
            return 0.0F;
        }

        Font font = fontFor(weight);
        FontMetrics metrics = metrics(font, fontSize);
        return metrics.stringWidth(text);
    }

    public static float getCustomTextWidth(String text, float fontSize) {
        return getTextWidth(text, fontSize, FontWeight.REGULAR);
    }

    private static void drawInternal(String text, float x, float y, float fontSize, int color, boolean topAligned) {
        if (!ensureInitialized() || text == null || text.isEmpty()) {
            return;
        }

        CachedText entry = entry(text, fontSize);
        if (entry == null) {
            return;
        }

        float drawY = topAligned
                ? y - GLYPH_TOP_PADDING
                : y + fontSize * 0.8F - entry.baseline;
        RenderUtil.drawImage(x, drawY, entry.displayWidth, entry.displayHeight, entry.texture, color, false);
    }

    private static CachedText entry(String text, float fontSize) {
        int supersample = supersample();
        String key = "t|" + Math.round(fontSize * 100.0F) + "|x" + supersample + "|" + text;

        synchronized (CACHE) {
            CachedText cached = CACHE.get(key);
            if (cached != null) {
                return cached;
            }
        }

        try {
            Font font = fontFor(FontWeight.REGULAR);
            int ss = Math.max(1, supersample);
            float rasterSize = fontSize * ss;
            Font derived = font.deriveFont(rasterSize);
            FontMetrics metrics = metricsOf(derived);
            int pad = 2 * ss;
            int width = Math.max(1, metrics.stringWidth(text) + pad * 2 + 2);
            int height = Math.max(1, metrics.getHeight() + pad * 2);
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            graphics.setFont(derived);
            graphics.setColor(Color.WHITE);
            graphics.drawString(text, pad, pad + metrics.getAscent());
            graphics.dispose();
            Texture texture = BufferedImageUtil.getTexture("skijafont" + Math.abs(key.hashCode()), image);
            texture.setTextureFilter(org.lwjgl.opengl.GL11.GL_LINEAR);
            CachedText entry = new CachedText(texture, width / (float) ss, height / (float) ss);
            entry.baseline = metrics.getAscent() / (float) ss;

            synchronized (CACHE) {
                CACHE.put(key, entry);
            }

            return entry;
        } catch (Throwable throwable) {
            return null;
        }
    }

    private static int supersample() {
        try {
            double guiScale = net.minecraft.client.Minecraft.getInstance().getMainWindow().getGuiScaleFactor();
            int target = 2 * (int) Math.ceil(guiScale);
            return Math.max(2, Math.min(4, target));
        } catch (Throwable throwable) {
            return 4;
        }
    }

    private static Font fontFor(FontWeight weight) {
        if (customFont != null) {
            return customFont;
        }

        if (weight == FontWeight.LIGHT && lightFont != null) {
            return lightFont;
        }

        if (weight == FontWeight.MEDIUM && mediumFont != null) {
            return mediumFont;
        }

        return regularFont != null ? regularFont : new Font(Font.SANS_SERIF, Font.PLAIN, 16);
    }

    private static FontMetrics metrics(Font font, float size) {
        return metricsOf(font.deriveFont(size));
    }

    private static FontMetrics metricsOf(Font font) {
        BufferedImage scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = scratch.createGraphics();
        FontMetrics metrics = graphics.getFontMetrics(font);
        graphics.dispose();
        return metrics;
    }

    private static void loadFonts() {
        String[] light = {"Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC", "Noto Sans CJK SC", "SimHei", "Arial Unicode MS"};
        String[] regular = {"Microsoft YaHei", "Microsoft YaHei UI", "PingFang SC", "Noto Sans CJK SC", "SimHei", "Arial Unicode MS"};
        String[] available = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();

        lightFont = resolve(available, light);
        mediumFont = resolve(available, regular);
        regularFont = resolve(available, regular);
    }

    private static Font resolve(String[] available, String[] candidates) {
        for (String candidate : candidates) {
            for (String name : available) {
                if (name.equalsIgnoreCase(candidate)) {
                    return new Font(name, Font.PLAIN, 16);
                }
            }
        }

        return available.length == 0 ? null : new Font(available[0], Font.PLAIN, 16);
    }

    private static final class CachedText {
        private final Texture texture;
        private final float displayWidth;
        private final float displayHeight;
        private float baseline;

        private CachedText(Texture texture, float displayWidth, float displayHeight) {
            this.texture = texture;
            this.displayWidth = displayWidth;
            this.displayHeight = displayHeight;
        }
    }
}
