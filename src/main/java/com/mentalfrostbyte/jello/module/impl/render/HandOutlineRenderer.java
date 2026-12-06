package com.mentalfrostbyte.jello.module.impl.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.RenderTypeBuffers;
import net.minecraft.client.renderer.WorldVertexBufferUploader;
import net.minecraft.client.shader.Framebuffer;
import net.optifine.render.GlAlphaState;
import net.optifine.render.GlBlendState;
import net.optifine.render.GlCullState;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.lwjgl.opengl.GL33C.*;

/** Legacy-GL adaptation of ItemChams' capture, process and composite lifecycle. */
public final class HandOutlineRenderer {
    private static final String VERT = "#version 150\nout vec2 texCoord; void main(){"
            + "vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);texCoord=p;gl_Position=vec4(p*2.-1.,0,1);}";
    private static final float[] CLEAR = new float[4];
    private final int[] programs = new int[6], targets = new int[8], textures = new int[8];
    private int captureTarget, captureColor, captureDepth, captureWidth, captureHeight;
    private int vao, w, h, front, program;
    private boolean captured, primed;
    private long start, lastFrame;
    private RecordingBuffers recording;
    private final BufferBuilder replay = new BufferBuilder(256);
    private int arc, arcParams;
    private long arcLast;
    private double arcTime;
    private boolean arcFailed;

    /** Own builders keep unrelated world/GUI buffers out of the recorded frame. */
    public IRenderTypeBuffer.Impl beginRecording(RenderTypeBuffers vanilla) {
        RenderSystem.assertThread(RenderSystem::isOnRenderThread);
        captured = false;
        if (recording == null) recording = new RecordingBuffers(vanilla);
        recording.batches.clear();
        return recording;
    }

    public void discardRecording() {
        if (recording != null) recording.batches.clear();
    }

    /**
     * Replays submitted vertices, not the item renderer: animation and Forge callbacks have already
     * run once. Both attachments are private and cleared; world depth is never read or copied.
     */
    public void capture(Framebuffer scene) {
        RenderSystem.assertThread(RenderSystem::isOnRenderThread);
        captured = false;
        if (!isSceneBound(scene) || recording == null || recording.batches.isEmpty()) {
            resetTrail();
            return;
        }
        ensureResources(scene.framebufferTextureWidth, scene.framebufferTextureHeight);
        try (ManagedState ignored = new ManagedState()) {
            glBindFramebuffer(GL_FRAMEBUFFER, captureTarget);
            glViewport(0, 0, captureWidth, captureHeight);
            glDisable(GL_SCISSOR_TEST);
            // Clear through the cache-aware API because native RenderTypes run immediately after it.
            GlStateManager.colorMask(true, true, true, true);
            GlStateManager.depthMask(true);
            glClearBufferfv(GL_COLOR, 0, CLEAR);
            glClearBufferfv(GL_DEPTH, 0, new float[]{1f});
            // The replay uploader uses legacy client-side vertex pointers. They are invalid on
            // a non-default VAO, so keep replay on VAO 0 and preserve its caller-owned array state.
            glBindVertexArray(0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            glUseProgram(0);
            for (Batch batch : recording.batches) {
                RenderType type = batch.type;
                // Glint has no independent coverage and need not run its colour hooks twice.
                if (type.isGlint()) continue;
                replay.begin(type.getDrawMode(), type.getVertexFormat());
                replay.setVertexState(batch.vertices);
                if (type.isNeedsSorting()) replay.sortVertexData(0, 0, 0);
                replay.finishDrawing();
                try {
                    type.setupRenderState();
                    // Fabulous RenderTypes may select a vanilla target in setup; redirect only the
                    // replay's draw, after setup, so it cannot write to the world or scene target.
                    glBindFramebuffer(GL_FRAMEBUFFER, captureTarget);
                    glViewport(0, 0, captureWidth, captureHeight);
                    glBindBuffer(GL_ARRAY_BUFFER, 0);
                    GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
                    try {
                        WorldVertexBufferUploader.draw(replay);
                    } finally {
                        GL11.glPopClientAttrib();
                    }
                } finally {
                    type.clearRenderState();
                }
            }
            captured = true;
        }
    }

    private static boolean isSceneBound(Framebuffer scene) {
        return scene.framebufferObject >= 0 && scene.framebufferTextureWidth > 0
                && scene.framebufferTextureHeight > 0
                && scene.framebufferObject == glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
    }

    private static int compile(int type, String code) {
        int shader = glCreateShader(type);
        try {
            glShaderSource(shader, code);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0)
                throw new IllegalStateException(glGetShaderInfoLog(shader));
            return shader;
        } catch (RuntimeException e) {
            glDeleteShader(shader);
            throw e;
        }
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

    private static int link(int vertex, String name) {
        int fragment = compile(GL_FRAGMENT_SHADER, source(name));
        int result = 0;
        try {
            result = glCreateProgram();
            glAttachShader(result, vertex);
            glAttachShader(result, fragment);
            glLinkProgram(result);
            if (glGetProgrami(result, GL_LINK_STATUS) == 0)
                throw new IllegalStateException(name + ": " + glGetProgramInfoLog(result));
            return result;
        } catch (RuntimeException e) {
            if (result != 0) glDeleteProgram(result);
            throw e;
        } finally {
            glDeleteShader(fragment);
        }
    }

    private static int texture(int width, int height, int format, int pixels, int type, int filter) {
        int result = glGenTextures();
        try {
            glBindTexture(GL_TEXTURE_2D, result);
            glTexImage2D(GL_TEXTURE_2D, 0, format, width, height, 0, pixels, type, 0L);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            if (pixels == GL_DEPTH_COMPONENT)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_NONE);
            return result;
        } catch (RuntimeException e) {
            glDeleteTextures(result);
            throw e;
        }
    }

    private static void checkTarget(String label) {
        int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        if (status != GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException(label + " framebuffer incomplete: 0x" + Integer.toHexString(status));
    }

    /** Allocation is transactional, including a failed shader link or an incomplete FBO. */
    private void ensureResources(int width, int height) {
        if (captureWidth == width && captureHeight == height && captureTarget != 0) return;
        try (RawState ignored = new RawState()) {
            closeGpu();
            try {
                glActiveTexture(GL_TEXTURE0);
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
                vao = glGenVertexArrays();
                int vertex = compile(GL_VERTEX_SHADER, VERT);
                try {
                    String[] names = {"mask", "expand", "smooth", "aurora", "trail", "blit"};
                    for (int i = 0; i < names.length; i++) programs[i] = link(vertex, names[i]);
                } finally {
                    glDeleteShader(vertex);
                }
                captureColor = texture(width, height, GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, GL_LINEAR);
                captureDepth = texture(width, height, GL_DEPTH_COMPONENT24, GL_DEPTH_COMPONENT, GL_UNSIGNED_INT, GL_NEAREST);
                captureTarget = glGenFramebuffers();
                glBindFramebuffer(GL_FRAMEBUFFER, captureTarget);
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, captureColor, 0);
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, captureDepth, 0);
                checkTarget("Hand capture");
                int halfWidth = Math.max(1, (width + 1) / 2), halfHeight = Math.max(1, (height + 1) / 2);
                for (int i = 0; i < textures.length; i++) {
                    boolean history = i >= 6;
                    textures[i] = texture(halfWidth, halfHeight, history ? GL_RGBA16F : GL_RGBA8,
                            GL_RGBA, history ? GL_HALF_FLOAT : GL_UNSIGNED_BYTE, GL_LINEAR);
                    targets[i] = glGenFramebuffers();
                    glBindFramebuffer(GL_FRAMEBUFFER, targets[i]);
                    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[i], 0);
                    checkTarget("Hand effect " + i);
                }
                // Publish dimensions only after every resource has succeeded.
                captureWidth = width;
                captureHeight = height;
                w = halfWidth;
                h = halfHeight;
                start = System.nanoTime();
            } catch (RuntimeException e) {
                closeGpu();
                throw e;
            }
        }
    }

    private void pass(int p, int tex, int fbo, int width, int height) {
        glUseProgram(program = programs[p]);
        glUniform1i(glGetUniformLocation(program, "Sampler0"), 0);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
        glViewport(0, 0, width, height);
        glActiveTexture(GL_TEXTURE0);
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

    private static void quad() {
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    public void draw(Framebuffer scene, HandOutline m) {
        RenderSystem.assertThread(RenderSystem::isOnRenderThread);
        if (!captured || !isSceneBound(scene) || captureWidth != scene.framebufferTextureWidth
                || captureHeight != scene.framebufferTextureHeight) {
            resetTrail();
            return;
        }
        captured = false; // A frame may be composed at most once.
        long now = System.nanoTime();
        if (lastFrame == 0 || now - lastFrame > 250_000_000L) primed = false;
        float frameScale = lastFrame == 0 ? 1 : Math.min(4f, (now - lastFrame) * 60e-9f);
        lastFrame = now;
        try (RawState ignored = new RawState()) {
            glActiveTexture(GL_TEXTURE0);
            if (hasSamplers()) {
                glBindSampler(0, 0);
                glBindSampler(1, 0);
            }
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            glBindVertexArray(vao);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_SCISSOR_TEST);
            glDisable(GL_CULL_FACE);
            glDisable(GL_STENCIL_TEST);
            glDisable(GL_COLOR_LOGIC_OP);
            glDisable(GL_BLEND);
            glDepthMask(false);
            glColorMask(true, true, true, true);
            pass(0, captureColor, targets[0], w, h);
            glUniform1i(glGetUniformLocation(program, "DepthSampler"), 1);
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, captureDepth);
            glActiveTexture(GL_TEXTURE0);
            pair("uCaptureSize", captureWidth, captureHeight);
            quad();
            float ratio = (float) w / captureWidth;
            for (int i = 0; i < 4; i++) {
                pass(i < 2 ? 1 : 2, textures[i], targets[i + 1], w, h);
                pair("uSourceSize", w, h);
                pair("uDirection", 1 - i % 2, i % 2);
                val(i < 2 ? "uPadding" : "uRadius", (i < 2 ? m.padding : m.smoothing).getCurrentValue() * ratio);
                quad();
            }
            pass(3, textures[4], targets[5], w, h);
            pair("uMaskSize", w, h);
            pair("uOutSize", captureWidth, captureHeight);
            color("uColorPrimary", new Color(m.primary.getCurrentValue()), m.opacity.getCurrentValue() / 100);
            color("uColorSecondary", new Color(m.secondary.getCurrentValue()), m.fill.getCurrentValue() / 100);
            four("uMotion", (float) ((now - start) * 1e-9 % 3600), m.speed.getCurrentValue(), 2,
                    m.outline.getCurrentValue() * ratio);
            four("uOptions", m.glow.getCurrentValue() / 100, m.outlineOnly.getCurrentValue() ? 1 : 0, 0, 0);
            quad();
            int src = 5;
            if (m.trail.getCurrentValue()) {
                int dst = 6 + front;
                float fade = (float) Math.pow(m.fade.getCurrentValue() / 100, frameScale);
                pass(4, textures[6 + (front ^ 1)], targets[dst], w, h);
                if (primed) {
                    four("uTint", fade, fade, fade, fade);
                    val("uPremultiply", 0);
                    quad();
                } else {
                    // Neither uninitialised history texture is ever sampled.
                    glClearBufferfv(GL_COLOR, 0, CLEAR);
                }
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
            } else {
                primed = false;
            }
            pass(5, textures[src], scene.framebufferObject, captureWidth, captureHeight);
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            if (m.trail.getCurrentValue()) glBlendFunc(GL_ONE, GL_ONE);
            else glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            quad();
            if (m.lightning.getCurrentValue())
                lightning(captureHeight, m.speed.getCurrentValue(), m.opacity.getCurrentValue() / 100, m.glow.getCurrentValue() / 100);
            else arcLast = 0;
        }
    }

    private void lightning(int height, float speed, float opacity, float glow) {
        if (arcFailed) return;
        if (arc == 0) {
            int vertex = 0;
            try {
                vertex = compile(GL_VERTEX_SHADER, VERT);
                arc = link(vertex, "lightning");
                glUseProgram(arc);
                glUniform1i(glGetUniformLocation(arc, "silhouette"), 0);
                arcParams = glGetUniformLocation(arc, "params");
            } catch (RuntimeException e) {
                if (arc != 0) glDeleteProgram(arc);
                arc = 0;
                arcFailed = true;
                LogManager.getLogger(HandOutlineRenderer.class).error("Hand lightning disabled", e);
                return;
            } finally {
                if (vertex != 0) glDeleteShader(vertex);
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

    public void resetTrail() {
        captured = primed = false;
        front = 0;
        lastFrame = arcLast = 0;
    }

    public void close() {
        if (RenderSystem.isOnRenderThread()) closeGpu();
        else RenderSystem.recordRenderCall(this::closeGpu);
    }

    private void closeGpu() {
        if (arc != 0) glDeleteProgram(arc);
        if (captureTarget != 0) glDeleteFramebuffers(captureTarget);
        if (captureColor != 0) glDeleteTextures(captureColor);
        if (captureDepth != 0) glDeleteTextures(captureDepth);
        for (int p : programs) if (p != 0) glDeleteProgram(p);
        for (int f : targets) if (f != 0) glDeleteFramebuffers(f);
        for (int t : textures) if (t != 0) glDeleteTextures(t);
        if (vao != 0) glDeleteVertexArrays(vao);
        Arrays.fill(programs, 0);
        Arrays.fill(targets, 0);
        Arrays.fill(textures, 0);
        captureTarget = captureColor = captureDepth = captureWidth = captureHeight = 0;
        arc = arcParams = vao = w = h = program = 0;
        arcTime = 0;
        arcFailed = false;
        resetTrail();
    }

    private static boolean hasSamplers() {
        return GL.getCapabilities().OpenGL33 || GL.getCapabilities().GL_ARB_sampler_objects;
    }

    private static final class Batch {
        final RenderType type;
        final BufferBuilder.State vertices;

        Batch(RenderType type, BufferBuilder.State vertices) {
            this.type = type;
            this.vertices = vertices;
        }
    }

    private static final class RecordingBuffers extends IRenderTypeBuffer.Impl {
        final List<Batch> batches = new ArrayList<>();

        RecordingBuffers(RenderTypeBuffers vanilla) {
            super(new BufferBuilder(256), ownFixedBuffers(vanilla));
        }

        private static Map<RenderType, BufferBuilder> ownFixedBuffers(RenderTypeBuffers vanilla) {
            Map<RenderType, BufferBuilder> result = new LinkedHashMap<>();
            for (RenderType type : vanilla.fixedBuffers.keySet())
                result.put(type, new BufferBuilder(type.getBufferSize()));
            return result;
        }

        @Override
        public void finish(RenderType type) {
            BufferBuilder builder = fixedBuffers.getOrDefault(type, buffer);
            if ((Objects.equals(lastRenderType, type) || builder != buffer)
                    && startedBuffers.contains(builder) && builder.isDrawing())
                batches.add(new Batch(type, builder.getVertexState()));
            // This is still the native main-target draw, with its normal sorting and alpha state.
            super.finish(type);
        }
    }

    /** Raw post-processing never calls cached GL setters; restore all non-attrib objects explicitly. */
    private static class RawState implements AutoCloseable {
        final int draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        final int shader = glGetInteger(GL_CURRENT_PROGRAM), vertexArray = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        final int arrayBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING), unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        final int active = glGetInteger(GL_ACTIVE_TEXTURE), clientActive = glGetInteger(org.lwjgl.opengl.GL13.GL_CLIENT_ACTIVE_TEXTURE);
        final int[] viewport = new int[4], samplers = new int[3];

        RawState() {
            glGetIntegerv(GL_VIEWPORT, viewport);
            if (hasSamplers()) {
                for (int i = 0; i < samplers.length; i++) {
                    glActiveTexture(GL_TEXTURE0 + i);
                    samplers[i] = glGetInteger(GL_SAMPLER_BINDING);
                }
                glActiveTexture(active);
            }
            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        }

        @Override
        public void close() {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw);
            glUseProgram(shader);
            glBindVertexArray(vertexArray);
            glBindBuffer(GL_ARRAY_BUFFER, arrayBuffer);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
            if (hasSamplers())
                for (int i = 0; i < samplers.length; i++) glBindSampler(i, samplers[i]);
            GL11.glPopAttrib();
            glActiveTexture(active);
            org.lwjgl.opengl.GL13.glClientActiveTexture(clientActive);
        }
    }

    /** Native RenderType replay also changes Minecraft's caches, which glPopAttrib cannot restore. */
    private static final class ManagedState extends RawState {
        final GlAlphaState alpha = new GlAlphaState();
        final GlBlendState blend = new GlBlendState();
        final GlCullState cull = new GlCullState();
        final boolean depth = glIsEnabled(GL_DEPTH_TEST), depthWrite = glGetBoolean(GL_DEPTH_WRITEMASK);
        final boolean fog = glIsEnabled(GL11.GL_FOG);
        final boolean lighting = glIsEnabled(GL11.GL_LIGHTING), material = glIsEnabled(GL11.GL_COLOR_MATERIAL);
        final boolean offset = glIsEnabled(GL_POLYGON_OFFSET_FILL);
        final int depthFunc = glGetInteger(GL_DEPTH_FUNC), shade = glGetInteger(GL11.GL_SHADE_MODEL);
        final int fogMode = glGetInteger(GL11.GL_FOG_MODE);
        final int materialFace = glGetInteger(GL11.GL_COLOR_MATERIAL_FACE), materialMode = glGetInteger(GL11.GL_COLOR_MATERIAL_PARAMETER);
        final float offsetFactor = glGetFloat(GL_POLYGON_OFFSET_FACTOR), offsetUnits = glGetFloat(GL_POLYGON_OFFSET_UNITS);
        final float fogStart = glGetFloat(GL11.GL_FOG_START), fogEnd = glGetFloat(GL11.GL_FOG_END), fogDensity = glGetFloat(GL11.GL_FOG_DENSITY);
        final float[] color = new float[4];
        final int[] colorWrite = new int[4];
        final int[] boundTextures = new int[3];
        final boolean[] textureEnabled = new boolean[3];
        final float[][] textureMatrices = new float[3][16];

        ManagedState() {
            GlStateManager.getAlphaState(alpha);
            GlStateManager.getBlendState(blend);
            GlStateManager.getCullState(cull);
            glGetFloatv(GL11.GL_CURRENT_COLOR, color);
            glGetIntegerv(GL_COLOR_WRITEMASK, colorWrite);
            for (int i = 0; i < boundTextures.length; i++) {
                glActiveTexture(GL_TEXTURE0 + i);
                boundTextures[i] = glGetInteger(GL_TEXTURE_BINDING_2D);
                textureEnabled[i] = glIsEnabled(GL_TEXTURE_2D);
                glGetFloatv(GL11.GL_TEXTURE_MATRIX, textureMatrices[i]);
            }
            glActiveTexture(active);
        }

        @Override
        public void close() {
            try {
                GlStateManager.setAlphaState(alpha);
                GlStateManager.setBlendState(blend);
                GlStateManager.setCullState(cull);
                if (depth) GlStateManager.enableDepthTest(); else GlStateManager.disableDepthTest();
                GlStateManager.depthFunc(depthFunc);
                GlStateManager.depthMask(depthWrite);
                GlStateManager.colorMask(colorWrite[0] != 0, colorWrite[1] != 0, colorWrite[2] != 0, colorWrite[3] != 0);
                if (lighting) GlStateManager.enableLighting(); else GlStateManager.disableLighting();
                if (material) GlStateManager.enableColorMaterial(); else GlStateManager.disableColorMaterial();
                GlStateManager.colorMaterial(materialFace, materialMode);
                if (fog) GlStateManager.enableFog(); else GlStateManager.disableFog();
                GlStateManager.fogMode(fogMode);
                GlStateManager.fogStart(fogStart);
                GlStateManager.fogEnd(fogEnd);
                GlStateManager.fogDensity(fogDensity);
                GlStateManager.shadeModel(shade);
                GlStateManager.polygonOffset(offsetFactor, offsetUnits);
                if (offset) GlStateManager.enablePolygonOffset(); else GlStateManager.disablePolygonOffset();
                GlStateManager.color4f(color[0], color[1], color[2], color[3]);
                for (int i = 0; i < boundTextures.length; i++) {
                    GlStateManager.activeTexture(GL_TEXTURE0 + i);
                    glActiveTexture(GL_TEXTURE0 + i);
                    GlStateManager.bindTexture(boundTextures[i]);
                    if (textureEnabled[i]) GlStateManager.enableTexture(); else GlStateManager.disableTexture();
                    GL11.glMatrixMode(GL11.GL_TEXTURE);
                    GL11.glLoadMatrixf(textureMatrices[i]);
                }
                GlStateManager.activeTexture(active);
                GlStateManager.clientActiveTexture(clientActive);
                GlStateManager.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            } finally {
                super.close();
            }
        }
    }
}
