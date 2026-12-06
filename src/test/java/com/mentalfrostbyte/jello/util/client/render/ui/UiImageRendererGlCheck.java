package com.mentalfrostbyte.jello.util.client.render.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.newdawn.slick.opengl.TextureImpl;

import java.nio.ByteBuffer;

/** Hidden-window GPU regression for fixed-function image drawing and complete state restoration. */
public final class UiImageRendererGlCheck {
    private static final int SIZE = 64;
    private static int checks;

    private UiImageRendererGlCheck() { }

    public static void main(String[] args) {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0;
        int program = 0, image = 0, sentinel0 = 0, sentinel1 = 0;
        try {
            check(GLFW.glfwInit(), "GLFW initialization");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(SIZE, SIZE, "UI image state regression", 0, 0);
            check(window != 0, "compatibility context window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            GL11.glViewport(0, 0, SIZE, SIZE);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(0, SIZE, SIZE, 0, -1, 1);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();

            program = solidProgram();
            image = texture(255, 255, 255, 255, GL11.GL_NEAREST);
            sentinel0 = texture(240, 10, 10, 255, GL11.GL_NEAREST);
            sentinel1 = texture(0, 0, 0, 255, GL11.GL_NEAREST);
            seedState(program, sentinel0, sentinel1);
            TextureImpl slickTexture = new TextureImpl("ui-image-cache-regression", GL11.GL_TEXTURE_2D, sentinel1);
            TextureImpl.unbind();
            slickTexture.bind();
            check(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == sentinel1, "initial Slick bind reaches GL");
            State before = State.capture();

            GL11.glClearColor(0, 0, 0, 0);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            UiImageRenderer.draw(8, 8, 40, 40, image, 4, 4,
                    0, 0, 4, 4, 0x80FF0000, true);
            GL11.glFinish();
            checkPixel(24, 24);
            before.assertRestored();
            check(com.mojang.blaze3d.platform.GlStateManager.getActiveTextureId() == sentinel1,
                    "GlStateManager texture binding cache reconciles after raw draw");
            check(TextureImpl.getLastBind() == null, "raw image draw invalidates Slick lastBind cache");
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel0);
            slickTexture.bind();
            check(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == sentinel1,
                    "subsequent Slick bind repairs a raw binding change");
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, image);
            check(GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER) == GL11.GL_NEAREST
                            && GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER) == GL11.GL_NEAREST,
                    "temporary image filtering restores original texture parameters");
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "no GL errors");
            System.out.println("UiImageRendererGlCheck: " + checks + " checks passed");
        } finally {
            if (window != 0) {
                GLFW.glfwMakeContextCurrent(window);
                GL20.glUseProgram(0);
                if (program != 0) GL20.glDeleteProgram(program);
                if (image != 0) GL11.glDeleteTextures(image);
                if (sentinel0 != 0) GL11.glDeleteTextures(sentinel0);
                if (sentinel1 != 0) GL11.glDeleteTextures(sentinel1);
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void seedState(int program, int sentinel0, int sentinel1) {
        GL20.glUseProgram(program);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel0);
        GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_REPLACE);
        GL11.glMatrixMode(GL11.GL_TEXTURE);
        GL11.glLoadIdentity();
        GL11.glTranslatef(.3F, .2F, 0);
        GL11.glScalef(.5F, .6F, 1);

        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel1);
        GL11.glMatrixMode(GL11.GL_TEXTURE);
        GL11.glLoadIdentity();
        GL11.glTranslatef(.4F, .1F, 0);
        GL11.glScalef(.7F, .8F, 1);

        GL11.glEnable(GL11.GL_BLEND);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_REVERSE_SUBTRACT, GL14.GL_FUNC_SUBTRACT);
        GL14.glBlendFuncSeparate(GL11.GL_ONE_MINUS_DST_ALPHA, GL11.GL_DST_ALPHA,
                GL11.GL_ZERO, GL11.GL_ONE);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, .9F);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_GREATER);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glCullFace(GL11.GL_FRONT);
        GL11.glColorMask(true, false, true, true);
        GL11.glColor4f(.2F, .3F, .4F, .6F);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glMatrixMode(GL11.GL_TEXTURE);
    }

    private static int getTextureEnvMode() {
        return GL11.glGetTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE);
    }

    private static int texture(int red, int green, int blue, int alpha, int filter) {
        int id = GL11.glGenTextures();
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_CLAMP);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_CLAMP);
        ByteBuffer pixels = BufferUtils.createByteBuffer(4 * 4 * 4);
        for (int i = 0; i < 16; ++i) {
            pixels.put((byte) red).put((byte) green).put((byte) blue).put((byte) alpha);
        }
        pixels.flip();
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 4, 4, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        return id;
    }

    private static int solidProgram() {
        int vertex = compile(GL20.GL_VERTEX_SHADER,
                "#version 120\nvoid main(){ gl_Position = ftransform(); }");
        int fragment = compile(GL20.GL_FRAGMENT_SHADER,
                "#version 120\nvoid main(){ gl_FragColor = vec4(0.0, 1.0, 0.0, 1.0); }");
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vertex);
        GL20.glAttachShader(program, fragment);
        GL20.glLinkProgram(program);
        check(GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) != 0,
                "simple sentinel shader links: " + GL20.glGetProgramInfoLog(program));
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);
        return program;
    }

    private static int compile(int kind, String source) {
        int shader = GL20.glCreateShader(kind);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        check(GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != 0,
                "sentinel shader compiles: " + GL20.glGetShaderInfoLog(shader));
        return shader;
    }

    private static void checkPixel(int x, int y) {
        ByteBuffer pixel = BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(x, y, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
        channel(128, pixel.get(0) & 255, "tinted red channel");
        channel(0, pixel.get(1) & 255, "tinted green channel");
        channel(0, pixel.get(2) & 255, "tinted blue channel");
        channel(128, pixel.get(3) & 255, "source alpha");
    }

    private record State(int program, int activeTexture, int matrixMode,
                         int[] bindings, boolean[] textureEnabled, int[] envModes,
                         int[] minFilters, int[] magFilters, float[][] textureMatrices,
                         boolean blend, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha,
                         int equationRgb, int equationAlpha, boolean alpha, int alphaFunc,
                         float alphaRef, boolean depth, boolean depthMask, int depthFunc,
                         boolean cull, boolean[] colorMask, float[] color) {
        static State capture() {
            int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            int units = 2;
            int[] bindings = new int[units], env = new int[units], min = new int[units], mag = new int[units];
            boolean[] enabled = new boolean[units];
            float[][] matrices = new float[units][16];
            for (int unit = 0; unit < units; ++unit) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
                bindings[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                enabled[unit] = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
                env[unit] = getTextureEnvMode();
                min[unit] = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER);
                mag[unit] = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER);
                GL11.glGetFloatv(GL11.GL_TEXTURE_MATRIX, matrices[unit]);
            }
            GL13.glActiveTexture(active);
            ByteBuffer mask = BufferUtils.createByteBuffer(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
            boolean[] colorMask = new boolean[4];
            for (int i = 0; i < 4; ++i) colorMask[i] = mask.get(i) != 0;
            float[] color = new float[4];
            GL11.glGetFloatv(GL11.GL_CURRENT_COLOR, color);
            return new State(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), active,
                    GL11.glGetInteger(GL11.GL_MATRIX_MODE), bindings, enabled, env, min, mag, matrices,
                    GL11.glIsEnabled(GL11.GL_BLEND), GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_RGB), GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA), GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB),
                    GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA), GL11.glIsEnabled(GL11.GL_ALPHA_TEST),
                    GL11.glGetInteger(GL11.GL_ALPHA_TEST_FUNC), GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF),
                    GL11.glIsEnabled(GL11.GL_DEPTH_TEST), GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                    GL11.glGetInteger(GL11.GL_DEPTH_FUNC), GL11.glIsEnabled(GL11.GL_CULL_FACE), colorMask, color);
        }

        void assertRestored() {
            equal(program, GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), "GL program restored");
            equal(activeTexture, GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE), "active texture restored");
            equal(matrixMode, GL11.glGetInteger(GL11.GL_MATRIX_MODE), "matrix mode restored");
            for (int unit = 0; unit < bindings.length; ++unit) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
                equal(bindings[unit], GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), "texture binding unit " + unit);
                equal(textureEnabled[unit], GL11.glIsEnabled(GL11.GL_TEXTURE_2D), "texture enable unit " + unit);
                equal(envModes[unit], getTextureEnvMode(), "texture env unit " + unit);
                equal(minFilters[unit], GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER), "min filter unit " + unit);
                equal(magFilters[unit], GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER), "mag filter unit " + unit);
                float[] actualMatrix = new float[16];
                GL11.glGetFloatv(GL11.GL_TEXTURE_MATRIX, actualMatrix);
                for (int i = 0; i < 16; ++i) near(textureMatrices[unit][i], actualMatrix[i], "texture matrix unit " + unit + " entry " + i);
            }
            GL13.glActiveTexture(activeTexture);
            equal(blend, GL11.glIsEnabled(GL11.GL_BLEND), "blend enable restored");
            equal(srcRgb, GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), "blend src RGB restored");
            equal(dstRgb, GL11.glGetInteger(GL14.GL_BLEND_DST_RGB), "blend dst RGB restored");
            equal(srcAlpha, GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), "blend src alpha restored");
            equal(dstAlpha, GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA), "blend dst alpha restored");
            equal(equationRgb, GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB), "blend equation RGB restored");
            equal(equationAlpha, GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA), "blend equation alpha restored");
            equal(alpha, GL11.glIsEnabled(GL11.GL_ALPHA_TEST), "alpha test restored");
            equal(alphaFunc, GL11.glGetInteger(GL11.GL_ALPHA_TEST_FUNC), "alpha test function restored");
            near(alphaRef, GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF), "alpha test ref restored");
            equal(depth, GL11.glIsEnabled(GL11.GL_DEPTH_TEST), "depth test restored");
            equal(depthMask, GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK), "depth mask restored");
            equal(depthFunc, GL11.glGetInteger(GL11.GL_DEPTH_FUNC), "depth function restored");
            equal(cull, GL11.glIsEnabled(GL11.GL_CULL_FACE), "cull restored");
            ByteBuffer mask = BufferUtils.createByteBuffer(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
            for (int i = 0; i < 4; ++i) equal(colorMask[i], mask.get(i) != 0, "color mask " + i + " restored");
            float[] actualColor = new float[4];
            GL11.glGetFloatv(GL11.GL_CURRENT_COLOR, actualColor);
            for (int i = 0; i < 4; ++i) near(color[i], actualColor[i], "current color " + i + " restored");
        }
    }

    private static void equal(int expected, int actual, String message) {
        check(expected == actual, message + ": expected " + expected + ", got " + actual);
    }
    private static void equal(boolean expected, boolean actual, String message) {
        check(expected == actual, message + ": expected " + expected + ", got " + actual);
    }
    private static void near(double expected, double actual, String message) {
        check(Math.abs(expected - actual) < .01, message + ": expected " + expected + ", got " + actual);
    }
    private static void channel(int expected, int actual, String message) {
        check(Math.abs(expected - actual) <= 2, message + ": expected " + expected + ", got " + actual);
    }
    private static void check(boolean condition, String message) {
        ++checks;
        if (!condition) throw new AssertionError(message);
    }
}
