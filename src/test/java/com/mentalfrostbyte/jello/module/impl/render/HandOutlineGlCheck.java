package com.mentalfrostbyte.jello.module.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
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

import static org.lwjgl.opengl.GL33C.*;

/** Standalone GPU regression: actual hand shaders and production state guard, no game or server. */
public final class HandOutlineGlCheck {
    private static final int WIDTH = 128, HEIGHT = 96, HALF_W = WIDTH / 2, HALF_H = HEIGHT / 2;
    private static int assertions;

    public static void main(String[] args) throws Exception {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0;
        try {
            check(GLFW.glfwInit(), "GLFW initialization");
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            window = GLFW.glfwCreateWindow(WIDTH, HEIGHT, "HandOutline regression", 0, 0);
            check(window != 0, "hidden compatibility context");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            check(GL.getCapabilities().OpenGL33, "OpenGL 3.3 test context");
            System.out.println("OpenGL: " + glGetString(GL_VERSION));
            RenderSystem.initRenderThread();
            runChecks();
            checkResourceLifecycle();
            check(glGetError() == GL_NO_ERROR, "no OpenGL errors");
            System.out.println("PASSED: " + assertions + " HandOutline GPU assertions");
        } finally {
            if (window != 0) GLFW.glfwDestroyWindow(window);
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void runChecks() throws Exception {
        // Reuse the production compiler, vertex shader, resource loader and program linker.
        Field vertexSource = HandOutlineRenderer.class.getDeclaredField("VERT");
        vertexSource.setAccessible(true);
        Method compile = HandOutlineRenderer.class.getDeclaredMethod("compile", int.class, String.class);
        Method link = HandOutlineRenderer.class.getDeclaredMethod("link", int.class, String.class);
        compile.setAccessible(true);
        link.setAccessible(true);
        int vertex = (int) compile.invoke(null, GL_VERTEX_SHADER, vertexSource.get(null));
        String[] shaders = {"mask", "expand", "smooth", "aurora", "trail", "blit", "lightning"};
        int[] programs = new int[shaders.length];
        int[] textures = new int[5], targets = new int[2];
        int vao = glGenVertexArrays();
        try {
            for (int i = 0; i < shaders.length; i++) {
                programs[i] = (int) link.invoke(null, vertex, shaders[i]);
                check(glGetProgrami(programs[i], GL_LINK_STATUS) != 0, shaders[i] + " production shader links");
            }
            textures[0] = texture(WIDTH, HEIGHT, false);
            textures[1] = texture(WIDTH, HEIGHT, true);
            textures[2] = texture(HALF_W, HALF_H, false);
            textures[3] = texture(HALF_W, HALF_H, false);
            textures[4] = texture(WIDTH, HEIGHT, true); // Unrelated world depth is deliberately occupied.
            targets[0] = target(textures[2]);
            targets[1] = target(textures[3]);
            glBindVertexArray(vao);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_BLEND);
            glDisable(GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            ByteBuffer color = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
            FloatBuffer depth = BufferUtils.createFloatBuffer(WIDTH * HEIGHT);
            FloatBuffer world = BufferUtils.createFloatBuffer(WIDTH * HEIGHT);
            for (int y = 0; y < HEIGHT; y++) {
                for (int x = 0; x < WIDTH; x++) {
                    // Alpha-only geometry emulates a translucent type with depth writes disabled.
                    color.putInt(x >= 8 && x < 24 && y >= 40 && y < 72 ? -1 : 0);
                    depth.put(x >= 72 && x < 112 && y >= 12 && y < 44 ? 0.5f : 1f);
                    world.put(0.25f);
                }
            }
            color.flip(); depth.flip(); world.flip();
            uploadColor(textures[0], color);
            uploadDepth(textures[1], depth);
            uploadDepth(textures[4], world);
            glActiveTexture(GL_TEXTURE2);
            glBindTexture(GL_TEXTURE_2D, textures[4]);
            drawMask(programs[0], textures[0], textures[1], targets[0]);
            ByteBuffer mask = pixels(targets[0]);
            check(alpha(mask, 8, 28) == 255, "alpha-only hand coverage survives");
            check(alpha(mask, 48, 14) == 255, "private depth-only hand coverage survives");
            check(alpha(mask, 30, 35) == 0, "world depth never enters hand mask");

            drawAurora(programs[3], textures[2], targets[1], 1f, false);
            ByteBuffer style = pixels(targets[1]);
            check(alpha(style, 48, 14) > 0, "existing aurora fill covers captured hand");
            check(alpha(style, 30, 35) == 0, "aurora stays outside unrelated world pixels");
            drawAurora(programs[3], textures[2], targets[1], 1f, true);
            check(alpha(pixels(targets[1]), 48, 14) == 0, "Outline only removes interior fill");
            drawAurora(programs[3], textures[2], targets[1], 0f, false);
            check(allZero(pixels(targets[1])), "zero opacity produces no aurora pixels");

            color.clear(); depth.clear();
            while (color.hasRemaining()) color.put((byte) 0);
            while (depth.hasRemaining()) depth.put(1f);
            color.flip(); depth.flip();
            uploadColor(textures[0], color);
            uploadDepth(textures[1], depth);
            drawMask(programs[0], textures[0], textures[1], targets[0]);
            check(allZero(pixels(targets[0])), "empty hand capture ignores fully occupied world depth");
            checkRawState(programs[5], vao, targets, textures);
        } finally {
            glUseProgram(0);
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glBindVertexArray(0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            for (int target : targets) if (target != 0) glDeleteFramebuffers(target);
            for (int texture : textures) if (texture != 0) glDeleteTextures(texture);
            for (int program : programs) if (program != 0) glDeleteProgram(program);
            glDeleteShader(vertex);
            glDeleteVertexArrays(vao);
        }
    }

    private static void checkRawState(int program, int vao, int[] targets, int[] textures) throws Exception {
        int buffer = glGenBuffers(), unpack = glGenBuffers(), otherVao = glGenVertexArrays();
        int[] samplers = {glGenSamplers(), glGenSamplers(), glGenSamplers()};
        try {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, targets[0]);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, targets[1]);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
            glUseProgram(program);
            glViewport(7, 9, 31, 23);
            glEnable(GL_SCISSOR_TEST);
            glScissor(3, 4, 15, 12);
            glEnable(GL_BLEND);
            glBlendEquationSeparate(GL_FUNC_REVERSE_SUBTRACT, GL_FUNC_SUBTRACT);
            glBlendFuncSeparate(GL_DST_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
            glDepthMask(true);
            glColorMask(false, true, false, true);
            for (int i = 0; i < 3; i++) {
                glActiveTexture(GL_TEXTURE0 + i);
                glBindTexture(GL_TEXTURE_2D, textures[i]);
                glBindSampler(i, samplers[i]);
            }
            glActiveTexture(GL_TEXTURE2);
            GL13.glClientActiveTexture(GL_TEXTURE1);
            Class<?> guardType = Class.forName(HandOutlineRenderer.class.getName() + "$RawState");
            Constructor<?> constructor = guardType.getDeclaredConstructor();
            constructor.setAccessible(true);
            try (AutoCloseable ignored = (AutoCloseable) constructor.newInstance()) {
                glBindFramebuffer(GL_FRAMEBUFFER, 0);
                glBindVertexArray(otherVao);
                glBindBuffer(GL_ARRAY_BUFFER, 0);
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
                glUseProgram(0);
                glViewport(0, 0, WIDTH, HEIGHT);
                glDisable(GL_SCISSOR_TEST);
                glDisable(GL_BLEND);
                glBlendEquation(GL_FUNC_ADD);
                glDepthMask(false);
                glColorMask(true, true, true, true);
                for (int i = 0; i < 3; i++) {
                    glActiveTexture(GL_TEXTURE0 + i);
                    glBindTexture(GL_TEXTURE_2D, 0);
                    glBindSampler(i, 0);
                }
                glActiveTexture(GL_TEXTURE0);
                GL13.glClientActiveTexture(GL_TEXTURE0);
            }
            check(glGetInteger(GL_READ_FRAMEBUFFER_BINDING) == targets[0], "read framebuffer restored independently");
            check(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) == targets[1], "draw framebuffer restored independently");
            check(glGetInteger(GL_CURRENT_PROGRAM) == program, "shader program restored");
            check(glGetInteger(GL_VERTEX_ARRAY_BINDING) == vao, "VAO restored");
            check(glGetInteger(GL_ARRAY_BUFFER_BINDING) == buffer, "array buffer restored");
            check(glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING) == unpack, "unpack PBO restored");
            check(glGetInteger(GL_ACTIVE_TEXTURE) == GL_TEXTURE2, "active texture restored");
            check(glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE) == GL_TEXTURE1, "client texture selector restored");
            int[] viewport = new int[4], writeMask = new int[4];
            glGetIntegerv(GL_VIEWPORT, viewport);
            glGetIntegerv(GL_COLOR_WRITEMASK, writeMask);
            check(Arrays.equals(viewport, new int[]{7, 9, 31, 23}), "viewport restored");
            check(Arrays.equals(writeMask, new int[]{0, 1, 0, 1}), "color write mask restored");
            check(glGetBoolean(GL_DEPTH_WRITEMASK), "depth write mask restored");
            check(glIsEnabled(GL_SCISSOR_TEST) && glIsEnabled(GL_BLEND), "scissor/blend enable state restored");
            check(glGetInteger(GL_BLEND_EQUATION_RGB) == GL_FUNC_REVERSE_SUBTRACT, "RGB blend equation restored");
            check(glGetInteger(GL_BLEND_EQUATION_ALPHA) == GL_FUNC_SUBTRACT, "alpha blend equation restored");
            for (int i = 0; i < 3; i++) {
                glActiveTexture(GL_TEXTURE0 + i);
                check(glGetInteger(GL_TEXTURE_BINDING_2D) == textures[i], "texture binding " + i + " restored");
                check(glGetInteger(GL_SAMPLER_BINDING) == samplers[i], "sampler " + i + " restored");
            }
        } finally {
            glDisable(GL_SCISSOR_TEST);
            glColorMask(true, true, true, true);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            for (int i = 0; i < 3; i++) glBindSampler(i, 0);
            glDeleteSamplers(samplers);
            glDeleteBuffers(buffer);
            glDeleteBuffers(unpack);
            glDeleteVertexArrays(otherVao);
        }
    }

    private static void checkResourceLifecycle() throws Exception {
        HandOutlineRenderer renderer = new HandOutlineRenderer();
        Method ensure = HandOutlineRenderer.class.getDeclaredMethod("ensureResources", int.class, int.class);
        ensure.setAccessible(true);
        try {
            ensure.invoke(renderer, WIDTH, HEIGHT);
            int firstTarget = intField(renderer, "captureTarget");
            check(glIsFramebuffer(firstTarget), "production capture target allocated");
            check(glIsTexture(intField(renderer, "captureDepth")), "production capture depth is privately allocated");
            ensure.invoke(renderer, WIDTH, HEIGHT);
            check(intField(renderer, "captureTarget") == firstTarget, "unchanged dimensions reuse GPU resources");
            ensure.invoke(renderer, WIDTH + 1, HEIGHT + 1);
            check(intField(renderer, "captureWidth") == WIDTH + 1 && intField(renderer, "captureHeight") == HEIGHT + 1,
                    "full capture follows odd framebuffer dimensions");
            check(intField(renderer, "w") == HALF_W + 1 && intField(renderer, "h") == HALF_H + 1,
                    "half-resolution effects round odd dimensions upward");
            int capture = intField(renderer, "captureTarget");
            int depth = intField(renderer, "captureDepth"), color = intField(renderer, "captureColor");
            Thread disable = new Thread(renderer::close, "hand-outline-disable-check");
            disable.start();
            disable.join();
            check(glIsFramebuffer(capture), "off-thread disable defers GL deletion");
            RenderSystem.replayQueue();
            check(!glIsFramebuffer(capture) && !glIsTexture(depth) && !glIsTexture(color),
                    "render-thread cleanup deletes both private attachments and capture target");
            check(intField(renderer, "captureWidth") == 0 && intField(renderer, "captureTarget") == 0,
                    "cleanup invalidates published resource dimensions");
            renderer.close();
            check(glGetError() == GL_NO_ERROR, "repeated resource cleanup is safe");
        } finally {
            renderer.close();
        }
    }

    private static int intField(HandOutlineRenderer renderer, String name) throws Exception {
        Field field = HandOutlineRenderer.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(renderer);
    }

    private static void drawMask(int program, int color, int depth, int target) {
        glUseProgram(program);
        glBindFramebuffer(GL_FRAMEBUFFER, target);
        glViewport(0, 0, HALF_W, HALF_H);
        glUniform1i(glGetUniformLocation(program, "Sampler0"), 0);
        glUniform1i(glGetUniformLocation(program, "DepthSampler"), 1);
        glUniform2f(glGetUniformLocation(program, "uCaptureSize"), WIDTH, HEIGHT);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, depth);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, color);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    private static void drawAurora(int program, int mask, int target, float opacity, boolean outlineOnly) {
        glUseProgram(program);
        glBindFramebuffer(GL_FRAMEBUFFER, target);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, mask);
        glUniform1i(glGetUniformLocation(program, "Sampler0"), 0);
        glUniform2f(glGetUniformLocation(program, "uMaskSize"), HALF_W, HALF_H);
        glUniform2f(glGetUniformLocation(program, "uOutSize"), WIDTH, HEIGHT);
        glUniform4f(glGetUniformLocation(program, "uColorPrimary"), 0.2f, 0.5f, 1f, opacity);
        glUniform4f(glGetUniformLocation(program, "uColorSecondary"), 0.5f, 0.2f, 1f, 0.35f);
        glUniform4f(glGetUniformLocation(program, "uMotion"), 1f, 1f, 2f, 1f);
        glUniform4f(glGetUniformLocation(program, "uOptions"), 1.25f, outlineOnly ? 1f : 0f, 0f, 0f);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    private static int texture(int width, int height, boolean depth) {
        int result = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, result);
        glTexImage2D(GL_TEXTURE_2D, 0, depth ? GL_DEPTH_COMPONENT24 : GL_RGBA8, width, height, 0,
                depth ? GL_DEPTH_COMPONENT : GL_RGBA, depth ? GL_FLOAT : GL_UNSIGNED_BYTE, 0L);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, depth ? GL_NEAREST : GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, depth ? GL_NEAREST : GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        return result;
    }

    private static int target(int texture) {
        int result = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, result);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE, "test target complete");
        return result;
    }

    private static void uploadColor(int texture, ByteBuffer pixels) {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH, HEIGHT, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
    }

    private static void uploadDepth(int texture, FloatBuffer pixels) {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH, HEIGHT, GL_DEPTH_COMPONENT, GL_FLOAT, pixels);
    }

    private static ByteBuffer pixels(int target) {
        glBindFramebuffer(GL_READ_FRAMEBUFFER, target);
        ByteBuffer result = BufferUtils.createByteBuffer(HALF_W * HALF_H * 4);
        glReadPixels(0, 0, HALF_W, HALF_H, GL_RGBA, GL_UNSIGNED_BYTE, result);
        return result;
    }

    private static int alpha(ByteBuffer pixels, int x, int y) {
        return pixels.get((y * HALF_W + x) * 4 + 3) & 255;
    }

    private static boolean allZero(ByteBuffer pixels) {
        for (int i = 0; i < pixels.capacity(); i++) if (pixels.get(i) != 0) return false;
        return true;
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
