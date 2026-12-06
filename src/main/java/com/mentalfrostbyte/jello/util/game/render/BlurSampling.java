package com.mentalfrostbyte.jello.util.game.render;

import net.minecraft.util.math.vector.Matrix4f;

import java.nio.FloatBuffer;

/** Projects the same local matrix and GL matrices used by the GUI quad. */
final class BlurSampling {
    private BlurSampling() {
    }

    private static final float MIN_CLIP_W = 1.0E-5F;

    static float[] project(Matrix4f local, FloatBuffer projection, FloatBuffer modelview,
                           float x, float y, int framebufferWidth, int framebufferHeight) {
        if (framebufferWidth <= 0 || framebufferHeight <= 0 || !Float.isFinite(x) || !Float.isFinite(y)) {
            return null;
        }
        float lx = local == null ? x : local.getTransformX(x, y, 0.0F, 1.0F);
        float ly = local == null ? y : local.getTransformY(x, y, 0.0F, 1.0F);
        float lz = local == null ? 0.0F : local.getTransformZ(x, y, 0.0F, 1.0F);
        float lw = local == null ? 1.0F : local.getTransformW(x, y, 0.0F, 1.0F);
        float mx = modelview.get(0) * lx + modelview.get(4) * ly + modelview.get(8) * lz + modelview.get(12) * lw;
        float my = modelview.get(1) * lx + modelview.get(5) * ly + modelview.get(9) * lz + modelview.get(13) * lw;
        float mz = modelview.get(2) * lx + modelview.get(6) * ly + modelview.get(10) * lz + modelview.get(14) * lw;
        float mw = modelview.get(3) * lx + modelview.get(7) * ly + modelview.get(11) * lz + modelview.get(15) * lw;
        float cx = projection.get(0) * mx + projection.get(4) * my + projection.get(8) * mz + projection.get(12) * mw;
        float cy = projection.get(1) * mx + projection.get(5) * my + projection.get(9) * mz + projection.get(13) * mw;
        float cw = projection.get(3) * mx + projection.get(7) * my + projection.get(11) * mz + projection.get(15) * mw;
        if (!Float.isFinite(cx) || !Float.isFinite(cy) || !Float.isFinite(cw) || cw <= MIN_CLIP_W) {
            return null;
        }
        float pixelX = (cx / cw + 1.0F) * 0.5F * framebufferWidth;
        float pixelY = (1.0F - cy / cw) * 0.5F * framebufferHeight;
        return Float.isFinite(pixelX) && Float.isFinite(pixelY) ? new float[]{pixelX, pixelY} : null;
    }

    /** Top-left, top-right, bottom-right, bottom-left; reject a quad crossing the camera plane. */
    static float[][] projectQuad(Matrix4f local, FloatBuffer projection, FloatBuffer modelview,
                                 float x, float y, float width, float height,
                                 int framebufferWidth, int framebufferHeight) {
        if (!Float.isFinite(width) || !Float.isFinite(height) || width <= 0.0F || height <= 0.0F) {
            return null;
        }
        float[][] corners = {
                project(local, projection, modelview, x, y, framebufferWidth, framebufferHeight),
                project(local, projection, modelview, x + width, y, framebufferWidth, framebufferHeight),
                project(local, projection, modelview, x + width, y + height, framebufferWidth, framebufferHeight),
                project(local, projection, modelview, x, y + height, framebufferWidth, framebufferHeight)
        };
        for (float[] corner : corners) {
            if (corner == null) {
                return null;
            }
        }
        return corners;
    }
}
