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
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

   
                                                  
  
                                                                                                   
                                                                                              
                                                                                                
                                                                                                    
                                      
  
                                                                                                    
                                                                
   
public final class SigmaFont {
    private static final float SUPERSAMPLE = 2.0F;
    private static final int MAX_CACHE = 512;
    private static final Map<String, CachedTexture> CACHE = new LinkedHashMap<>(64, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CachedTexture> eldest) {
            if (this.size() > MAX_CACHE) {
                eldest.getValue().texture.release();
                return true;
            }

            return false;
        }
    };
    private static Font baseFont;
    private static Graphics2D scratch;
    private static FontMetrics scratchMetrics;

    private SigmaFont() {
    }

    private static Font baseFont() {
        if (baseFont == null) {
            Set<String> available = new HashSet<>(Arrays.asList(
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()
            ));
            String[] candidates = {
                    "Microsoft YaHei UI",
                    "Microsoft YaHei",
                    "PingFang SC",
                    "Noto Sans CJK SC",
                    "Source Han Sans SC",
                    "Source Han Sans CN",
                    "WenQuanYi Micro Hei",
                    "SimHei",
                    "Arial Unicode MS"
            };

            for (String candidate : candidates) {
                if (available.contains(candidate)) {
                    baseFont = new Font(candidate, Font.PLAIN, 16);
                    break;
                }
            }

            if (baseFont == null) {
                baseFont = new Font(Font.SANS_SERIF, Font.PLAIN, 16);
            }
        }

        return baseFont;
    }

    private static Graphics2D scratch() {
        if (scratch == null) {
            BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            scratch = image.createGraphics();
            scratch.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        }

        return scratch;
    }

    private static FontMetrics metrics(int size) {
        if (scratchMetrics == null || scratchMetrics.getFont().getSize2D() != size * SUPERSAMPLE) {
            scratchMetrics = scratch().getFontMetrics(baseFont().deriveFont(size * SUPERSAMPLE));
        }

        return scratchMetrics;
    }

    public static int width(String text, int size) {
        if (text == null || text.isEmpty()) {
            return 0;
        }

        return Math.round(metrics(size).stringWidth(text) / SUPERSAMPLE);
    }

    public static int height(int size) {
        FontMetrics fontMetrics = metrics(size);
        return Math.round((fontMetrics.getAscent() + fontMetrics.getDescent()) / SUPERSAMPLE);
    }

    public static int lineHeight(int size) {
        return Math.round(metrics(size).getHeight() / SUPERSAMPLE);
    }

    public static void draw(String text, float x, float y, int size, int color) {
        draw(text, x, y, size, color, 1.0F);
    }

    public static void draw(String text, float x, float y, int size, int color, float opacity) {
        if (text == null || text.isEmpty()) {
            return;
        }

        CachedTexture entry = entry(text, size);
        if (entry == null) {
            return;
        }

        float width = entry.texture.getImageWidth() / SUPERSAMPLE;
        float height = entry.texture.getImageHeight() / SUPERSAMPLE;
        int tint = opacity >= 0.999F ? color : RenderUtil.applyAlpha(color, opacity);
        RenderUtil.drawImage(x, y, width, height, entry.texture, tint);
    }

                                                                                     
    public static void drawBottomAligned(String text, float x, float bottomY, int size, int color) {
        draw(text, x, bottomY - height(size), size, color);
    }

    private static CachedTexture entry(String text, int size) {
        String key = size + "\u0000" + text;

        synchronized (CACHE) {
            CachedTexture cached = CACHE.get(key);

            if (cached != null) {
                return cached;
            }
        }

        try {
            int pixelSize = Math.max(2, Math.round(size * SUPERSAMPLE));
            Font font = baseFont().deriveFont((float) pixelSize);
            FontMetrics fontMetrics = scratch().getFontMetrics(font);
            int width = Math.max(1, fontMetrics.stringWidth(text)) + 2;
            int height = Math.max(1, fontMetrics.getHeight());
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setFont(font);
            graphics.setColor(Color.WHITE);
            graphics.drawString(text, 1, fontMetrics.getAscent());
            graphics.dispose();
            Texture texture = BufferedImageUtil.getTexture("sigmafont" + Math.abs(key.hashCode()), image);
            texture.setTextureFilter(org.lwjgl.opengl.GL11.GL_LINEAR);
            CachedTexture entry = new CachedTexture(texture);

            synchronized (CACHE) {
                CACHE.put(key, entry);
            }

            return entry;
        } catch (Throwable throwable) {
            return null;
        }
    }

    private record CachedTexture(Texture texture) {
    }
}
