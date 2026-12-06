package com.mentalfrostbyte.jello.util.game.render;

import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;

/** Renders the production shader in a hidden GLFW window, without starting Minecraft. */
public final class HudBlurGlCheck {
    private static final int WIDTH = 128;
    private static final int HEIGHT = 96;
    private static final int RADIUS = 35;
    private static int assertions;
    private static final FloatBuffer QUAD = BufferUtils.createFloatBuffer(8)
            .put(new float[]{0, 0, WIDTH, 0, WIDTH, HEIGHT, 0, HEIGHT}).flip();

    public static void main(String[] args) throws IOException {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        if (!GLFW.glfwInit()) {
            throw new IllegalStateException("GLFW initialization failed");
        }
        long window = 0;
        try {
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            window = GLFW.glfwCreateWindow(WIDTH, HEIGHT, "HUD blur regression", 0, 0);
            check(window != 0, "hidden OpenGL window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            check(GL.getCapabilities().OpenGL30, "framebuffer support");
            System.out.println("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            runRenderingChecks();
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "no OpenGL errors");
            System.out.println("PASSED: " + assertions + " HUD blur GPU assertions");
        } finally {
            if (window != 0) {
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void runRenderingChecks() throws IOException {
        int vertex = compile(GL20.GL_VERTEX_SHADER, resource("sobel.vsh"));
        int fragment = compile(GL20.GL_FRAGMENT_SHADER, resource("jello_blur.fsh"));
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vertex);
        GL20.glAttachShader(program, fragment);
        GL20.glBindAttribLocation(program, 0, "Position");
        GL20.glLinkProgram(program);
        check(GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) != 0, GL20.glGetProgramInfoLog(program));
        GL20.glUseProgram(program);
        FloatBuffer projection = BufferUtils.createFloatBuffer(16).put(new float[]{
                2.0F / WIDTH, 0, 0, 0, 0, 2.0F / HEIGHT, 0, 0,
                0, 0, 1, 0, -1, -1, 0, 1}).flip();
        GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(program, "ProjMat"), false, projection);
        GL20.glUniform2f(GL20.glGetUniformLocation(program, "InSize"), WIDTH, HEIGHT);
        GL20.glUniform2f(GL20.glGetUniformLocation(program, "OutSize"), WIDTH, HEIGHT);
        GL20.glUniform1f(GL20.glGetUniformLocation(program, "Radius"), RADIUS);
        GL20.glUniform1i(GL20.glGetUniformLocation(program, "DiffuseSampler"), 0);
        GL20.glEnableVertexAttribArray(0);
        GL20.glVertexAttribPointer(0, 2, GL11.GL_FLOAT, false, 0, QUAD);
        GL11.glViewport(0, 0, WIDTH, HEIGHT);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        int[] textures = {texture(), texture(), texture()};
        int[] targets = {target(textures[1]), target(textures[2])};
        try {
            BlurRegion full = new BlurRegion();
            full.set(0, 0, WIDTH, HEIGHT, WIDTH, HEIGHT);
            int[][] requests = {{10, 5, 80, 25}, {25, 40, 70, 30}, {0, 82, 128, 14}, {0, 0, 128, 12}};
            for (int frame = 0; frame < 3; ++frame) {
                ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
                for (int y = 0; y < HEIGHT; ++y) {
                    for (int x = 0; x < WIDTH; ++x) {
                        pixels.put((byte) ((x * 13 + y * 7 + frame * 63) & 255));
                        pixels.put((byte) ((y * 11 + frame * 37) & 255));
                        pixels.put((byte) ((x * 3 + frame * 91) & 255));
                        pixels.put((byte) (frame == 0 ? 0 : frame == 1 ? 255 : (x + y) % 2 * 255));
                    }
                }
                pixels.flip();
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, textures[0]);
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, WIDTH, HEIGHT,
                        GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
                render(program, textures, targets, full, true);
                ByteBuffer reference = read(targets[1]);
                for (int[] request : requests) {
                    BlurRegion region = new BlurRegion();
                    region.set(request[0], request[1], request[2], request[3], WIDTH, HEIGHT);
                    // Change unused texels to a different color on every request. A correct
                    // region must not depend on whatever another HUD wrote there earlier.
                    clear(targets[0], frame % 2, 0, 1);
                    clear(targets[1], 0, 1, frame % 2);
                    render(program, textures, targets, region, true);
                    compareRegion(reference, read(targets[1]), region);
                }
                if (frame == 0) {
                    BlurRegion middle = new BlurRegion();
                    middle.set(25, 40, 70, 20, WIDTH, HEIGHT);
                    clear(targets[0], 1, 0, 1);
                    render(program, textures, targets, middle, false);
                    check(hasRgbDifference(reference, read(targets[1]), middle),
                            "test detects the original missing-halo error");
                }
            }
        } finally {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
            for (int target : targets) {
                GL30.glDeleteFramebuffers(target);
            }
            for (int texture : textures) {
                GL11.glDeleteTextures(texture);
            }
            GL20.glDisableVertexAttribArray(0);
            GL20.glUseProgram(0);
            GL20.glDeleteProgram(program);
            GL20.glDeleteShader(vertex);
            GL20.glDeleteShader(fragment);
        }
    }

    private static void render(int program, int[] textures, int[] targets, BlurRegion region, boolean halo) {
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        int top = halo ? region.firstPassTop(RADIUS + 1) : region.top;
        int bottom = halo ? region.firstPassBottom(RADIUS + 1, HEIGHT) : region.bottom;
        GL11.glScissor(region.left, HEIGHT - bottom, region.right - region.left, bottom - top);
        pass(program, textures[0], targets[0], 1, 0);
        GL11.glScissor(region.left, HEIGHT - region.bottom,
                region.right - region.left, region.bottom - region.top);
        pass(program, textures[1], targets[1], 0, 1);
    }

    private static void pass(int program, int source, int target, float dx, float dy) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, source);
        GL20.glUniform2f(GL20.glGetUniformLocation(program, "BlurDir"), dx, dy);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        GL11.glDrawArrays(GL11.GL_QUADS, 0, 4);
    }

    private static void compareRegion(ByteBuffer reference, ByteBuffer actual, BlurRegion region) {
        for (int y = region.top; y < region.bottom; ++y) {
            for (int x = region.left; x < region.right; ++x) {
                int index = ((HEIGHT - 1 - y) * WIDTH + x) * 4;
                for (int channel = 0; channel < 3; ++channel) {
                    check(Math.abs((reference.get(index + channel) & 255) - (actual.get(index + channel) & 255)) <= 1,
                            "regional blur matches fullscreen reference at " + x + "," + y);
                }
                check((actual.get(index + 3) & 255) == 255, "opaque backdrop even for alpha-zero scene");
            }
        }
    }

    private static boolean hasRgbDifference(ByteBuffer reference, ByteBuffer actual, BlurRegion region) {
        for (int y = region.top; y < region.bottom; ++y) {
            for (int x = region.left; x < region.right; ++x) {
                int index = ((HEIGHT - 1 - y) * WIDTH + x) * 4;
                if (Math.abs((reference.get(index) & 255) - (actual.get(index) & 255)) > 2) {
                    return true;
                }
            }
        }
        return false;
    }

    private static ByteBuffer read(int target) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        ByteBuffer result = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, result);
        return result;
    }

    private static void clear(int target, float red, float green, float blue) {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        GL11.glClearColor(red, green, blue, 0);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
    }

    private static int texture() {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_CLAMP);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_CLAMP);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, WIDTH, HEIGHT, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        return texture;
    }

    private static int target(int texture) {
        int target = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
        check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE, "complete FBO");
        return target;
    }

    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        check(GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != 0, GL20.glGetShaderInfoLog(shader));
        return shader;
    }

    private static String resource(String name) throws IOException {
        String path = "/assets/minecraft/shaders/program/" + name;
        try (InputStream stream = HudBlurGlCheck.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IOException("Missing shader resource: " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void check(boolean condition, String message) {
        ++assertions;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
