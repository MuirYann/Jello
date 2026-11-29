package com.mentalfrostbyte.jello.module.impl.render;

import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL;
import org.apache.logging.log4j.LogManager;
import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static org.lwjgl.opengl.GL33C.*;

public final class HandOutlineRenderer {
    private final int[] programs = new int[6], targets = new int[8], textures = new int[8];
    private int vao, w, h, front, program;
    private boolean primed;
    private long start;
    private int arc, arcParams;
    private long arcLast;
    private double arcTime;
    private boolean arcFailed;

    private void lightning(int width, int height, float speed, float opacity, float glow) {
        if (arcFailed) return;
        if (arc == 0) {
            int vs = 0, fs = 0;
            try {
                vs = compile(GL_VERTEX_SHADER, VERT);
                fs = compile(GL_FRAGMENT_SHADER, source("lightning"));
                arc = glCreateProgram();
                glAttachShader(arc, vs);
                glAttachShader(arc, fs);
                glLinkProgram(arc);
                if (glGetProgrami(arc, GL_LINK_STATUS) == 0) throw new IllegalStateException(glGetProgramInfoLog(arc));
                glUseProgram(arc);
                glUniform1i(glGetUniformLocation(arc, "silhouette"), 0);
                arcParams = glGetUniformLocation(arc, "params");
            } catch (RuntimeException e) {
                arcFailed = true;
                LogManager.getLogger(HandOutlineRenderer.class).error("Hand lightning disabled", e);
                return;
            } finally {
                if (fs != 0) glDeleteShader(fs);
                if (vs != 0) glDeleteShader(vs);
            }
        }
        long now = System.nanoTime();
        if (arcLast != 0) arcTime += (now - arcLast) * 1e-9 * speed;
        arcLast = now;
        glUseProgram(arc);
        glUniform4f(arcParams, (float) arcTime, (float) height / 1080, opacity, glow);
        glBindTexture(GL_TEXTURE_2D, textures[0]);
        glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ZERO, GL_ONE);
        quad();
    }

    private static final String VERT =
            "#version 150\nout vec2 texCoord; void main(){vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);texCoord=p;gl_Position=vec4(p*2.-1.,0,1);}";
    private static final String MASK =
            "#version 150\nuniform sampler2D Sampler0; in vec2 texCoord; out vec4 fragColor; void main(){fragColor=vec4(texture(Sampler0,texCoord).r<1.0 ? 1.0 : 0.0);}";

    private static int compile(int type, String code) {
        int shader = glCreateShader(type);
        glShaderSource(shader, code);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) {
            String error = glGetShaderInfoLog(shader);
            glDeleteShader(shader);
            throw new IllegalStateException(error);
        }
        return shader;
    }

    private static String source(String name) {
        try (var stream = HandOutlineRenderer.class.getResourceAsStream(
                     "/assets/jello/shaders/hand/" + name + ".fsh")) {
            if (stream == null) throw new IllegalStateException("Missing hand shader: " + name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    private void init(int width, int height) {
        if (w == width && h == height) return;
        close();
        w = width;
        h = height;
        start = System.nanoTime();
        vao = glGenVertexArrays();
        int vs = compile(GL_VERTEX_SHADER, VERT);
        try {
            String[] names = {"mask", "expand", "smooth", "aurora", "trail", "blit"};
            for (int i = 0; i < 6; i++) {
                int fs = compile(GL_FRAGMENT_SHADER, i == 0 ? MASK : source(names[i]));
                try {
                    int p = programs[i] = glCreateProgram();
                    glAttachShader(p, vs);
                    glAttachShader(p, fs);
                    glLinkProgram(p);
                    if (glGetProgrami(p, GL_LINK_STATUS) == 0)
                        throw new IllegalStateException(names[i] + ": " + glGetProgramInfoLog(p));
                } finally {
                    glDeleteShader(fs);
                }
            }
        } finally {
            glDeleteShader(vs);
        }
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
        for (int i = 0; i < 8; i++) {
            textures[i] = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, textures[i]);
            boolean history = i >= 6;
            glTexImage2D(GL_TEXTURE_2D, 0, history ? GL_RGBA16F : GL_RGBA8, w, h, 0, GL_RGBA,
                    history ? GL_HALF_FLOAT : GL_UNSIGNED_BYTE, 0L);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            targets[i] = glGenFramebuffers();
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, targets[i]);
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[i], 0);
            if (glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("Hand FBO " + i);
        }
    }

    private void pass(int p, int tex, int fbo, int width, int height) {
        glUseProgram(program = programs[p]);
        glUniform1i(glGetUniformLocation(program, "Sampler0"), 0);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
        glViewport(0, 0, width, height);
        glBindTexture(GL_TEXTURE_2D, tex);
    }

    private void val(String key, float value) {
        glUniform1f(glGetUniformLocation(program, key), value);
    }

    private void pair(String key, float x, float y) {
        glUniform2f(glGetUniformLocation(program, key), x, y);
    }

    private void four(String key, float x, float y, float z, float a) {
        glUniform4f(glGetUniformLocation(program, key), x, y, z, a);
    }

    private void color(String key, Color c, float a) {
        four(key, c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, a);
    }

    private void quad() {
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    public void draw(Framebuffer fb, HandOutline m) {
        if (fb.depthBuffer <= 0 || fb.framebufferObject != glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)) return;
        int width = fb.framebufferTextureWidth, height = fb.framebufferTextureHeight;
        if (width < 1 || height < 1) return;
        int dest = fb.framebufferObject;
        int oldProgram = glGetInteger(GL_CURRENT_PROGRAM), oldVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        boolean samplers = GL.getCapabilities().OpenGL33 || GL.getCapabilities().GL_ARB_sampler_objects;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        glActiveTexture(GL_TEXTURE0);
        int sampler = samplers ? glGetInteger(GL_SAMPLER_BINDING) : 0;
        try {
            if (samplers) glBindSampler(0, 0);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            init(Math.max(1, (width + 1) / 2), Math.max(1, (height + 1) / 2));
            glBindVertexArray(vao);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_SCISSOR_TEST);
            glDisable(GL_CULL_FACE);
            glDisable(GL_STENCIL_TEST);
            glDisable(GL_COLOR_LOGIC_OP);
            glDisable(GL_BLEND);
            glDepthMask(false);
            glColorMask(true, true, true, true);
            pass(0, fb.depthBuffer, targets[0], w, h);
            quad();
            float ratio = (float) w / width;
            for (int i = 0; i < 4; i++) {
                pass(i < 2 ? 1 : 2, textures[i], targets[i + 1], w, h);
                pair("uSourceSize", w, h);
                pair("uDirection", 1 - i % 2, i % 2);
                val(i < 2 ? "uPadding" : "uRadius", (i < 2 ? m.padding : m.smoothing).getCurrentValue() * ratio);
                quad();
            }
            pass(3, textures[4], targets[5], w, h);
            pair("uMaskSize", w, h);
            pair("uOutSize", width, height);
            color("uColorPrimary", new Color(m.primary.getCurrentValue()), m.opacity.getCurrentValue() / 100);
            color("uColorSecondary", new Color(m.secondary.getCurrentValue()), m.fill.getCurrentValue() / 100);
            four("uMotion", (float) ((System.nanoTime() - start) * 1e-9 % 3600), m.speed.getCurrentValue(), 2,
                    m.outline.getCurrentValue() * ratio);
            four("uOptions", m.glow.getCurrentValue() / 100, m.outlineOnly.getCurrentValue() ? 1 : 0, 0, 0);
            quad();
            int src = 5;
            if (m.trail.getCurrentValue()) {
                int dst = 6 + front;
                float fade = m.fade.getCurrentValue() / 100;
                pass(4, textures[6 + (front ^ 1)], targets[dst], w, h);
                if (primed) {
                    four("uTint", fade, fade, fade, fade);
                    val("uPremultiply", 0);
                    quad();
                } else
                    glClearBufferfv(GL_COLOR, 0, new float[4]);
                glEnable(GL_BLEND);
                glBlendEquation(GL_FUNC_ADD);
                glBlendFunc(GL_ONE, GL_ONE);
                glBindTexture(GL_TEXTURE_2D, textures[5]);
                four("uTint", 1, 1, 1, (1 - fade) * m.intensity.getCurrentValue() / 100);
                val("uPremultiply", 1);
                quad();
                primed = true;
                front ^= 1;
                src = dst;
            } else
                primed = false;
            pass(5, textures[src], dest, width, height);
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            if (m.trail.getCurrentValue())
                glBlendFunc(GL_ONE, GL_ONE);
            else
                glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            quad();
            if (m.lightning.getCurrentValue())
                lightning(width, height, m.speed.getCurrentValue(), m.opacity.getCurrentValue() / 100, m.glow.getCurrentValue() / 100);
            else
                arcLast = 0;
        } finally {
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, dest);
            glUseProgram(oldProgram);
            glBindVertexArray(oldVao);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
            if (samplers) glBindSampler(0, sampler);
            GL11.glPopAttrib();
        }
    }

    public void resetTrail() {
        primed = false;
    }

    public void close() {
        if (arc != 0) glDeleteProgram(arc);
        arc = 0;
        arcLast = 0;
        arcTime = 0;
        arcFailed = false;
        for (int p : programs)
            if (p != 0) glDeleteProgram(p);
        for (int f : targets)
            if (f != 0) glDeleteFramebuffers(f);
        for (int t : textures)
            if (t != 0) glDeleteTextures(t);
        if (vao != 0) glDeleteVertexArrays(vao);
        Arrays.fill(programs, 0);
        Arrays.fill(targets, 0);
        Arrays.fill(textures, 0);
        vao = w = h = front = 0;
        primed = false;
    }
}
