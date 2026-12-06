package com.mentalfrostbyte.jello.util.client.render.ui;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Small compatibility-OpenGL backend; contains no Minecraft initialization. */
public final class UiShapeRenderer {
    private static int program;
    private static int halfSizeLocation, radiusLocation, strokeWidthLocation, fillLocation, strokeLocation;
    private static int sigmaLocation, spreadLocation, modeLocation;
    private UiShapeRenderer() { }

    public static void rectangle(float x, float y, float width, float height, float radius,
                                 int fill, float strokeWidth, int stroke) {
        render(x, y, width, height, radius, fill, strokeWidth, stroke, 0, 0, 0);
    }
    public static void mask(float x, float y, float width, float height, float radius) {
        render(x, y, width, height, radius, 0xFFFFFFFF, 0, 0, 0, 0, 2);
    }
    public static void shadow(float x, float y, float width, float height, float radius,
                              float sigma, float spread, int color) {
        if (!(sigma > 0) || !Float.isFinite(sigma) || !Float.isFinite(spread)) return;
        render(x, y, width, height, radius, color, 0, 0, sigma, spread, 1);
    }
    private static void render(float x, float y, float width, float height, float radius,
                               int fill, float strokeWidth, int stroke, float sigma, float spread, int mode) {
        if (!(width > 0 && height > 0) || !Float.isFinite(x) || !Float.isFinite(y)
                || !Float.isFinite(width) || !Float.isFinite(height) || ((fill | stroke) >>> 24) == 0) return;
        ensureProgram();
        float r = Float.isFinite(radius) ? Math.max(0, Math.min(radius, Math.min(width, height) * 0.5F)) : 0;
        float sw = Float.isFinite(strokeWidth) ? Math.max(0, Math.min(strokeWidth, Math.min(width, height) * 0.5F)) : 0;
        float padding = mode == 1 ? sigma * 3.5F + Math.max(0, spread) + 2 : 2;
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL20.glUseProgram(program);
            GL20.glUniform2f(halfSizeLocation, width * 0.5F, height * 0.5F);
            GL20.glUniform1f(radiusLocation, r);
            GL20.glUniform1f(strokeWidthLocation, sw);
            color(fillLocation, fill);
            color(strokeLocation, stroke);
            GL20.glUniform1f(sigmaLocation, sigma);
            GL20.glUniform1f(spreadLocation, spread);
            GL20.glUniform1i(modeLocation, mode);
            float hx = width * 0.5F, hy = height * 0.5F;
            GL11.glBegin(GL11.GL_QUADS);
            vertex(x - padding, y - padding, -hx - padding, -hy - padding);
            vertex(x - padding, y + height + padding, -hx - padding, hy + padding);
            vertex(x + width + padding, y + height + padding, hx + padding, hy + padding);
            vertex(x + width + padding, y - padding, hx + padding, -hy - padding);
            GL11.glEnd();
        } finally {
            GL20.glUseProgram(previousProgram);
            GL11.glPopAttrib();
        }
    }
    private static void vertex(float x, float y, float u, float v) {
        GL11.glTexCoord2f(u, v);
        GL11.glVertex2f(x, y);
    }
    private static void color(int location, int argb) {
        GL20.glUniform4f(location, (argb >>> 16 & 255) / 255F, (argb >>> 8 & 255) / 255F,
                (argb & 255) / 255F, (argb >>> 24) / 255F);
    }
    private static void ensureProgram() {
        if (program != 0) return;
        int vertex = 0, fragment = 0, linked = 0;
        try {
            vertex = compile(GL20.GL_VERTEX_SHADER, source("shape.vsh"));
            fragment = compile(GL20.GL_FRAGMENT_SHADER, source("shape.fsh"));
            linked = GL20.glCreateProgram();
            GL20.glAttachShader(linked, vertex);
            GL20.glAttachShader(linked, fragment);
            GL20.glLinkProgram(linked);
            if (GL20.glGetProgrami(linked, GL20.GL_LINK_STATUS) == 0)
                throw new IllegalStateException("Unable to link UI shape shader: " + GL20.glGetProgramInfoLog(linked));
            program = linked;
            linked = 0;
            halfSizeLocation = uniform("halfSize");
            radiusLocation = uniform("radius");
            strokeWidthLocation = uniform("strokeWidth");
            fillLocation = uniform("fillColor");
            strokeLocation = uniform("strokeColor");
            sigmaLocation = uniform("shadowSigma");
            spreadLocation = uniform("shadowSpread");
            modeLocation = uniform("shadowMode");
        } catch (IOException error) {
            throw new IllegalStateException("Unable to read UI shape shaders", error);
        } finally {
            if (vertex != 0) GL20.glDeleteShader(vertex);
            if (fragment != 0) GL20.glDeleteShader(fragment);
            if (linked != 0) GL20.glDeleteProgram(linked);
        }
    }
    private static int uniform(String name) { return GL20.glGetUniformLocation(program, name); }
    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(shader);
            GL20.glDeleteShader(shader);
            throw new IllegalStateException("Unable to compile UI shape shader: " + log);
        }
        return shader;
    }
    private static String source(String name) throws IOException {
        try (InputStream input = UiShapeRenderer.class.getResourceAsStream("/assets/jello/shaders/ui/" + name)) {
            if (input == null) throw new IOException("Missing UI shape shader " + name);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
    /** Invoke while the render context is still alive, on reload or shutdown. */
    public static void cleanup() {
        if (program != 0) GL20.glDeleteProgram(program);
        program = 0;
    }
}
