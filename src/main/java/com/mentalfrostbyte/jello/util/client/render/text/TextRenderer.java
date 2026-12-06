package com.mentalfrostbyte.jello.util.client.render.text;

import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.ui.UiImageRenderer;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.opengl.Texture;
import org.newdawn.slick.util.BufferedImageUtil;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Render-thread owner of shared text textures. CPU layouts never own GL resources. */
public final class TextRenderer {
    private static final int MAX_ENTRIES = 512;
    private static final long MAX_BYTES = 16L * 1024 * 1024;
    private static final Map<Key, RasterizedText> CACHE = new LinkedHashMap<>(64, 0.75F, true);
    private static long cacheBytes;
    private static long uploads;

    private TextRenderer() { }

    public static void draw(TextLayout layout, float x, float top, int argb) {
        if (layout == null) return;
        drawRange(layout, x, top, argb, 0, layout.getText().length());
    }

    /** Renders a logical range without reshaping substrings or changing mixed-font runs. */
    public static void drawRange(TextLayout layout, float x, float top, int argb, int first, int last) {
        if (layout == null || layout.isEmpty() || (argb >>> 24) == 0) return;
        int start = layout.clampBoundary(Math.min(first, last));
        int end = layout.clampBoundary(Math.max(first, last));
        if (start == end) return;
        UiDrawContext context = UiDrawContext.current();
        UiTransform transform = context == null ? UiTransform.IDENTITY : context.transform();
        double pixelsPerUnit = context == null
                ? GuiManager.getRenderScaleFactor() : context.pixelsPerUnit();
        float scale = TextRenderGeometry.rasterScale(pixelsPerUnit, transform);
        Key key = new Key(layout.getFont(), layout.getText(), layout.isAtlas(), layout.getAdvance(),
                layout.getHeight(), layout.getAscent(), scale, start, end);
        RasterizedText raster = CACHE.get(key);
        boolean cached = raster != null;
        try {
            if (raster == null) {
                raster = rasterize(layout, scale, start, end);
                if (raster.bytes <= MAX_BYTES) {
                    CACHE.put(key, raster);
                    cacheBytes += raster.bytes;
                    trim();
                    cached = true;
                }
            }
            // Snap the first tile's real raster origin (including negative glyph bearings), not
            // just the baseline; this keeps the ink texture on device-pixel boundaries.
            UiTransform.Point snapped = TextRenderGeometry.snapOrigin(x + raster.originX, top + raster.originY,
                    pixelsPerUnit, transform);
            float drawX = (float) snapped.x() - raster.originX;
            float drawY = (float) snapped.y() - raster.originY;
            int drawColor = UiDrawContext.applyOpacity(argb);
            for (Tile tile : raster.tiles) {
                Texture texture = tile.texture;
                UiImageRenderer.draw(drawX + tile.x, drawY + tile.y,
                        tile.width, tile.height, texture.getTextureID(), texture.getTextureWidth(),
                        texture.getTextureHeight(), 0.0F, 0.0F, texture.getImageWidth(),
                        texture.getImageHeight(), drawColor, true);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to upload text texture", exception);
        } finally {
            if (raster != null && !cached) raster.release();
        }
    }

    private static RasterizedText rasterize(TextLayout layout, float scale, int start, int end) throws IOException {
        Rectangle2D ink = layout.getInkBounds();
        float left = (float) Math.floor(Math.min(0, ink.getMinX())) - 2;
        float top = (float) Math.floor(Math.min(0, layout.getAscent() + ink.getMinY())) - 2;
        int width = Math.max(1, (int) Math.ceil((Math.max(layout.getAdvance(), ink.getMaxX()) - left + 2) * scale));
        int height = Math.max(1, (int) Math.ceil((Math.max(layout.getHeight(), layout.getAscent() + ink.getMaxY()) - top + 2) * scale));
        int limit = Math.max(1, Math.min(2048, GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE)));
        List<Tile> tiles = new ArrayList<>();
        long bytes = 0;
        try {
            for (int y = 0; y < height; y += limit) {
                for (int x = 0; x < width; x += limit) {
                    int tileWidth = Math.min(limit, width - x);
                    int tileHeight = Math.min(limit, height - y);
                    BufferedImage image = new BufferedImage(tileWidth, tileHeight, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D graphics = image.createGraphics();
                    try {
                        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
                        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                        graphics.setColor(Color.WHITE);
                        graphics.translate(-x, -y);
                        graphics.scale(scale, scale);
                        if (start != 0 || end != layout.getText().length()) {
                            graphics.translate(-left, -top);
                            graphics.clip(layout.selectionShape(start, end));
                            layout.draw(graphics, 0, 0);
                        } else {
                            layout.draw(graphics, -left, -top);
                        }
                    } finally {
                        graphics.dispose();
                    }
                    Texture texture = BufferedImageUtil.getTexture("jello-text-" + (++uploads), image);
                    texture.setTextureFilter(GL11.GL_LINEAR);
                    tiles.add(new Tile(texture, left + x / scale, top + y / scale,
                            tileWidth / scale, tileHeight / scale));
                    bytes += (long) texture.getTextureWidth() * texture.getTextureHeight() * 4;
                }
            }
            return new RasterizedText(tiles, bytes, left, top);
        } catch (IOException | RuntimeException exception) {
            for (Tile tile : tiles) tile.texture.release();
            throw exception;
        }
    }

    private static void trim() {
        Iterator<RasterizedText> entries = CACHE.values().iterator();
        while ((CACHE.size() > MAX_ENTRIES || cacheBytes > MAX_BYTES) && entries.hasNext()) {
            RasterizedText text = entries.next();
            cacheBytes -= text.bytes;
            text.release();
            entries.remove();
        }
    }

    /** Invoke on the render thread for resource reload, font changes and shutdown. */
    public static void cleanup() {
        for (RasterizedText text : CACHE.values()) text.release();
        CACHE.clear();
        cacheBytes = 0;
        TextLayouts.clear();
    }

    public static long cacheBytes() { return cacheBytes; }
    public static int cacheSize() { return CACHE.size(); }
    public static long uploadCount() { return uploads; }

    private record Key(FontSpec font, String text, boolean atlas, float advance, float height, float ascent,
                       float scale, int first, int last) { }
    private record Tile(Texture texture, float x, float y, float width, float height) { }
    private record RasterizedText(List<Tile> tiles, long bytes, float originX, float originY) {
        void release() { for (Tile tile : tiles) tile.texture.release(); }
    }
}
