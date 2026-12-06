package com.mentalfrostbyte.jello.module.impl.render.rain;

import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.Arrays;

import static org.lwjgl.opengl.GL33.*;

/** Hidden compatibility-context regression for the production capture and reflection shaders. */
public final class WetReflectionGlCheck {
    private static final int WIDTH = 128;
    private static final int HEIGHT = 96;
    private static int assertions;

    private WetReflectionGlCheck() {
    }

    public static void main(String[] args) throws Exception {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0;
        try {
            check(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            window = GLFW.glfwCreateWindow(WIDTH, HEIGHT, "Wet reflection regression", 0, 0);
            check(window != 0, "hidden compatibility context created");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            check(GL.getCapabilities().OpenGL33, "OpenGL 3.3 test context");
            check(GL11.glGetString(GL_VERSION) != null, "GL context is live");
            System.out.println("GPU: " + glGetString(GL_RENDERER) + " / " + glGetString(GL_VERSION));
            checkMathInverse();
            checkCaptureAndReflectionPixels();
            checkCompositePreservation();
            checkResourcesAndState();
            check(glGetError() == GL_NO_ERROR, "no OpenGL errors");
            System.out.println("PASSED: " + assertions + " wet reflection GPU assertions");
        } finally {
            if (window != 0) GLFW.glfwDestroyWindow(window);
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void checkMathInverse() {
        float[] identity = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        float[] inverse = WetReflectionRenderer.invert4x4(identity);
        check(inverse != null, "identity projection is invertible");
        for (int i = 0; i < 16; i++) check(Math.abs(inverse[i] - identity[i]) < 1.0e-6F, "identity inverse element " + i);
        check(WetReflectionRenderer.invert4x4(new float[16]) == null, "singular projection is rejected");
    }

    private static void checkCaptureAndReflectionPixels() {
        int sourceColor = 0, sourceDepth = 0, captureColor = 0, captureDepth = 0;
        int colorTarget = 0, depthTarget = 0, outputColor = 0, outputTarget = 0;
        int snapshotProgram = 0, reflectionProgram = 0;
        int snapshotVertex = 0, reflectionVertex = 0;
        try {
            snapshotVertex = compile(GL_VERTEX_SHADER, WetReflectionRenderer.shaderSource("snapshot.vert"));
            reflectionVertex = compile(GL_VERTEX_SHADER, WetReflectionRenderer.shaderSource("reflection.vert"));
            snapshotProgram = link(snapshotVertex, WetReflectionRenderer.shaderSource("snapshot.frag"));
            reflectionProgram = link(reflectionVertex, WetReflectionRenderer.shaderSource("reflection.frag"));
            check(glGetProgrami(snapshotProgram, GL_LINK_STATUS) != 0, "production snapshot shader links");
            check(glGetProgrami(reflectionProgram, GL_LINK_STATUS) != 0, "production SSR shader links");

            ByteBuffer scenePixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
            FloatBuffer sceneDepthPixels = BufferUtils.createFloatBuffer(WIDTH * HEIGHT);
            for (int y = 0; y < HEIGHT; y++) {
                for (int x = 0; x < WIDTH; x++) {
                    boolean object = x >= 44 && x <= 84 && y >= 48 && y <= 75;
                    boolean floor = y < HEIGHT / 2;
                    scenePixels.put((byte) (object ? 230 : floor ? 32 : 90));
                    scenePixels.put((byte) (object ? 24 : floor ? 40 : 124));
                    scenePixels.put((byte) (object ? 12 : floor ? 48 : 158));
                    scenePixels.put((byte) 255);
                    float floorDistance = 1.01F / Math.max(0.001F, 1.0F - (y + 0.5F) * 2.0F / HEIGHT);
                    sceneDepthPixels.put(object ? depthAt(6.0F) : floor ? depthAt(floorDistance) : 1.0F);
                }
            }
            scenePixels.flip();
            sceneDepthPixels.flip();
            sourceColor = texture(WIDTH, HEIGHT, GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, GL_NEAREST, scenePixels);
            sourceDepth = texture(WIDTH, HEIGHT, GL_DEPTH_COMPONENT32F, GL_DEPTH_COMPONENT, GL_FLOAT, GL_NEAREST, sceneDepthPixels);
            captureColor = texture(WIDTH, HEIGHT, GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, GL_LINEAR, null);
            captureDepth = texture(WIDTH, HEIGHT, GL_R32F, GL_RED, GL_FLOAT, GL_NEAREST, null);
            outputColor = texture(WIDTH, HEIGHT, GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, GL_NEAREST, null);
            colorTarget = target(captureColor);
            depthTarget = target(captureDepth);
            outputTarget = target(outputColor);

            glViewport(0, 0, WIDTH, HEIGHT);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_BLEND);
            glDisable(GL_CULL_FACE);
            glDisable(GL_SCISSOR_TEST);
            glDisable(GL_DITHER);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            captureScene(snapshotProgram, sourceColor, sourceDepth, colorTarget, depthTarget);
            FloatBuffer copiedDepth = BufferUtils.createFloatBuffer(1);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, depthTarget);
            glReadPixels(64, 54, 1, 1, GL_RED, GL_FLOAT, copiedDepth);
            check(Math.abs(copiedDepth.get(0) - depthAt(6.0F)) < 0.0001F, "snapshot pass copies scene depth into low-res texture");

            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadMatrixf(projection());
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            drawWetSurface(reflectionProgram, captureColor, captureDepth, outputTarget);
            ByteBuffer reflected = readImage(outputTarget);
            int signalOffset = strongestReflectionSignal(reflected, 0, 1);
            int signalX = signalOffset / 4 % WIDTH;
            int signalY = signalOffset / 4 / WIDTH;
            int red = reflected.get(signalOffset) & 255;
            int green = reflected.get(signalOffset + 1) & 255;
            check(red >= 5 && red > green * 1.5F,
                    "depth-validated ray retains the red object's SSR signal: " + red + "," + green);

            // Nonuniform wall distances deliberately fall between the old quadratic 16-step samples.
            // A crossing followed by refinement should retain the reflection at every distance.
            for (float wallDistance : new float[]{5.37F, 6.73F, 8.11F, 10.47F, 14.23F}) {
                for (int y = 48; y <= 75; y++) {
                    for (int x = 44; x <= 84; x++) sceneDepthPixels.put(y * WIDTH + x, depthAt(wallDistance));
                }
                glActiveTexture(GL_TEXTURE1);
                glBindTexture(GL_TEXTURE_2D, sourceDepth);
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH, HEIGHT, GL_DEPTH_COMPONENT, GL_FLOAT, sceneDepthPixels);
                captureScene(snapshotProgram, sourceColor, sourceDepth, colorTarget, depthTarget);
                drawWetSurface(reflectionProgram, captureColor, captureDepth, outputTarget);
                ByteBuffer crossing = readImage(outputTarget);
                int crossingOffset = strongestReflectionSignal(crossing, 0, 1);
                check((crossing.get(crossingOffset) & 255) >= 5
                                && (crossing.get(crossingOffset) & 255) > (crossing.get(crossingOffset + 1) & 255) + 3,
                        "crossing refinement retains an object-colored intersection at distance " + wallDistance);
            }
            for (int y = 48; y <= 75; y++) {
                for (int x = 44; x <= 84; x++) sceneDepthPixels.put(y * WIDTH + x, depthAt(6.0F));
            }
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, sourceDepth);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH, HEIGHT, GL_DEPTH_COMPONENT, GL_FLOAT, sceneDepthPixels);

            // Mutate only this frame's scene color: reflection must refresh without a cached previous frame.
            for (int y = 48; y <= 75; y++) {
                for (int x = 44; x <= 84; x++) {
                    int offset = (y * WIDTH + x) * 4;
                    scenePixels.put(offset, (byte) 12);
                    scenePixels.put(offset + 2, (byte) 230);
                }
            }
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, sourceColor);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH, HEIGHT, GL_RGBA, GL_UNSIGNED_BYTE, scenePixels);
            captureScene(snapshotProgram, sourceColor, sourceDepth, colorTarget, depthTarget);
            drawWetSurface(reflectionProgram, captureColor, captureDepth, outputTarget);
            ByteBuffer refreshed = readPixel(outputTarget, signalX, signalY);
            check((refreshed.get(2) & 255) >= 5
                            && (refreshed.get(2) & 255) > (refreshed.get(0) & 255) * 1.5F
                            && (refreshed.get(0) & 255) < red - 3,
                    "next capture changes the same reflected pixel from red to blue");

            // A much nearer silhouette is not an SSR hit even though its depth changes sign.
            for (int y = 48; y <= 75; y++) {
                for (int x = 44; x <= 84; x++) {
                    sceneDepthPixels.put(y * WIDTH + x, depthAt(0.45F));
                }
            }
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, sourceDepth);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH, HEIGHT, GL_DEPTH_COMPONENT, GL_FLOAT, sceneDepthPixels);
            captureScene(snapshotProgram, sourceColor, sourceDepth, colorTarget, depthTarget);
            drawWetSurface(reflectionProgram, captureColor, captureDepth, outputTarget);
            ByteBuffer occluded = readPixel(outputTarget, signalX, signalY);
            check((occluded.get(2) & 255) < (refreshed.get(2) & 255) - 2,
                    "foreground depth discontinuity rejects a penetrating reflection");

            // Remove only the reflected object. The visible floor still needs its real depth.
            FloatBuffer skyDepth = floorSceneDepth();
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, sourceDepth);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH, HEIGHT, GL_DEPTH_COMPONENT, GL_FLOAT, skyDepth);
            captureScene(snapshotProgram, sourceColor, sourceDepth, colorTarget, depthTarget);
            drawWetSurface(reflectionProgram, captureColor, captureDepth, outputTarget);
            ByteBuffer fallback = readPixel(outputTarget, signalX, signalY);
            int max = Math.max(fallback.get(0) & 255, Math.max(fallback.get(1) & 255, fallback.get(2) & 255));
            check(max >= 2 && max < 55 && (fallback.get(3) & 255) > 0,
                    "sky fallback stays visible and restrained over a depth-valid floor: " + max);
            checkWorldAnchoring(reflectionProgram, captureColor, captureDepth, outputTarget);
            checkSurfaceVisibility(reflectionProgram, captureColor, captureDepth, outputTarget);
        } finally {
            glUseProgram(0);
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            if (snapshotProgram != 0) glDeleteProgram(snapshotProgram);
            if (reflectionProgram != 0) glDeleteProgram(reflectionProgram);
            if (snapshotVertex != 0) glDeleteShader(snapshotVertex);
            if (reflectionVertex != 0) glDeleteShader(reflectionVertex);
            if (colorTarget != 0) glDeleteFramebuffers(colorTarget);
            if (depthTarget != 0) glDeleteFramebuffers(depthTarget);
            if (outputTarget != 0) glDeleteFramebuffers(outputTarget);
            if (sourceColor != 0) glDeleteTextures(sourceColor);
            if (sourceDepth != 0) glDeleteTextures(sourceDepth);
            if (captureColor != 0) glDeleteTextures(captureColor);
            if (captureDepth != 0) glDeleteTextures(captureDepth);
            if (outputColor != 0) glDeleteTextures(outputColor);
        }
    }

    private static void checkCompositePreservation() throws Exception {
        WetReflectionRenderer renderer = new WetReflectionRenderer();
        Method ensure = WetReflectionRenderer.class.getDeclaredMethod("ensureResources", int.class, int.class,
                int.class, int.class);
        Method composite = WetReflectionRenderer.class.getDeclaredMethod("compositeSurfaces");
        Method close = WetReflectionRenderer.class.getDeclaredMethod("closeGpu");
        ensure.setAccessible(true);
        composite.setAccessible(true);
        close.setAccessible(true);
        int sceneColor = 0, sceneDepth = 0, sceneTarget = 0;
        try {
            glActiveTexture(GL_TEXTURE0);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            ensure.invoke(renderer, WIDTH / 2, HEIGHT / 2, WIDTH, HEIGHT);
            ByteBuffer reflection = BufferUtils.createByteBuffer(WIDTH / 2 * (HEIGHT / 2) * 4);
            for (int i = 0; i < WIDTH / 2 * (HEIGHT / 2); i++) {
                reflection.put((byte) 16).put((byte) 8).put((byte) 4).put((byte) 64);
            }
            reflection.flip();
            glBindTexture(GL_TEXTURE_2D, privateInt(renderer, "reflectionColor"));
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH / 2, HEIGHT / 2,
                    GL_RGBA, GL_UNSIGNED_BYTE, reflection);

            ByteBuffer original = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
            for (int y = 0; y < HEIGHT; y++) {
                for (int x = 0; x < WIDTH; x++) {
                    boolean light = ((x + y) & 1) == 0;
                    original.put((byte) (light ? 225 : 18));
                    original.put((byte) (light ? 180 : 66));
                    original.put((byte) (light ? 22 : 210));
                    original.put((byte) (light ? 173 : 61));
                }
            }
            original.flip();
            sceneColor = texture(WIDTH, HEIGHT, GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, GL_NEAREST, original);
            sceneDepth = texture(WIDTH, HEIGHT, GL_DEPTH_COMPONENT32F, GL_DEPTH_COMPONENT, GL_FLOAT,
                    GL_NEAREST, floorSceneDepth());
            sceneTarget = target(sceneColor);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, sceneDepth, 0);
            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE,
                    "composite fixture has native scene color and depth attachments");
            ByteBuffer before = readImage(sceneTarget);
            FloatBuffer depthBefore = readDepthImage(sceneTarget);

            Field targetField = WetReflectionRenderer.class.getDeclaredField("sceneTarget");
            targetField.setAccessible(true);
            targetField.setInt(renderer, sceneTarget);
            Field viewportField = WetReflectionRenderer.class.getDeclaredField("viewport");
            viewportField.setAccessible(true);
            int[] viewport = (int[]) viewportField.get(renderer);
            viewport[0] = 0;
            viewport[1] = 0;
            viewport[2] = WIDTH;
            viewport[3] = HEIGHT;
            Field verticesField = WetReflectionRenderer.class.getDeclaredField("vertices");
            verticesField.setAccessible(true);
            verticesField.set(renderer, new double[]{-8, -1, -1.1, -8, -1, -16,
                    8, -1, -16, 8, -1, -1.1});
            Field valuesField = WetReflectionRenderer.class.getDeclaredField("vertexValues");
            valuesField.setAccessible(true);
            valuesField.setInt(renderer, 12);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadMatrixf(projection());
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            glDisable(GL_CULL_FACE);
            glDisable(GL_SCISSOR_TEST);
            glDisable(GL_STENCIL_TEST);
            glDisable(GL_DITHER);
            glDisable(GL_FRAMEBUFFER_SRGB);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            composite.invoke(renderer);

            ByteBuffer after = readImage(sceneTarget);
            FloatBuffer depthAfter = readDepthImage(sceneTarget);
            boolean alphaPreserved = true, depthPreserved = true, outsidePreserved = true, blendCorrect = true;
            int changedPixels = 0;
            int[] reflectedRgb = {16, 8, 4};
            for (int y = 0; y < HEIGHT; y++) {
                for (int x = 0; x < WIDTH; x++) {
                    int pixel = y * WIDTH + x;
                    int offset = pixel * 4;
                    alphaPreserved &= before.get(offset + 3) == after.get(offset + 3);
                    depthPreserved &= Float.floatToIntBits(depthBefore.get(pixel))
                            == Float.floatToIntBits(depthAfter.get(pixel));
                    if (insideWetQuad(x, y, 0.02F)) {
                        for (int channel = 0; channel < 3; channel++) {
                            int oldValue = before.get(offset + channel) & 255;
                            int actual = after.get(offset + channel) & 255;
                            int expected = Math.round(reflectedRgb[channel] + oldValue * (1.0F - 64.0F / 255.0F));
                            blendCorrect &= Math.abs(actual - expected) <= 2;
                            if (channel == 0 && actual != oldValue) changedPixels++;
                        }
                    } else if (!insideWetQuad(x, y, -0.02F)) {
                        for (int channel = 0; channel < 4; channel++) {
                            outsidePreserved &= before.get(offset + channel) == after.get(offset + channel);
                        }
                    }
                }
            }
            check(changedPixels > 1000 && blendCorrect,
                    "production composite overlays half-resolution premultiplied reflection while preserving native checkerboard detail");
            check(alphaPreserved, "production composite preserves every scene alpha byte");
            check(depthPreserved, "production composite leaves every native scene depth value unchanged");
            check(outsidePreserved, "production composite leaves all pixels outside the exact wet geometry unchanged");
        } finally {
            glUseProgram(0);
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glDepthMask(true);
            glColorMask(true, true, true, true);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_BLEND);
            close.invoke(renderer);
            if (sceneTarget != 0) glDeleteFramebuffers(sceneTarget);
            if (sceneColor != 0) glDeleteTextures(sceneColor);
            if (sceneDepth != 0) glDeleteTextures(sceneDepth);
        }
    }

    private static void checkResourcesAndState() throws Exception {
        WetReflectionRenderer renderer = new WetReflectionRenderer();
        Method ensure = WetReflectionRenderer.class.getDeclaredMethod("ensureResources", int.class, int.class);
        Method configure = WetReflectionRenderer.class.getDeclaredMethod("configureSurface", float.class, float.class,
                double.class, double.class, float.class, float[].class, float[].class);
        Method close = WetReflectionRenderer.class.getDeclaredMethod("closeGpu");
        ensure.setAccessible(true);
        configure.setAccessible(true);
        close.setAccessible(true);
        Class<?> guardType = Class.forName(WetReflectionRenderer.class.getName() + "$RawState");
        Constructor<?> guardConstructor = guardType.getDeclaredConstructor();
        guardConstructor.setAccessible(true);
        int sentinelTexture = texture(2, 2, GL_RGBA8, GL_RGBA, GL_UNSIGNED_BYTE, GL_NEAREST, null);
        int sentinelFramebuffer = target(sentinelTexture);
        int sentinelUnpack = glGenBuffers();
        int sentinelSampler = glGenSamplers();
        int changedVao = glGenVertexArrays();
        int changedBuffer = glGenBuffers();
        try {
            glBindFramebuffer(GL_FRAMEBUFFER, sentinelFramebuffer);
            glViewport(7, 9, 61, 53);
            glScissor(3, 4, 22, 23);
            glEnable(GL_SCISSOR_TEST);
            glEnable(GL_STENCIL_TEST);
            glEnable(GL_COLOR_LOGIC_OP);
            glEnable(GL_RASTERIZER_DISCARD);
            glEnable(GL_FRAMEBUFFER_SRGB);
            glDisable(GL_DEPTH_TEST);
            glDepthFunc(GL_GREATER);
            glDepthMask(true);
            glColorMask(true, false, false, true);
            glPolygonMode(GL_FRONT_AND_BACK, GL_LINE);
            glBlendEquationSeparate(GL_FUNC_REVERSE_SUBTRACT, GL_FUNC_ADD);
            glBlendFuncSeparate(GL_ONE, GL_ZERO, GL_DST_ALPHA, GL_ONE_MINUS_DST_ALPHA);
            glUseProgram(0);
            glBindVertexArray(0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, sentinelUnpack);
            glBufferData(GL_PIXEL_UNPACK_BUFFER, 64, GL_STATIC_DRAW);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, sentinelTexture);
            glBindSampler(0, sentinelSampler);
            glActiveTexture(GL_TEXTURE3);
            GL13.glClientActiveTexture(GL_TEXTURE1);
            GL11.glColor4f(0.3F, 0.4F, 0.5F, 0.6F);
            try (AutoCloseable ignored = (AutoCloseable) guardConstructor.newInstance()) {
                ensure.invoke(renderer, 64, 36);
                int firstProgram = privateInt(renderer, "reflectionProgram");
                int firstSnapshot = privateInt(renderer, "snapshotProgram");
                int firstColor = privateInt(renderer, "captureColor");
                check(firstProgram != 0 && firstSnapshot != 0, "renderer initializes the production GPU programs");
                check(glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING) == 0,
                        "texture allocation safely unbinds a caller's upload PBO");
                ensure.invoke(renderer, 64, 36);
                check(privateInt(renderer, "captureColor") == firstColor,
                        "same-size frames reuse their capture texture without GPU allocation");
                ensure.invoke(renderer, 48, 27);
                check(privateInt(renderer, "reflectionProgram") == firstProgram
                        && privateInt(renderer, "snapshotProgram") == firstSnapshot,
                        "capture resize retains linked programs and cached uniform locations");
                check(privateInt(renderer, "captureWidth") == 48 && privateInt(renderer, "captureHeight") == 27,
                        "capture targets resize to the requested bounded resolution");
                configure.invoke(renderer, 0.7F, 1.0F, 100.0, 200.0, 0.68F,
                        projection(), WetReflectionRenderer.invert4x4(projection()));
                check(!glGetBoolean(GL_DEPTH_WRITEMASK),
                        "surface configuration never writes depth; occlusion is validated inside the shader");
                glDisable(GL_SCISSOR_TEST);
                glDisable(GL_STENCIL_TEST);
                glDisable(GL_COLOR_LOGIC_OP);
                glDisable(GL_RASTERIZER_DISCARD);
                glDisable(GL_FRAMEBUFFER_SRGB);
                glBindFramebuffer(GL_FRAMEBUFFER, 0);
                glViewport(0, 0, 48, 27);
                glBindVertexArray(changedVao);
                glBindBuffer(GL_ARRAY_BUFFER, changedBuffer);
                GL11.glColor4f(1, 1, 1, 1);
            }
            int[] viewport = new int[4];
            glGetIntegerv(GL_VIEWPORT, viewport);
            check(Arrays.equals(viewport, new int[]{7, 9, 61, 53}), "raw guard restores the caller viewport");
            check(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) == sentinelFramebuffer
                    && glGetInteger(GL_READ_FRAMEBUFFER_BINDING) == sentinelFramebuffer,
                    "raw guard restores read and draw framebuffers");
            check(glGetInteger(GL_CURRENT_PROGRAM) == 0 && glGetInteger(GL_VERTEX_ARRAY_BINDING) == 0
                    && glGetInteger(GL_ARRAY_BUFFER_BINDING) == 0
                    && glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING) == sentinelUnpack,
                    "raw guard restores program, VAO, vertex buffer and upload PBO");
            check(glGetInteger(GL_ACTIVE_TEXTURE) == GL_TEXTURE3
                    && glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE) == GL_TEXTURE1,
                    "raw guard restores server and client active texture units");
            glActiveTexture(GL_TEXTURE0);
            check(glGetInteger(GL_TEXTURE_BINDING_2D) == sentinelTexture
                    && glGetInteger(GL_SAMPLER_BINDING) == sentinelSampler,
                    "raw guard restores texture and sampler bindings");
            check(!glIsEnabled(GL_DEPTH_TEST) && glGetBoolean(GL_DEPTH_WRITEMASK)
                    && glGetInteger(GL_DEPTH_FUNC) == GL_GREATER, "raw guard restores depth state");
            check(glIsEnabled(GL_SCISSOR_TEST) && glIsEnabled(GL_STENCIL_TEST)
                    && glIsEnabled(GL_COLOR_LOGIC_OP) && glIsEnabled(GL_RASTERIZER_DISCARD)
                    && glIsEnabled(GL_FRAMEBUFFER_SRGB), "raw guard restores all altered enable flags");
            check(glGetInteger(GL_BLEND_EQUATION_RGB) == GL_FUNC_REVERSE_SUBTRACT
                    && glGetInteger(GL_BLEND_SRC_ALPHA) == GL_DST_ALPHA
                    && glGetInteger(GL_BLEND_DST_ALPHA) == GL_ONE_MINUS_DST_ALPHA,
                    "raw guard restores separate blend equations and alpha factors");
            FloatBuffer currentColor = BufferUtils.createFloatBuffer(4);
            glGetFloatv(GL_CURRENT_COLOR, currentColor);
            check(Math.abs(currentColor.get(0) - 0.3F) < 0.001F && Math.abs(currentColor.get(3) - 0.6F) < 0.001F,
                    "raw guard restores immediate-mode vertex color");
        } finally {
            glUseProgram(0);
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glBindVertexArray(0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            glBindSampler(0, 0);
            glDisable(GL_RASTERIZER_DISCARD);
            glDisable(GL_SCISSOR_TEST);
            glDisable(GL_STENCIL_TEST);
            glDisable(GL_COLOR_LOGIC_OP);
            glDisable(GL_FRAMEBUFFER_SRGB);
            glPolygonMode(GL_FRONT_AND_BACK, GL_FILL);
            glColorMask(true, true, true, true);
            close.invoke(renderer);
            glDeleteTextures(sentinelTexture);
            glDeleteFramebuffers(sentinelFramebuffer);
            glDeleteBuffers(sentinelUnpack);
            glDeleteSamplers(sentinelSampler);
            glDeleteBuffers(changedBuffer);
            glDeleteVertexArrays(changedVao);
        }
    }

    private static int privateInt(Object object, String name) throws Exception {
        Field field = WetReflectionRenderer.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(object);
    }

    private static float depthAt(float distance) {
        return 80.0F / 79.9F - 8.0F / (79.9F * distance);
    }

    private static float[] projection() {
        return new float[]{(float) HEIGHT / WIDTH, 0, 0, 0, 0, 1, 0, 0,
                0, 0, -80.1F / 79.9F, -1, 0, 0, -16.0F / 79.9F, 0};
    }

    private static int compile(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) {
            throw new AssertionError("Production shader compile failed: " + glGetShaderInfoLog(shader));
        }
        return shader;
    }

    private static int link(int vertex, String fragmentSource) {
        int fragment = compile(GL_FRAGMENT_SHADER, fragmentSource);
        int program = glCreateProgram();
        glAttachShader(program, vertex);
        glAttachShader(program, fragment);
        glLinkProgram(program);
        glDeleteShader(fragment);
        if (glGetProgrami(program, GL_LINK_STATUS) == 0) {
            throw new AssertionError("Production shader link failed: " + glGetProgramInfoLog(program));
        }
        return program;
    }

    private static int texture(int width, int height, int internal, int format, int type, int filter, Object data) {
        int texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        if (data instanceof ByteBuffer bytes) {
            glTexImage2D(GL_TEXTURE_2D, 0, internal, width, height, 0, format, type, bytes);
        } else if (data instanceof FloatBuffer floats) {
            glTexImage2D(GL_TEXTURE_2D, 0, internal, width, height, 0, format, type, floats);
        } else {
            glTexImage2D(GL_TEXTURE_2D, 0, internal, width, height, 0, format, type, 0L);
        }
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        if (internal == GL_DEPTH_COMPONENT32F) glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_NONE);
        return texture;
    }

    private static int target(int texture) {
        int fbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
        glDrawBuffer(GL_COLOR_ATTACHMENT0);
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE, "test framebuffer complete");
        return fbo;
    }

    private static void captureScene(int program, int sourceColor, int sourceDepth, int colorTarget, int depthTarget) {
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program, "uSceneColor"), 0);
        glUniform1i(glGetUniformLocation(program, "uSceneDepth"), 1);
        glUniform4f(glGetUniformLocation(program, "uSourceRect"), 0, 0, 1, 1);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, sourceColor);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, sourceDepth);
        drawCapturePass(program, colorTarget, 0);
        drawCapturePass(program, depthTarget, 1);
        glActiveTexture(GL_TEXTURE0);
    }

    private static void drawCapturePass(int program, int target, int depthOnly) {
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, target);
        glUniform1i(glGetUniformLocation(program, "uDepthOnly"), depthOnly);
        glBegin(GL_TRIANGLES);
        glTexCoord2f(0, 0); glVertex2f(-1, -1);
        glTexCoord2f(2, 0); glVertex2f(3, -1);
        glTexCoord2f(0, 2); glVertex2f(-1, 3);
        glEnd();
    }

    private static void drawWetSurface(int program, int colorSnapshot, int depthSnapshot, int outputTarget) {
        drawWetSurface(program, colorSnapshot, depthSnapshot, outputTarget, 0, 0, 1.0F, false, true);
    }

    private static void drawWetSurface(int program, int colorSnapshot, int depthSnapshot, int outputTarget,
                                       float cameraX, float relativeShift, float coverage, boolean split, boolean blend) {
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glTranslatef(-relativeShift, 0, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, outputTarget);
        glViewport(0, 0, WIDTH, HEIGHT);
        glClearColor(0, 0, 0, 0);
        glClear(GL_COLOR_BUFFER_BIT);
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program, "uColorSnapshot"), 0);
        glUniform1i(glGetUniformLocation(program, "uDepthSnapshot"), 1);
        glUniform2f(glGetUniformLocation(program, "uCaptureSize"), WIDTH, HEIGHT);
        glUniform2f(glGetUniformLocation(program, "uDepthSize"), WIDTH, HEIGHT);
        glUniform1f(glGetUniformLocation(program, "uMaxRayLength"), 64.0F);
        glUniform1f(glGetUniformLocation(program, "uStrength"), 1.0F);
        glUniform1f(glGetUniformLocation(program, "uTime"), 0.0F);
        glUniform1f(glGetUniformLocation(program, "uCoverage"), coverage);
        glUniform2f(glGetUniformLocation(program, "uCameraWorldXz"), cameraX, 0.0F);
        glUniform4f(glGetUniformLocation(program, "uViewport"), 0, 0, WIDTH, HEIGHT);
        FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
        matrix.put(projection()).flip();
        glUniformMatrix4fv(glGetUniformLocation(program, "uProjection"), false, matrix);
        matrix.clear();
        matrix.put(WetReflectionRenderer.invert4x4(projection())).flip();
        glUniformMatrix4fv(glGetUniformLocation(program, "uInverseProjection"), false, matrix);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, colorSnapshot);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, depthSnapshot);
        glDisable(GL_DEPTH_TEST);
        if (blend) glEnable(GL_BLEND); else glDisable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glNormal3f(0, 1, 0);
        glBegin(GL_QUADS);
        if (split) {
            wetQuad(-8.0F + relativeShift, relativeShift);
            wetQuad(relativeShift, 8.0F + relativeShift);
        } else {
            wetQuad(-8.0F + relativeShift, 8.0F + relativeShift);
        }
        glEnd();
    }

    private static void wetQuad(float left, float right) {
        wetQuad(left, right, -1.0F);
    }

    private static void wetQuad(float left, float right, float y) {
        GL11.glVertex3f(left, y, -1.1F);
        GL11.glVertex3f(left, y, -16.0F);
        GL11.glVertex3f(right, y, -16.0F);
        GL11.glVertex3f(right, y, -1.1F);
    }

    private static void checkWorldAnchoring(int program, int color, int depth, int output) {
        float defaultCoverage = 0.35F;
        drawWetSurface(program, color, depth, output, 0, 0, defaultCoverage, false, false);
        ByteBuffer reference = readImage(output);
        int dryPixels = 0, wetPixels = 0, coveredPixels = 0, maxAlpha = 0;
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                // Analytically intersect the pixel ray with the finite quad. Empty pixels outside
                // its footprint must never count as evidence of dry gaps in the puddle mask.
                if (!insideWetQuad(x, y, 0.10F)) continue;
                int alpha = reference.get((y * WIDTH + x) * 4 + 3) & 255;
                coveredPixels++;
                if (alpha == 0) dryPixels++; else wetPixels++;
                maxAlpha = Math.max(maxAlpha, alpha);
            }
        }
        check(coveredPixels > 1000 && dryPixels > coveredPixels / 5 && wetPixels > 10,
                "default puddle coverage leaves real dry gaps inside the wet quad: "
                        + dryPixels + " dry / " + wetPixels + " wet");
        check(maxAlpha > 4 && maxAlpha < 150,
                "default puddle coverage stays translucent rather than replacing the ground: " + maxAlpha);
        drawWetSurface(program, color, depth, output, -8, 8, defaultCoverage, false, false);
        check(maxChannelDifference(reference, readImage(output), 3) <= 2,
                "camera-relative vertex shift plus absolute camera offset preserves world puddle positions");
        drawWetSurface(program, color, depth, output, 4096, 0, defaultCoverage, false, false);
        check(maxChannelDifference(reference, readImage(output), 3) <= 2,
                "world-origin wrapping preserves the procedural mask at 4096-block boundaries");
        drawWetSurface(program, color, depth, output, 0, 0, defaultCoverage, true, false);
        check(maxChannelDifference(reference, readImage(output), 3) <= 2,
                "adjacent caller quads share a seamless world-space puddle mask");
        drawWetSurface(program, color, depth, output, 0, 0, 0, false, false);
        check(isEmpty(readImage(output)), "zero puddle coverage emits neither color nor alpha");
    }

    private static void checkSurfaceVisibility(int program, int color, int depth, int output) {
        drawWetSurface(program, color, depth, output, 0, 0, 1.0F, false, false);
        ByteBuffer visible = readImage(output);
        check(!isEmpty(visible), "visible depth-matched surface produces the reference reflection");
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, output);
        glBegin(GL_QUADS);
        wetQuad(-8, 8, -1.5F);
        glEnd();
        check(maxImageDifference(visible, readImage(output)) <= 1,
                "a later hidden lower layer cannot overwrite a visible surface's reflection");
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, output);
        glBegin(GL_QUADS);
        wetQuad(-8, 8, -0.5F);
        glEnd();
        check(maxImageDifference(visible, readImage(output)) <= 1,
                "a later unmatched upper layer is rejected on the opposite side of the depth plane");

        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, output);
        glClear(GL_COLOR_BUFFER_BIT);
        GL11.glNormal3f(0, -1, 0);
        glBegin(GL_QUADS);
        wetQuad(-8, 8);
        glEnd();
        check(isEmpty(readImage(output)), "back-facing wet geometry emits no reflection despite matching scene depth");
        GL11.glNormal3f(0, 1, 0);

        FloatBuffer sky = BufferUtils.createFloatBuffer(WIDTH * HEIGHT);
        while (sky.hasRemaining()) sky.put(1.0F);
        sky.flip();
        int skyTexture = texture(WIDTH, HEIGHT, GL_R32F, GL_RED, GL_FLOAT, GL_NEAREST, sky);
        try {
            drawWetSurface(program, color, skyTexture, output, 0, 0, 1.0F, false, false);
            check(isEmpty(readImage(output)), "a wet quad over sky depth cannot create a floating reflection");
        } finally {
            glDeleteTextures(skyTexture);
        }
    }

    private static boolean insideWetQuad(int x, int y, float inset) {
        float ndcY = (y + 0.5F) * 2.0F / HEIGHT - 1.0F;
        if (ndcY >= 0) return false;
        float distance = -1.0F / ndcY;
        float viewX = ((x + 0.5F) * 2.0F / WIDTH - 1.0F) * distance / ((float) HEIGHT / WIDTH);
        return distance > 1.1F + inset && distance < 16.0F - inset && Math.abs(viewX) < 8.0F - inset;
    }

    private static FloatBuffer floorSceneDepth() {
        FloatBuffer depths = BufferUtils.createFloatBuffer(WIDTH * HEIGHT);
        for (int y = 0; y < HEIGHT; y++) {
            float distance = 1.01F / Math.max(0.001F, 1.0F - (y + 0.5F) * 2.0F / HEIGHT);
            for (int x = 0; x < WIDTH; x++) depths.put(y < HEIGHT / 2 ? depthAt(distance) : 1.0F);
        }
        return depths.flip();
    }

    private static int strongestReflectionSignal(ByteBuffer image, int channel, int otherChannel) {
        int bestOffset = 0, bestSignal = Integer.MIN_VALUE;
        for (int y = 12; y <= 31; y++) {
            for (int x = 48; x <= 80; x++) {
                if (!insideWetQuad(x, y, 0.10F)) continue;
                int offset = (y * WIDTH + x) * 4;
                int signal = (image.get(offset + channel) & 255) - (image.get(offset + otherChannel) & 255);
                if (signal > bestSignal) {
                    bestSignal = signal;
                    bestOffset = offset;
                }
            }
        }
        return bestOffset;
    }

    private static boolean isEmpty(ByteBuffer image) {
        for (int i = 0; i < image.capacity(); i++) if (image.get(i) != 0) return false;
        return true;
    }

    private static int maxImageDifference(ByteBuffer left, ByteBuffer right) {
        int maximum = 0;
        for (int channel = 0; channel < 4; channel++) maximum = Math.max(maximum, maxChannelDifference(left, right, channel));
        return maximum;
    }

    private static int maxChannelDifference(ByteBuffer left, ByteBuffer right, int channel) {
        int difference = 0;
        for (int i = channel; i < left.capacity(); i += 4) {
            difference = Math.max(difference, Math.abs((left.get(i) & 255) - (right.get(i) & 255)));
        }
        return difference;
    }

    private static ByteBuffer readImage(int target) {
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, target);
        glReadPixels(0, 0, WIDTH, HEIGHT, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        return pixels;
    }

    private static FloatBuffer readDepthImage(int target) {
        FloatBuffer pixels = BufferUtils.createFloatBuffer(WIDTH * HEIGHT);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, target);
        glReadPixels(0, 0, WIDTH, HEIGHT, GL_DEPTH_COMPONENT, GL_FLOAT, pixels);
        return pixels;
    }

    private static ByteBuffer readPixel(int target, int x, int y) {
        ByteBuffer pixel = BufferUtils.createByteBuffer(4);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, target);
        glReadPixels(x, y, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
        return pixel;
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
