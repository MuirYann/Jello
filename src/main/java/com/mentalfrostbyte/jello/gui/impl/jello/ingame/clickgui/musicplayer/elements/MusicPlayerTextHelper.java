package com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.musicplayer.elements;

import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.util.client.render.FontSizeAdjust;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.SafeTextureUploader;
import org.newdawn.slick.opengl.Texture;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;

   
                                                                                
      
                                                                                   
                                                                                
                                                                                  
      
                                                                                   
                                                                                  
                                             
   
public final class MusicPlayerTextHelper {

                                                      
    private static final Font TAB_AWT_FONT = pickCjkFont(14);
                                                     
    private static final Font TAB_AWT_FONT_2X = pickCjkFont(28);
                                                             
    private static final Font TITLE_AWT_FONT = pickCjkFont(25);
                                                            
    private static final Font TITLE_AWT_FONT_2X = pickCjkFont(50);

                                                                               
    private static final int MAX_CACHE_SIZE = 128;

                                                                   
    private static final Map<String, CachedText> textCache =
            new LinkedHashMap<String, CachedText>(MAX_CACHE_SIZE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CachedText> eldest) {
                    if (size() > MAX_CACHE_SIZE) {
                        eldest.getValue().dispose();
                        return true;
                    }
                    return false;
                }
            };

    private MusicPlayerTextHelper() {
    }

                                                                           

       
                                                                                 
                                                                                        
       
    public static boolean containsNonAscii(String text) {
        if (text == null) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 127) {
                return true;
            }
        }
        return false;
    }

       
                                                                
       
    public static void drawTabText(float x, float y, String text, int color,
                                   FontSizeAdjust widthAdjust, FontSizeAdjust heightAdjust) {
        drawText(TAB_AWT_FONT, TAB_AWT_FONT_2X, 14, x, y, text, color, widthAdjust, heightAdjust);
    }

       
                                                                               
       
    public static float getTabTextWidth(String text) {
        if (text == null || text.isEmpty()) {
            return 0.0F;
        }

        boolean useHiRes = (double) GuiManager.scaleFactor == 2.0;
        float scale = useHiRes ? 1.0F / GuiManager.scaleFactor : 1.0F;
        String cacheKey = buildCacheKey(text, 14, useHiRes);
        CachedText cached = textCache.get(cacheKey);
        if (cached != null) {
            return cached.imgWidth * scale;
        }

        Font renderFont = useHiRes ? TAB_AWT_FONT_2X : TAB_AWT_FONT;
        return measureTextWidth(renderFont, text) * scale;
    }

       
                                                                        
       
    public static void drawTitleText(float x, float y, String text, int color) {
        drawText(TITLE_AWT_FONT, TITLE_AWT_FONT_2X, 25, x, y, text, color,
                FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2, FontSizeAdjust.field14489);
    }

                                                                           

    private static void drawText(Font font, Font hiResFont, int fontSize, float x, float y,
                                 String text, int color,
                                 FontSizeAdjust widthAdjust, FontSizeAdjust heightAdjust) {
        if (text == null || text.isEmpty()) {
            return;
        }

        boolean useHiRes = (double) GuiManager.scaleFactor == 2.0;
        Font renderFont = useHiRes ? hiResFont : font;
        float scale = useHiRes ? 1.0F / GuiManager.scaleFactor : 1.0F;

                                                
        String cacheKey = buildCacheKey(text, fontSize, useHiRes);
        CachedText cached = textCache.get(cacheKey);
        if (cached == null) {
            cached = renderToTexture(renderFont, text);
            if (cached == null) {
                return;                                      
            }
            textCache.put(cacheKey, cached);
        }

        float displayWidth = cached.imgWidth * scale;
        float displayHeight = cached.imgHeight * scale;

                                  
        float offsetX = switch (widthAdjust) {
            case NEGATE_AND_DIVIDE_BY_2 -> -displayWidth / 2.0F;
            case WIDTH_NEGATE -> -displayWidth;
            default -> 0;
        };
        float offsetY = switch (heightAdjust) {
            case NEGATE_AND_DIVIDE_BY_2 -> -displayHeight / 2.0F;
            case HEIGHT_NEGATE -> -displayHeight;
            default -> 0;
        };

        float drawX = (float) Math.round(x + offsetX);
        float drawY = (float) Math.round(y + offsetY);

                                                                                    
                                                                                         
                                                                                        
                                                        
        RenderUtil.drawImage(drawX, drawY, displayWidth, displayHeight, cached.texture, color);
    }

    private static String buildCacheKey(String text, int fontSize, boolean useHiRes) {
        return text + "|" + fontSize + "|" + (useHiRes ? "2x" : "1x");
    }

    private static int measureTextWidth(Font font, String text) {
        BufferedImage measure = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gMeasure = measure.createGraphics();
        gMeasure.setFont(font);
        FontMetrics fm = gMeasure.getFontMetrics();
        int textWidth = fm.stringWidth(text);
        gMeasure.dispose();
        return Math.max(textWidth + 2, 1);
    }

       
                                                                                   
                                                          
       
    private static CachedText renderToTexture(Font font, String text) {
                        
        BufferedImage measure = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gMeasure = measure.createGraphics();
        gMeasure.setFont(font);
        FontMetrics fm = gMeasure.getFontMetrics();
        int textWidth = fm.stringWidth(text);
        int textHeight = fm.getHeight();
        gMeasure.dispose();

        if (textWidth <= 0) textWidth = 1;
        if (textHeight <= 0) textHeight = 1;

                                                                                 
        int imgW = textWidth + 2;
        int imgH = textHeight;

                                                            
        BufferedImage image = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2d = image.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2d.setFont(font);
        g2d.setColor(Color.WHITE);
        g2d.drawString(text, 0, fm.getAscent());
        g2d.dispose();

                                                                                          
        Texture texture = SafeTextureUploader.upload(
                "musictext_" + text.hashCode() + "_" + font.getSize(), image);
        if (texture == null) {
            System.err.println("[MusicPlayerTextHelper] Failed to create texture for text: " + text);
            return null;
        }
        return new CachedText(texture, imgW, imgH);
    }

       
                                                                                   
                                                                  
       
    private static Font pickCjkFont(int size) {
        String[] candidates = {"Microsoft YaHei", "SimHei", "NSimSun", "Dialog"};
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        String[] available = ge.getAvailableFontFamilyNames();

        for (String name : candidates) {
            for (String avail : available) {
                if (avail.equalsIgnoreCase(name)) {
                    return new Font(name, Font.PLAIN, size);
                }
            }
        }
                            
        return new Font(Font.SANS_SERIF, Font.PLAIN, size);
    }

                                                                           

    private static final class CachedText {
        final Texture texture;
        final int imgWidth;
        final int imgHeight;

        CachedText(Texture texture, int imgWidth, int imgHeight) {
            this.texture = texture;
            this.imgWidth = imgWidth;
            this.imgHeight = imgHeight;
        }

        void dispose() {
            try {
                texture.release();
            } catch (Exception ignored) {
                                      
            }
        }
    }
}
