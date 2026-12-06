package com.mentalfrostbyte.jello.util.game.render;

import com.mentalfrostbyte.jello.module.impl.render.RainEffects;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.vector.Matrix4f;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

/**
 * Small, panel-local rain droplets. Call after a HUD panel background and before its contents,
 * so labels and icons are always painted above the water.
 */
public final class HudWetness {
    private static final int TRIANGLE_SEGMENTS = 16;
    private static final float TWO_PI = (float) (Math.PI * 2.0F);
    private static final int MAX_DROPS = 64;

    private HudWetness() {
    }

    /** Draws droplets using the currently active legacy GL model-view matrix. */
    public static void draw(float x, float y, float width, float height, float radius, int seed, float opacity) {
        World world = Minecraft.getInstance().world;
        float wetness = RainEffects.getWetness(world);
        int configuredDrops = RainEffects.getHudDropCount(world);
        if (!validBounds(x, y, width, height) || configuredDrops <= 0 || wetness <= 0.008F) {
            return;
        }

        float inheritedOpacity = UiDrawContext.applyOpacity(clamp01(opacity));
        float strength = clamp01(wetness) * inheritedOpacity;
        int count = panelDropCount(width, height, configuredDrops);
        if (strength <= 0.001F || count <= 0) {
            return;
        }

        float frameSeconds = frameSeconds();
        float r = Math.max(0.0F, Math.min(radius, Math.min(width, height) * 0.45F));
        float minSize = Math.min(width, height);
        float maxRadiusX = dropletRadiusLimit(minSize);
        float maxRadiusY = maxRadiusX * 1.65F;
        float inset = r * 0.42F;

        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            prepareLegacyDraw();
            GL11.glBegin(GL11.GL_TRIANGLES);
            for (int i = 0; i < count; i++) {
                float[] point = dropPoint(x, y, width, height, r, inset, maxRadiusX, maxRadiusY, seed, i);
                drawGradientDrop(point[0], point[1], point[2], point[3], strength, point[4], frameSeconds);
            }
            GL11.glEnd();

            GL11.glLineWidth(0.85F);
            GL11.glBegin(GL11.GL_LINES);
            for (int i = 0; i < count; i++) {
                float[] point = dropPoint(x, y, width, height, r, inset, maxRadiusX, maxRadiusY, seed, i);
                drawGlint(point[0], point[1], point[2], point[3], strength, point[4], frameSeconds);
            }
            GL11.glEnd();
        } finally {
            GL11.glPopAttrib();
            GlStateManager.resyncUiState();
        }
    }

    /**
     * Native Minecraft matrix path. Coordinates are transformed by the provided MatrixStack
     * snapshot rather than relying on the current fixed-function matrix.
     */
    public static void draw(MatrixStack matrices, float x, float y, float width, float height,
                            float radius, int seed, float opacity) {
        if (matrices != null) {
            draw(matrices.getLast().getMatrix(), x, y, width, height, radius, seed, opacity);
        }
    }

    /** Matrix4f variant for callers that already captured a native pose matrix. */
    public static void draw(Matrix4f matrix, float x, float y, float width, float height,
                            float radius, int seed, float opacity) {
        World world = Minecraft.getInstance().world;
        float wetness = RainEffects.getWetness(world);
        int configuredDrops = RainEffects.getHudDropCount(world);
        if (matrix == null || !validBounds(x, y, width, height) || configuredDrops <= 0 || wetness <= 0.008F) {
            return;
        }

        float strength = clamp01(wetness) * UiDrawContext.applyOpacity(clamp01(opacity));
        int count = panelDropCount(width, height, configuredDrops);
        if (strength <= 0.001F || count <= 0) {
            return;
        }

        float frameSeconds = frameSeconds();
        float r = Math.max(0.0F, Math.min(radius, Math.min(width, height) * 0.45F));
        float minSize = Math.min(width, height);
        float maxRadiusX = dropletRadiusLimit(minSize);
        float maxRadiusY = maxRadiusX * 1.65F;
        float inset = r * 0.42F;

        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            prepareLegacyDraw();
            Tessellator tessellator = Tessellator.getInstance();
            BufferBuilder builder = tessellator.getBuffer();
            builder.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_COLOR);
            for (int i = 0; i < count; i++) {
                float[] point = dropPoint(x, y, width, height, r, inset, maxRadiusX, maxRadiusY, seed, i);
                appendGradientDrop(builder, matrix, point[0], point[1], point[2], point[3], strength,
                        point[4], frameSeconds);
            }
            tessellator.draw();

            builder.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
            for (int i = 0; i < count; i++) {
                float[] point = dropPoint(x, y, width, height, r, inset, maxRadiusX, maxRadiusY, seed, i);
                appendGlint(builder, matrix, point[0], point[1], point[2], point[3], strength,
                        point[4], frameSeconds);
            }
            tessellator.draw();
        } finally {
            GL11.glPopAttrib();
            GlStateManager.resyncUiState();
        }
    }

    private static boolean validBounds(float x, float y, float width, float height) {
        return Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(width) && Float.isFinite(height)
                && width > 2.0F && height > 2.0F;
    }

    private static int panelDropCount(float width, float height, int configured) {
        float area = width * height;
        if (!Float.isFinite(area) || area <= 0.0F) {
            return 0;
        }
        int areaQuota = Math.max(1, (int) Math.ceil(area / 1900.0F));
        return Math.max(0, Math.min(Math.min(configured, MAX_DROPS), areaQuota));
    }

    private static float dropletRadiusLimit(float minSize) {
        return Math.min(Math.max(0.25F, Math.min(2.8F, minSize * 0.018F)), minSize * 0.14F);
    }

    private static float[] dropPoint(float x, float y, float width, float height, float radius, float inset,
                                     float maxRadiusX, float maxRadiusY, int seed, int index) {
        float rx = maxRadiusX * (0.62F + hash01(seed, index, 0) * 0.38F);
        float ry = maxRadiusY * (0.65F + hash01(seed, index, 1) * 0.35F);
        float left = x + Math.min(width * 0.25F, inset + rx);
        float right = x + width - Math.min(width * 0.25F, inset + rx);
        float top = y + Math.min(height * 0.25F, inset + ry);
        float bottom = y + height - Math.min(height * 0.25F, inset + ry);
        float px = (left + right) * 0.5F;
        float py = (top + bottom) * 0.5F;
        boolean inside = false;
        for (int attempt = 0; attempt < 6; attempt++) {
            int sample = index * 7 + attempt;
            px = left + (right - left) * hash01(seed, sample, 2);
            py = top + (bottom - top) * hash01(seed, sample, 3);
            if (insideRoundedRect(px - x, py - y, width, height, radius + Math.max(rx, ry))) {
                inside = true;
                break;
            }
        }
        if (!inside) {
            px = x + width * 0.5F;
            py = y + height * 0.5F;
        }
        return new float[]{px, py, rx, ry, 0.64F + hash01(seed, index, 4) * 0.36F};
    }

    private static boolean insideRoundedRect(float x, float y, float width, float height, float radius) {
        float r = Math.min(radius, Math.min(width, height) * 0.45F);
        float cx = x < r ? r : x > width - r ? width - r : x;
        float cy = y < r ? r : y > height - r ? height - r : y;
        float dx = x - cx;
        float dy = y - cy;
        return dx * dx + dy * dy <= r * r;
    }

    private static void drawGradientDrop(float x, float y, float rx, float ry, float strength,
                                         float variation, float time) {
        float pulse = 0.88F + 0.12F * (float) Math.sin(time * 1.4F + variation * 9.0F);
        float centerAlpha = strength * variation * pulse * 0.018F;
        for (int segment = 0; segment < TRIANGLE_SEGMENTS; segment++) {
            float a0 = -((float) Math.PI * 0.5F) + TWO_PI * segment / TRIANGLE_SEGMENTS;
            float a1 = -((float) Math.PI * 0.5F) + TWO_PI * (segment + 1) / TRIANGLE_SEGMENTS;
            float shine = 0.5F + 0.5F * (float) Math.cos((a0 + a1) * 0.5F + 0.8F);
            float alpha = strength * variation * pulse * (0.075F + shine * 0.085F);
            GL11.glColor4f(0.42F, 0.66F, 0.79F, centerAlpha);
            GL11.glVertex2f(x, y + ry * 0.04F);
            GL11.glColor4f(0.56F + shine * 0.16F, 0.76F + shine * 0.15F, 0.88F + shine * 0.10F, alpha);
            GL11.glVertex2f(x + (float) Math.sin(a0) * rx * (0.78F + 0.22F * (float) Math.cos(a0)),
                    y - (float) Math.cos(a0) * ry);
            GL11.glVertex2f(x + (float) Math.sin(a1) * rx * (0.78F + 0.22F * (float) Math.cos(a1)),
                    y - (float) Math.cos(a1) * ry);
        }
    }

    private static void drawGlint(float x, float y, float rx, float ry, float strength,
                                  float variation, float time) {
        float alpha = strength * variation * (0.17F + 0.05F * (float) Math.sin(time + variation * 4.0F));
        GL11.glColor4f(0.93F, 0.98F, 1.0F, alpha);
        GL11.glVertex2f(x - rx * 0.18F, y - ry * 0.28F);
        GL11.glVertex2f(x - rx * 0.10F, y - ry * 0.52F);
    }

    private static void appendGradientDrop(BufferBuilder builder, Matrix4f matrix, float x, float y,
                                           float rx, float ry, float strength, float variation, float time) {
        float pulse = 0.88F + 0.12F * (float) Math.sin(time * 1.4F + variation * 9.0F);
        float centerAlpha = strength * variation * pulse * 0.018F;
        for (int segment = 0; segment < TRIANGLE_SEGMENTS; segment++) {
            float a0 = -((float) Math.PI * 0.5F) + TWO_PI * segment / TRIANGLE_SEGMENTS;
            float a1 = -((float) Math.PI * 0.5F) + TWO_PI * (segment + 1) / TRIANGLE_SEGMENTS;
            float shine = 0.5F + 0.5F * (float) Math.cos((a0 + a1) * 0.5F + 0.8F);
            float alpha = strength * variation * pulse * (0.075F + shine * 0.085F);
            float x0 = x + (float) Math.sin(a0) * rx * (0.78F + 0.22F * (float) Math.cos(a0));
            float y0 = y - (float) Math.cos(a0) * ry;
            float x1 = x + (float) Math.sin(a1) * rx * (0.78F + 0.22F * (float) Math.cos(a1));
            float y1 = y - (float) Math.cos(a1) * ry;
            vertex(builder, matrix, x, y + ry * 0.04F, 0.0F, 107, 168, 201, centerAlpha);
            vertex(builder, matrix, x0, y0, 0.0F, 143, 194, 225, alpha);
            vertex(builder, matrix, x1, y1, 0.0F, 143, 194, 225, alpha);
        }
    }

    private static void appendGlint(BufferBuilder builder, Matrix4f matrix, float x, float y,
                                    float rx, float ry, float strength, float variation, float time) {
        float alpha = strength * variation * (0.17F + 0.05F * (float) Math.sin(time + variation * 4.0F));
        vertex(builder, matrix, x - rx * 0.18F, y - ry * 0.28F, 0.0F, 237, 250, 255, alpha);
        vertex(builder, matrix, x - rx * 0.10F, y - ry * 0.52F, 0.0F, 237, 250, 255, alpha);
    }

    private static void vertex(BufferBuilder builder, Matrix4f matrix, float x, float y, float z,
                               int red, int green, int blue, float alpha) {
        builder.pos(matrix, x, y, z).color(red, green, blue, Math.round(clamp01(alpha) * 255.0F)).endVertex();
    }

    private static void prepareLegacyDraw() {
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
    }

    private static float frameSeconds() {
        UiDrawContext context = UiDrawContext.current();
        long nanos = context == null ? System.nanoTime() : context.frameTimeNanos();
        return nanos / 1_000_000_000.0F;
    }

    private static float hash01(int seed, int index, int salt) {
        int value = seed ^ index * 0x9E3779B9 ^ salt * 0x85EBCA6B;
        value ^= value >>> 16;
        value *= 0x7FEB352D;
        value ^= value >>> 15;
        value *= 0x846CA68B;
        value ^= value >>> 16;
        return (value >>> 8) * (1.0F / 16777216.0F);
    }

    private static float clamp01(float value) {
        return Float.isFinite(value) ? Math.max(0.0F, Math.min(1.0F, value)) : 0.0F;
    }
}
