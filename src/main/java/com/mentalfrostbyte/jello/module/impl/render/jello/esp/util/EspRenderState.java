package com.mentalfrostbyte.jello.module.impl.render.jello.esp.util;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.newdawn.slick.opengl.TextureImpl;

/** Restores native and cached render state even when an entity renderer throws. */
public final class EspRenderState implements AutoCloseable {
    private final int matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
    private final int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
    private final int clientTexture = GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE);
    private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
    private final int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    private final int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
    private final int vertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final int arrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    private final int materialFace = GL11.glGetInteger(GL11.GL_COLOR_MATERIAL_FACE);
    private final int materialMode = GL11.glGetInteger(GL11.GL_COLOR_MATERIAL_PARAMETER);
    private final int[] colorMask = new int[4];
    private final int modelDepth;
    private final int projectionDepth;
    private final int[] textureDepths = new int[3];

    public EspRenderState() {
        GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, colorMask);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        modelDepth = GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH);
        GL11.glPushMatrix();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        projectionDepth = GL11.glGetInteger(GL11.GL_PROJECTION_STACK_DEPTH);
        GL11.glPushMatrix();
        for (int unit = 0; unit < textureDepths.length; unit++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            textureDepths[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_STACK_DEPTH);
            GL11.glPushMatrix();
        }
        GL13.glActiveTexture(activeTexture);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GlStateManager.resyncUiState();
    }

    @Override
    public void close() {
        for (int unit = 0; unit < textureDepths.length; unit++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            popTo(GL11.GL_TEXTURE_STACK_DEPTH, textureDepths[unit]);
        }
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        popTo(GL11.GL_PROJECTION_STACK_DEPTH, projectionDepth);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        popTo(GL11.GL_MODELVIEW_STACK_DEPTH, modelDepth);
        GL11.glPopClientAttrib();
        GL11.glPopAttrib();
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        GL20.glUseProgram(program);
        GL30.glBindVertexArray(vertexArray);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer);
        GL13.glActiveTexture(activeTexture);
        GL13.glClientActiveTexture(clientTexture);
        GL11.glMatrixMode(matrixMode);
        // resyncUiState covers textures, alpha, blend, depth and lighting, but not
        // color writes. Force the cached mask through a different value first.
        RenderSystem.colorMask(colorMask[0] == 0, colorMask[1] == 0, colorMask[2] == 0, colorMask[3] == 0);
        RenderSystem.colorMask(colorMask[0] != 0, colorMask[1] != 0, colorMask[2] != 0, colorMask[3] != 0);
        GlStateManager.resyncUiState();
        TextureImpl.unbind();
    }

    private static void popTo(int depthProperty, int depth) {
        while (GL11.glGetInteger(depthProperty) > depth) GL11.glPopMatrix();
    }
}
