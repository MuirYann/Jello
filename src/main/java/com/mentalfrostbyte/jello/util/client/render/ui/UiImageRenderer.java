package com.mentalfrostbyte.jello.util.client.render.ui;

import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.newdawn.slick.opengl.TextureImpl;

import java.nio.ByteBuffer;

/**
 * Scoped compatibility-pipeline image drawing. This deliberately bypasses Minecraft's and
 * Slick's texture bind caches; all driver state touched here is restored before returning.
 * The supplied color is straight-alpha ARGB and must already include inherited UI opacity.
 */
public final class UiImageRenderer {
    private UiImageRenderer() { }

    /**
     * Draw a texture subrectangle in the current fixed-function model-view/projection space.
     * Source coordinates are texel coordinates in the uploaded texture's backing dimensions.
     */
    public static void draw(float x, float y, float width, float height, int textureId,
                            int textureWidth, int textureHeight, float sourceX, float sourceY,
                            float sourceWidth, float sourceHeight, int argb, boolean linear) {
        if (textureId <= 0 || textureWidth <= 0 || textureHeight <= 0
                || !(width > 0.0F && height > 0.0F && sourceWidth > 0.0F && sourceHeight > 0.0F)
                || !Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(width) || !Float.isFinite(height)
                || !Float.isFinite(sourceX) || !Float.isFinite(sourceY)
                || !Float.isFinite(sourceWidth) || !Float.isFinite(sourceHeight)
                || (argb >>> 24) == 0) {
            return;
        }

        // Raw bindings bypass Slick's remembered lastBind. Invalidate before snapshotting so
        // the next Slick Texture.bind() is forced to touch GL even if its cache was stale.
        TextureImpl.unbind();
        State state = new State(textureId);
        try {
            GL20.glUseProgram(0);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            state.pushTextureMatrix();
            GL11.glLoadIdentity();

            // A compatibility context can have fixed-function multitexture stages enabled.
            // Only unit zero is used by this quad; disable the other fixed-function stages.
            for (int unit = 1; unit < state.textureUnits; ++unit) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
                GL11.glDisable(GL11.GL_TEXTURE_2D);
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_MODULATE);
            int filter = linear ? GL11.GL_LINEAR : GL11.GL_NEAREST;
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);

            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glColorMask(true, true, true, true);
            GL11.glEnable(GL11.GL_BLEND);
            GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f((argb >>> 16 & 255) / 255.0F, (argb >>> 8 & 255) / 255.0F,
                    (argb & 255) / 255.0F, (argb >>> 24 & 255) / 255.0F);

            float u0 = sourceX / textureWidth;
            float v0 = sourceY / textureHeight;
            float u1 = (sourceX + sourceWidth) / textureWidth;
            float v1 = (sourceY + sourceHeight) / textureHeight;
            GL11.glMatrixMode(state.matrixMode);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(u0, v0); GL11.glVertex2f(x, y);
            GL11.glTexCoord2f(u0, v1); GL11.glVertex2f(x, y + height);
            GL11.glTexCoord2f(u1, v1); GL11.glVertex2f(x + width, y + height);
            GL11.glTexCoord2f(u1, v0); GL11.glVertex2f(x + width, y);
            GL11.glEnd();
        } finally {
            state.restore();
        }
    }

    private static int getTextureEnvMode() {
        return GL11.glGetTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE);
    }

    private static final class State {
        private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        private final int matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        private final int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        private final int textureUnits = Math.max(1, GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS));
        private final boolean[] textureEnabled = new boolean[textureUnits];
        private final int textureBinding;
        private final int textureEnvMode;
        private final int drawTextureId;
        private final int minFilterForDrawTexture;
        private final int magFilterForDrawTexture;
        private final boolean blendEnabled = GL11.glIsEnabled(GL11.GL_BLEND);
        private final int blendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        private final int blendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        private final int blendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        private final int blendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        private final int blendEquationRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
        private final int blendEquationAlpha = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        private final boolean alphaEnabled = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        private final int alphaFunc = GL11.glGetInteger(GL11.GL_ALPHA_TEST_FUNC);
        private final float alphaRef = GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF);
        private final boolean depthEnabled = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        private final boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        private final int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        private final boolean cullEnabled = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        private final boolean[] colorMask = new boolean[4];
        private final float[] color = new float[4];
        private boolean textureMatrixPushed;

        private State(int expectedTexture) {
            this.drawTextureId = expectedTexture;
            int originalActive = this.activeTexture;
            for (int unit = 0; unit < textureUnits; ++unit) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
                textureEnabled[unit] = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            textureBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            textureEnvMode = getTextureEnvMode();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, expectedTexture);
            minFilterForDrawTexture = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER);
            magFilterForDrawTexture = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding);
            ByteBuffer mask = BufferUtils.createByteBuffer(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
            for (int i = 0; i < colorMask.length; ++i) colorMask[i] = mask.get(i) != 0;
            GL11.glGetFloatv(GL11.GL_CURRENT_COLOR, color);
            GL13.glActiveTexture(originalActive);
        }

        private void pushTextureMatrix() {
            GL11.glPushMatrix();
            textureMatrixPushed = true;
        }

        private void restore() {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            if (textureMatrixPushed) {
                GL11.glMatrixMode(GL11.GL_TEXTURE);
                GL11.glPopMatrix();
            }
            GL11.glMatrixMode(matrixMode);

            // Filter parameters belong to a texture object and are not part of GL attrib state.
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, drawTextureId);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, minFilterForDrawTexture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, magFilterForDrawTexture);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBinding);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, textureEnvMode);
            for (int unit = 0; unit < textureUnits; ++unit) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
                if (textureEnabled[unit]) GL11.glEnable(GL11.GL_TEXTURE_2D);
                else GL11.glDisable(GL11.GL_TEXTURE_2D);
            }
            GL13.glActiveTexture(activeTexture);

            GL20.glBlendEquationSeparate(blendEquationRgb, blendEquationAlpha);
            GL14.glBlendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha);
            if (blendEnabled) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
            GL11.glAlphaFunc(alphaFunc, alphaRef);
            if (alphaEnabled) GL11.glEnable(GL11.GL_ALPHA_TEST); else GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDepthFunc(depthFunc);
            GL11.glDepthMask(depthMask);
            if (depthEnabled) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
            if (cullEnabled) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glColorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3]);
            GL11.glColor4f(color[0], color[1], color[2], color[3]);
            GL20.glUseProgram(program);

            // Keep Minecraft's state manager cache coherent with the restored driver state.
            GlStateManager.resyncUiState();
            GL13.glActiveTexture(activeTexture);
        }
    }
}
