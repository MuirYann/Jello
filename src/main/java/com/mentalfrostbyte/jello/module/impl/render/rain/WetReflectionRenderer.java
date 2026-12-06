package com.mentalfrostbyte.jello.module.impl.render.rain;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import net.optifine.Config;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.lwjgl.opengl.GL33.*;

/**
 * Low-resolution, depth-validated screen-space reflections for caller-supplied wet quads.
 *
 * <p>Call on the render thread after the world (including entities) has drawn. The standard
 * Minecraft framebuffer must still be bound and the active matrices must be camera-relative.
 * This renderer snapshots the existing color/depth textures once per {@link #begin(float, float)};
 * it never re-renders the world or searches world data.</p>
 *
 * <p>Geometry API is immediate-mode compatible: begin opens {@code GL_QUADS}; call {@link
 * #vertex(double, double, double, float)} four times per quad, or use {@link #surface} for a flat
 * rectangle, then call {@link #end()}. The caller must not issue other GL commands between begin
 * and end.</p>
 */
public final class WetReflectionRenderer implements AutoCloseable {
    private static final int MAX_CAPTURE_WIDTH = 1280;
    private static final int MAX_CAPTURE_HEIGHT = 720;
    private static final float DEFAULT_COVERAGE = 0.35F;
    private static final float DEFAULT_RAY_LENGTH = 64.0F;
    private static final long RETRY_DELAY_NANOS = 30_000_000_000L;
    private static final String SHADER_ROOT = "/assets/jello/shaders/rain/";
    private static final Logger LOGGER = LogManager.getLogger(WetReflectionRenderer.class);
    private final int[] viewport = new int[4];
    private final FloatBuffer matrixBuffer = org.lwjgl.BufferUtils.createFloatBuffer(16);
    private SnapshotUniforms snapshotUniforms;
    private ReflectionUniforms reflectionUniforms;
    private CompositeUniforms compositeUniforms;
    private long retryAfterNanos;
    private boolean failureLogged;

    private int snapshotProgram;
    private int reflectionProgram;
    private int compositeProgram;
    private int captureColor;
    private int captureDepth;
    private int reflectionColor;
    private int colorTarget;
    private int depthTarget;
    private int reflectionTarget;
    private int captureWidth;
    private int captureHeight;
    private int depthWidth;
    private int depthHeight;
    private int sceneTarget;
    // Retain only positions: final compositing replays exact full-resolution surface coverage.
    private double[] vertices = new double[3 * 256];
    private int vertexValues;
    private boolean drawing;
    private RawState frameState;

    /**
     * Captures bounded-resolution scene color and native depth, then starts a wet-quad batch.
     * Returns false (without leaving GL state changed) if the standard scene target is unavailable,
     * a shaderpack is active, the context is not compatibility-profile GL, or setup fails.
     */
    public boolean begin(float strength, float time) {
        if (!RenderSystem.isOnRenderThread() || strength <= 0.0F) return false;
        var camera = Minecraft.getInstance().gameRenderer.getActiveRenderInfo().getProjectedView();
        return begin(strength, time, camera.x, camera.z, DEFAULT_COVERAGE);
    }

    /**
     * Starts a batch with the absolute render-camera X/Z and puddle area coverage in [0, 1].
     * Vertices remain camera-relative. Supply the interpolated render camera, not the player position.
     * World anchoring is periodic only every 4096 blocks and does not depend on quad boundaries.
     */
    public boolean begin(float strength, float time, double cameraX, double cameraZ, float coverage) {
        return begin(strength, time, cameraX, cameraZ, coverage, DEFAULT_RAY_LENGTH);
    }

    /** Optional ray extent in world blocks; sample count remains bounded independently of this value. */
    public boolean begin(float strength, float time, double cameraX, double cameraZ, float coverage,
                         float maxRayLength) {
        if (drawing || !Float.isFinite(strength) || !Float.isFinite(time)
                || !Float.isFinite(maxRayLength) || maxRayLength <= 0.0F
                || !Double.isFinite(cameraX) || !Double.isFinite(cameraZ) || !Float.isFinite(coverage)
                || strength <= 0.0F || coverage <= 0.0F || !RenderSystem.isOnRenderThread()
                || Config.isShaders() || !isCompatibilityContext()
                || (retryAfterNanos != 0 && System.nanoTime() - retryAfterNanos < 0)) {
            return false;
        }

        Framebuffer scene = Minecraft.getInstance().getFramebuffer();
        glGetIntegerv(GL_VIEWPORT, viewport);
        if (!isStandardSceneBound(scene, viewport)) return false;
        float[] projection = currentProjection();
        float[] inverseProjection = invert4x4(projection);
        if (inverseProjection == null) return false;

        float scale = Math.min(1.0F, Math.min((float) MAX_CAPTURE_WIDTH / viewport[2],
                (float) MAX_CAPTURE_HEIGHT / viewport[3]));
        int width = Math.max(1, Math.round(viewport[2] * scale));
        int height = Math.max(1, Math.round(viewport[3] * scale));
        try {
            frameState = new RawState();
            ensureResources(width, height, viewport[2], viewport[3]);
            captureScene(scene, viewport);
            sceneTarget = scene.framebufferObject;
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, reflectionTarget);
            glViewport(0, 0, captureWidth, captureHeight);
            glClearColor(0.0F, 0.0F, 0.0F, 0.0F);
            glClear(GL_COLOR_BUFFER_BIT);
            configureSurface(strength, time, cameraX, cameraZ, coverage, projection, inverseProjection,
                    Math.max(8.0F, Math.min(128.0F, maxRayLength)));
            vertexValues = 0;
            glBegin(GL_QUADS);
            drawing = true;
            retryAfterNanos = 0;
            return true;
        } catch (RuntimeException failure) {
            retryAfterNanos = System.nanoTime() + RETRY_DELAY_NANOS;
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("Rain reflections unavailable; retrying GPU initialization after a 30s cooldown", failure);
            }
            closeGpu();
            if (frameState != null) {
                frameState.close();
                frameState = null;
            }
            drawing = false;
            return false;
        }
    }

    /** Adds one camera-relative world vertex to the current GL_QUADS batch. */
    public void vertex(double x, double y, double z, float alpha) {
        if (!drawing) {
            throw new IllegalStateException("vertex requires an active WetReflectionRenderer.begin()");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("Wet reflection vertex must be finite");
        }
        if (vertexValues + 3 > vertices.length) vertices = Arrays.copyOf(vertices, vertices.length * 2);
        vertices[vertexValues++] = x;
        vertices[vertexValues++] = y;
        vertices[vertexValues++] = z;
        float coverage = Float.isFinite(alpha) ? clamp01(alpha) : 0.0F;
        GL11.glColor4f(1.0F, 1.0F, 1.0F, coverage);
        GL11.glNormal3f(0.0F, 1.0F, 0.0F);
        GL11.glVertex3d(x, y, z);
    }

    /** Draws a horizontal camera-relative rectangle as one quad. */
    public void surface(double x0, double y, double z0, double x1, double z1, float alpha) {
        if (!drawing) {
            throw new IllegalStateException("surface requires an active WetReflectionRenderer.begin()");
        }
        vertex(x0, y, z0, alpha);
        vertex(x0, y, z1, alpha);
        vertex(x1, y, z1, alpha);
        vertex(x1, y, z0, alpha);
    }

    /** Ends the immediate-mode batch and restores all saved GL state. */
    public void end() {
        if (!drawing) {
            return;
        }
        try {
            glEnd();
            compositeSurfaces();
        } finally {
            drawing = false;
            vertexValues = 0;
            if (frameState != null) {
                frameState.close();
                frameState = null;
            }
        }
    }

    /** Releases this renderer's private programs, framebuffers, and textures. */
    @Override
    public void close() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(() -> {
                if (drawing) end();
                closeGpu();
            });
            return;
        }
        if (drawing) end();
        closeGpu();
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static boolean isCompatibilityContext() {
        if (!GL.getCapabilities().OpenGL30) return false;
        if (!GL.getCapabilities().OpenGL32) return true;
        return (glGetInteger(GL_CONTEXT_PROFILE_MASK) & GL_CONTEXT_COMPATIBILITY_PROFILE_BIT) != 0;
    }

    private static boolean isStandardSceneBound(Framebuffer scene, int[] viewport) {
        if (scene == null || !scene.useDepth || scene.framebufferObject <= 0
                || scene.framebufferTextureWidth <= 0 || scene.framebufferTextureHeight <= 0
                || scene.func_242996_f() <= 0 || scene.depthBuffer <= 0
                || viewport[2] <= 0 || viewport[3] <= 0 || viewport[0] < 0 || viewport[1] < 0
                || viewport[0] + viewport[2] > scene.framebufferTextureWidth
                || viewport[1] + viewport[3] > scene.framebufferTextureHeight) {
            return false;
        }
        int target = scene.framebufferObject;
        return glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) == target
                && glGetInteger(GL_READ_FRAMEBUFFER_BINDING) == target;
    }

    // Retained for the small hidden-GL regression fixture; production keeps depth at native resolution.
    private void ensureResources(int width, int height) {
        ensureResources(width, height, width, height);
    }

    // The enclosing begin state guard covers initialization too; resizing never recompiles shaders.
    private void ensureResources(int width, int height, int nativeWidth, int nativeHeight) {
        if (snapshotProgram == 0 || reflectionProgram == 0 || compositeProgram == 0) {
            int snapshotVertex = 0, surfaceVertex = 0, compositeVertex = 0;
            try {
                snapshotVertex = compileShader(GL_VERTEX_SHADER, shaderSource("snapshot.vert"));
                surfaceVertex = compileShader(GL_VERTEX_SHADER, shaderSource("reflection.vert"));
                snapshotProgram = linkProgram(snapshotVertex, shaderSource("snapshot.frag"));
                reflectionProgram = linkProgram(surfaceVertex, shaderSource("reflection.frag"));
                compositeVertex = compileShader(GL_VERTEX_SHADER, shaderSource("composite.vert"));
                compositeProgram = linkProgram(compositeVertex, shaderSource("composite.frag"));
                snapshotUniforms = new SnapshotUniforms(snapshotProgram);
                reflectionUniforms = new ReflectionUniforms(reflectionProgram);
                compositeUniforms = new CompositeUniforms(compositeProgram);
                glUseProgram(snapshotProgram);
                glUniform1i(snapshotUniforms.sceneColor, 0);
                glUniform1i(snapshotUniforms.sceneDepth, 1);
                glUseProgram(reflectionProgram);
                glUniform1i(reflectionUniforms.color, 0);
                glUniform1i(reflectionUniforms.depth, 1);
                glUseProgram(compositeProgram);
                glUniform1i(compositeUniforms.reflection, 0);
            } finally {
                if (snapshotVertex != 0) glDeleteShader(snapshotVertex);
                if (surfaceVertex != 0) glDeleteShader(surfaceVertex);
                if (compositeVertex != 0) glDeleteShader(compositeVertex);
            }
        }
        if (captureWidth == width && captureHeight == height
                && depthWidth == nativeWidth && depthHeight == nativeHeight
                && colorTarget != 0 && depthTarget != 0 && reflectionTarget != 0) return;
        closeTargets();
        glActiveTexture(GL_TEXTURE0);
        // A caller's upload PBO must not turn a null texture-data pointer into an offset into that PBO.
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
        captureColor = createTexture(width, height, GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, GL_LINEAR);
        captureDepth = createTexture(nativeWidth, nativeHeight, GL_R32F, GL_RED, GL_FLOAT, GL_NEAREST);
        reflectionColor = createTexture(width, height, GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, GL_LINEAR);
        colorTarget = createTarget(captureColor, "wet color snapshot");
        depthTarget = createTarget(captureDepth, "wet depth snapshot");
        reflectionTarget = createTarget(reflectionColor, "wet reflection output");
        captureWidth = width;
        captureHeight = height;
        depthWidth = nativeWidth;
        depthHeight = nativeHeight;
    }

    private static int createTexture(int width, int height, int internal, int format, int type, int filter) {
        int texture = glGenTextures();
        try {
            glBindTexture(GL_TEXTURE_2D, texture);
            glTexImage2D(GL_TEXTURE_2D, 0, internal, width, height, 0, format, type, 0L);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            return texture;
        } catch (RuntimeException failure) {
            glDeleteTextures(texture);
            throw failure;
        }
    }

    private static int createTarget(int texture, String label) {
        int target = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, target);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
        glDrawBuffer(GL_COLOR_ATTACHMENT0);
        int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            glDeleteFramebuffers(target);
            throw new IllegalStateException(label + " framebuffer incomplete: 0x" + Integer.toHexString(status));
        }
        return target;
    }

    private static void drawFullscreenTriangle() {
        glBegin(GL_TRIANGLES);
        glTexCoord2f(0.0F, 0.0F);
        glVertex2f(-1.0F, -1.0F);
        glTexCoord2f(2.0F, 0.0F);
        glVertex2f(3.0F, -1.0F);
        glTexCoord2f(0.0F, 2.0F);
        glVertex2f(-1.0F, 3.0F);
        glEnd();
    }

    private void captureScene(Framebuffer scene, int[] viewport) {
        glDisable(GL_SCISSOR_TEST);
        glDisable(GL_STENCIL_TEST);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_BLEND);
        glDisable(GL_CULL_FACE);
        glDisable(GL_COLOR_LOGIC_OP);
        glDisable(GL_RASTERIZER_DISCARD);
        glDisable(GL_FRAMEBUFFER_SRGB);
        glDisable(GL11.GL_ALPHA_TEST);
        glDisable(GL_POLYGON_OFFSET_FILL);
        glDisable(GL_SAMPLE_ALPHA_TO_COVERAGE);
        glDisable(GL_SAMPLE_COVERAGE);
        if (GL.getCapabilities().OpenGL32 || GL.getCapabilities().GL_ARB_depth_clamp) glDisable(GL_DEPTH_CLAMP);
        for (int plane = 0; plane < 6; plane++) glDisable(GL11.GL_CLIP_PLANE0 + plane);
        glPolygonMode(GL_FRONT_AND_BACK, GL_FILL);
        glDepthMask(false);
        glColorMask(true, true, true, true);
        glViewport(0, 0, captureWidth, captureHeight);
        glUseProgram(snapshotProgram);
        glUniform4f(snapshotUniforms.sourceRect,
                (float) viewport[0] / scene.framebufferTextureWidth,
                (float) viewport[1] / scene.framebufferTextureHeight,
                (float) viewport[2] / scene.framebufferTextureWidth,
                (float) viewport[3] / scene.framebufferTextureHeight);
        glUniform2f(snapshotUniforms.colorFootprint,
                (float) viewport[2] / (captureWidth * scene.framebufferTextureWidth),
                (float) viewport[3] / (captureHeight * scene.framebufferTextureHeight));
        bindTextureUnit(0, scene.func_242996_f());
        bindTextureUnit(1, scene.depthBuffer);
        GL13.glClientActiveTexture(GL13.GL_TEXTURE0);

        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, colorTarget);
        glUniform1i(snapshotUniforms.depthOnly, 0);
        drawFullscreenTriangle();
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, depthTarget);
        glViewport(0, 0, depthWidth, depthHeight);
        glUniform1i(snapshotUniforms.depthOnly, 1);
        drawFullscreenTriangle();
    }

    private void configureSurface(float strength, float time, double cameraX, double cameraZ, float coverage,
                                  float[] projection, float[] inverseProjection) {
        configureSurface(strength, time, cameraX, cameraZ, coverage, projection, inverseProjection,
                DEFAULT_RAY_LENGTH);
    }

    private void configureSurface(float strength, float time, double cameraX, double cameraZ, float coverage,
                                  float[] projection, float[] inverseProjection, float maxRayLength) {
        glUseProgram(reflectionProgram);
        bindTextureUnit(0, captureColor);
        bindTextureUnit(1, captureDepth);
        glUniform2f(reflectionUniforms.captureSize, captureWidth, captureHeight);
        glUniform2f(reflectionUniforms.depthSize, depthWidth, depthHeight);
        glUniform1f(reflectionUniforms.maxRayLength, maxRayLength);
        glUniform4f(reflectionUniforms.viewport, 0, 0, captureWidth, captureHeight);
        glUniform2f(reflectionUniforms.cameraWorldXz, (float) (cameraX % 4096.0), (float) (cameraZ % 4096.0));
        glUniform1f(reflectionUniforms.coverage, clamp01(coverage));
        glUniform1f(reflectionUniforms.strength, clamp01(strength));
        glUniform1f(reflectionUniforms.time, time % 4096.0F);
        matrixBuffer.clear();
        matrixBuffer.put(projection).flip();
        glUniformMatrix4fv(reflectionUniforms.projection, false, matrixBuffer);
        matrixBuffer.clear();
        matrixBuffer.put(inverseProjection).flip();
        glUniformMatrix4fv(reflectionUniforms.inverseProjection, false, matrixBuffer);
        // The private color target has no depth attachment; the shader validates native scene depth.
        glDisable(GL_DEPTH_TEST);
        glDepthMask(false);
        glDisable(GL_CULL_FACE);
        glDisable(GL11.GL_ALPHA_TEST);
        glDisable(GL_BLEND);
        glColorMask(true, true, true, true);
    }

    private void compositeSurfaces() {
        if (vertexValues == 0) return;
        glBindFramebuffer(GL_READ_FRAMEBUFFER, sceneTarget);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, sceneTarget);
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        glUseProgram(compositeProgram);
        bindTextureUnit(0, reflectionColor);
        glUniform4f(compositeUniforms.viewport, viewport[0], viewport[1], viewport[2], viewport[3]);
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LEQUAL);
        glDepthMask(false);
        glEnable(GL_BLEND);
        glBlendEquationSeparate(GL_FUNC_ADD, GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
        glColorMask(true, true, true, false);
        glBegin(GL_QUADS);
        for (int i = 0; i + 2 < vertexValues; i += 3) {
            GL11.glVertex3d(vertices[i], vertices[i + 1], vertices[i + 2]);
        }
        glEnd();
    }

    private static void bindTextureUnit(int unit, int texture) {
        glActiveTexture(GL_TEXTURE0 + unit);
        if (hasSamplers()) glBindSampler(unit, 0);
        glBindTexture(GL_TEXTURE_2D, texture);
    }

    private static boolean hasSamplers() {
        return GL.getCapabilities().OpenGL33 || GL.getCapabilities().GL_ARB_sampler_objects;
    }

    private static final class SnapshotUniforms {
        final int sceneColor, sceneDepth, sourceRect, depthOnly, colorFootprint;
        SnapshotUniforms(int program) {
            sceneColor = glGetUniformLocation(program, "uSceneColor");
            sceneDepth = glGetUniformLocation(program, "uSceneDepth");
            sourceRect = glGetUniformLocation(program, "uSourceRect");
            depthOnly = glGetUniformLocation(program, "uDepthOnly");
            colorFootprint = glGetUniformLocation(program, "uColorFootprint");
        }
    }

    private static final class CompositeUniforms {
        final int reflection, viewport;
        CompositeUniforms(int program) {
            reflection = glGetUniformLocation(program, "uReflection");
            viewport = glGetUniformLocation(program, "uViewport");
        }
    }

    private static final class ReflectionUniforms {
        final int color, depth, captureSize, depthSize, maxRayLength, viewport, cameraWorldXz, coverage, strength, time;
        final int projection, inverseProjection;
        ReflectionUniforms(int program) {
            color = glGetUniformLocation(program, "uColorSnapshot");
            depth = glGetUniformLocation(program, "uDepthSnapshot");
            captureSize = glGetUniformLocation(program, "uCaptureSize");
            depthSize = glGetUniformLocation(program, "uDepthSize");
            maxRayLength = glGetUniformLocation(program, "uMaxRayLength");
            viewport = glGetUniformLocation(program, "uViewport");
            cameraWorldXz = glGetUniformLocation(program, "uCameraWorldXz");
            coverage = glGetUniformLocation(program, "uCoverage");
            strength = glGetUniformLocation(program, "uStrength");
            time = glGetUniformLocation(program, "uTime");
            projection = glGetUniformLocation(program, "uProjection");
            inverseProjection = glGetUniformLocation(program, "uInverseProjection");
        }
    }

    private float[] currentProjection() {
        matrixBuffer.clear();
        glGetFloatv(GL_PROJECTION_MATRIX, matrixBuffer);
        float[] values = new float[16];
        matrixBuffer.get(values);
        return values;
    }

    /** Column-major 4x4 inverse; null denotes a singular or non-finite input. */
    static float[] invert4x4(float[] matrix) {
        if (matrix == null || matrix.length != 16) return null;
        double[][] augmented = new double[4][8];
        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 4; column++) {
                float value = matrix[column * 4 + row];
                if (!Float.isFinite(value)) return null;
                augmented[row][column] = value;
            }
            augmented[row][row + 4] = 1.0;
        }
        for (int column = 0; column < 4; column++) {
            int pivot = column;
            for (int row = column + 1; row < 4; row++) {
                if (Math.abs(augmented[row][column]) > Math.abs(augmented[pivot][column])) pivot = row;
            }
            if (Math.abs(augmented[pivot][column]) < 1.0e-12) return null;
            double[] swap = augmented[pivot];
            augmented[pivot] = augmented[column];
            augmented[column] = swap;
            double divisor = augmented[column][column];
            for (int k = 0; k < 8; k++) augmented[column][k] /= divisor;
            for (int row = 0; row < 4; row++) {
                if (row == column) continue;
                double factor = augmented[row][column];
                for (int k = 0; k < 8; k++) augmented[row][k] -= factor * augmented[column][k];
            }
        }
        float[] inverse = new float[16];
        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 4; column++) {
                double value = augmented[row][column + 4];
                if (!Double.isFinite(value)) return null;
                inverse[column * 4 + row] = (float) value;
            }
        }
        return inverse;
    }

    private static int compileShader(int type, String source) {
        int shader = glCreateShader(type);
        try {
            glShaderSource(shader, source);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) {
                throw new IllegalStateException("Rain shader compile failed: " + glGetShaderInfoLog(shader));
            }
            return shader;
        } catch (RuntimeException failure) {
            glDeleteShader(shader);
            throw failure;
        }
    }

    private static int linkProgram(int vertex, String fragmentSource) {
        int fragment = compileShader(GL_FRAGMENT_SHADER, fragmentSource);
        int program = 0;
        try {
            program = glCreateProgram();
            glAttachShader(program, vertex);
            glAttachShader(program, fragment);
            glLinkProgram(program);
            if (glGetProgrami(program, GL_LINK_STATUS) == 0) {
                throw new IllegalStateException("Rain shader link failed: " + glGetProgramInfoLog(program));
            }
            return program;
        } catch (RuntimeException failure) {
            if (program != 0) glDeleteProgram(program);
            throw failure;
        } finally {
            glDeleteShader(fragment);
        }
    }

    /** Shader source accessor shared with the hidden-GLFW regression check. */
    static String shaderSource(String name) {
        try (var input = WetReflectionRenderer.class.getResourceAsStream(SHADER_ROOT + name)) {
            if (input == null) throw new IllegalStateException("Missing rain shader: " + name);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read rain shader " + name, failure);
        }
    }

    private void closeGpu() {
        if (drawing) return;
        if (snapshotProgram != 0) glDeleteProgram(snapshotProgram);
        if (reflectionProgram != 0) glDeleteProgram(reflectionProgram);
        if (compositeProgram != 0) glDeleteProgram(compositeProgram);
        snapshotProgram = reflectionProgram = compositeProgram = 0;
        snapshotUniforms = null;
        reflectionUniforms = null;
        compositeUniforms = null;
        closeTargets();
    }

    private void closeTargets() {
        if (colorTarget != 0) glDeleteFramebuffers(colorTarget);
        if (depthTarget != 0) glDeleteFramebuffers(depthTarget);
        if (reflectionTarget != 0) glDeleteFramebuffers(reflectionTarget);
        if (captureColor != 0) glDeleteTextures(captureColor);
        if (captureDepth != 0) glDeleteTextures(captureDepth);
        if (reflectionColor != 0) glDeleteTextures(reflectionColor);
        colorTarget = depthTarget = reflectionTarget = captureColor = captureDepth = reflectionColor = 0;
        captureWidth = captureHeight = depthWidth = depthHeight = 0;
    }

    /** Raw state guard: no cached RenderSystem setters are called, so MC's GL caches stay coherent. */
    private static final class RawState implements AutoCloseable {
        private final int drawFramebuffer = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        private final int readFramebuffer = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        private final int program = glGetInteger(GL_CURRENT_PROGRAM);
        private final int vertexArray = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        private final int arrayBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        private final int unpackBuffer = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        private final int activeTexture = glGetInteger(GL_ACTIVE_TEXTURE);
        private final int clientActiveTexture = glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE);
        // Legacy glPushAttrib does not reliably include these post-fixed-function enables.
        private final boolean rasterizerDiscard = glIsEnabled(GL_RASTERIZER_DISCARD);
        private final boolean framebufferSrgb = glIsEnabled(GL_FRAMEBUFFER_SRGB);
        private final boolean hasDepthClamp = GL.getCapabilities().OpenGL32 || GL.getCapabilities().GL_ARB_depth_clamp;
        private final boolean depthClamp = hasDepthClamp && glIsEnabled(GL_DEPTH_CLAMP);
        private final int[] textures = new int[3];
        private final int[] samplers = new int[3];
        private final boolean[] textureEnabled = new boolean[3];
        private boolean closed;

        private RawState() {
            for (int unit = 0; unit < textures.length; unit++) {
                glActiveTexture(GL_TEXTURE0 + unit);
                textures[unit] = glGetInteger(GL_TEXTURE_BINDING_2D);
                textureEnabled[unit] = glIsEnabled(GL_TEXTURE_2D);
                if (hasSamplers()) samplers[unit] = glGetInteger(GL_SAMPLER_BINDING);
            }
            glActiveTexture(activeTexture);
            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            glBindFramebuffer(GL_READ_FRAMEBUFFER, readFramebuffer);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            glUseProgram(program);
            glBindVertexArray(vertexArray);
            glBindBuffer(GL_ARRAY_BUFFER, arrayBuffer);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
            GL11.glPopAttrib();
            if (rasterizerDiscard) glEnable(GL_RASTERIZER_DISCARD); else glDisable(GL_RASTERIZER_DISCARD);
            if (framebufferSrgb) glEnable(GL_FRAMEBUFFER_SRGB); else glDisable(GL_FRAMEBUFFER_SRGB);
            if (hasDepthClamp) {
                if (depthClamp) glEnable(GL_DEPTH_CLAMP); else glDisable(GL_DEPTH_CLAMP);
            }
            for (int unit = 0; unit < textures.length; unit++) {
                glActiveTexture(GL_TEXTURE0 + unit);
                glBindTexture(GL_TEXTURE_2D, textures[unit]);
                if (textureEnabled[unit]) glEnable(GL_TEXTURE_2D); else glDisable(GL_TEXTURE_2D);
                if (hasSamplers()) glBindSampler(unit, samplers[unit]);
            }
            glActiveTexture(activeTexture);
            GL13.glClientActiveTexture(clientActiveTexture);
        }
    }
}
