package com.mentalfrostbyte.jello.util.client.render.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;

import sun.misc.Unsafe;

/**
 * Focused production-route stencil check. It deliberately calls RenderUtil's
 * real init/begin stencil setup and matching cleanup methods, routing the mask
 * through UiPrimitives without constructing Minecraft or a screen.
 */
public final class UiPrimitiveContextGlCheck {
    private static final int WIDTH = 256;
    private static final int HEIGHT = 192;
    private static int assertions;

    private UiPrimitiveContextGlCheck() { }

    public static void main(String[] args) {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0L;
        int[] target = null;
        boolean probe = hasArgument(args, "--probe");
        try {
            check(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(16, 16, "UI primitive stencil regression", 0L, 0L);
            check(window != 0L, "hidden compatibility OpenGL window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            check(GL.getCapabilities().OpenGL30, "OpenGL 3.0 framebuffer support");
            System.out.println("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            System.out.println("Renderer: " + GL11.glGetString(GL11.GL_RENDERER));
            target = createTarget();
            resetTarget(target[0]);
            int testFramebuffer = target[0];
            withMinecraftFixture(() -> {
                checkActualProductionStencil(probe, false);
                resetStencilOnly(testFramebuffer);
                checkActualProductionStencil(probe, true);
                if (!probe) checkNativeOpacity();
            });
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "no OpenGL errors");
            System.out.println("PASSED: " + assertions + " production stencil assertions");
        } finally {
            if (window != 0L) {
                GLFW.glfwMakeContextCurrent(window);
                RenderUtil.stencilOpInProgress = false;
                UiShapeRenderer.cleanup();
                if (target != null) {
                    GL30.glDeleteFramebuffers(target[0]);
                    GL11.glDeleteTextures(target[1]);
                    GL30.glDeleteRenderbuffers(target[2]);
                }
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void checkActualProductionStencil(boolean probe, boolean beginRoute) {
        // Exercise each real production sequence, including resetDepthBuffer().
        // A narrowly allocated Minecraft fixture has a null framebuffer and avoids
        // constructing the game/window while allowing both production helpers to run.
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        GL11.glStencilMask(0xFF);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
        if (beginRoute) RenderUtil.beginStencilWrite();
        else RenderUtil.initStencilBuffer();
        check(RenderUtil.stencilOpInProgress,
                (beginRoute ? "beginStencilWrite" : "initStencilBuffer") + " enables UiPrimitives mask route");
        UiPrimitives.roundedRect(48, 32, 96, 96, 28, 0xFFFFFFFF);

        int center = readStencil(96, 80);
        int corner = readStencil(50, 34);
        int outside = readStencil(36, 34);
        String route = beginRoute ? "beginStencilWrite" : "initStencilBuffer";
        System.out.println("Production " + route + " stencil: center=" + center
                + ", roundedCorner=" + corner + ", outside=" + outside);
        if (beginRoute) RenderUtil.endStencilWrite();
        else RenderUtil.restorePreviousStencilBuffer();
        check(!RenderUtil.stencilOpInProgress, route + " cleanup leaves UiPrimitives mask route");

        if (!probe) {
            check(center == 1, route + " mask writes the rounded interior");
            check(corner == 0, route + " mask rejects rounded corners (not a rectangle)");
            check(outside == 0, route + " mask rejects outside pixels");
        }
    }

    private static void resetStencilOnly(int framebuffer) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glColorMask(true, true, true, true);
        GL11.glDepthMask(true);
        GL11.glStencilMask(0xFF);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
    }

    private static void checkNativeOpacity() {
        resetTarget(GL30.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING));
        int localHalf = 0x80FF0000;
        // No active context: the local 0.5 alpha must remain approximately 128.
        RenderUtil.method11434(20, 30, 20, 92, 72, 92, localHalf);
        Pixel outside = readColor(45, 60);
        check(outside.red > 220 && between(outside.alpha, 122, 134),
                "native triangle keeps local 0.5 alpha outside a UI context: " + outside);

        // Two inherited .5 scopes multiply the same native primitive to ~.25 * .5 = .125.
        try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, 1.0);
             UiDrawContext.Scope parent = context.component(new Object(), .5F);
             UiDrawContext.Scope child = context.component(new Object(), .5F)) {
            RenderUtil.method11434(100, 30, 100, 92, 152, 92, localHalf);
            RenderUtil.drawQuad(170, 30, 230, 92, localHalf, localHalf, localHalf, localHalf);
        }
        Pixel nestedTriangle = readColor(110, 60);
        Pixel nestedQuad = readColor(200, 60);
        check(nestedTriangle.red > 220 && between(nestedTriangle.alpha, 27, 38),
                "native triangle inherits nested .5*.5 opacity: " + nestedTriangle);
        check(nestedQuad.red > 220 && between(nestedQuad.alpha, 27, 38),
                "native quad inherits nested .5*.5 opacity: " + nestedQuad);
    }

    private static Pixel readColor(int x, int yFromTop) {
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        ByteBuffer value = BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(x, HEIGHT - 1 - yFromTop, 1, 1,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, value);
        return new Pixel(value.get(0) & 255, value.get(1) & 255,
                value.get(2) & 255, value.get(3) & 255);
    }

    private record Pixel(int red, int green, int blue, int alpha) { }

    private static boolean between(int value, int low, int high) {
        return value >= low && value <= high;
    }

    private static void withMinecraftFixture(Runnable action) {
        try {
            Field singleton = Minecraft.class.getDeclaredField("instance");
            singleton.setAccessible(true);
            Minecraft previous = (Minecraft) singleton.get(null);
            Unsafe unsafe = unsafe();
            Minecraft fixture = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            Field gameDir = Minecraft.class.getDeclaredField("gameDir");
            gameDir.setAccessible(true);
            gameDir.set(fixture, new java.io.File(System.getProperty("java.io.tmpdir")));
            singleton.set(null, fixture);
            try {
                check(Minecraft.getInstance() == fixture, "headless Minecraft fixture is installed");
                check(fixture.getFramebuffer() == null, "headless Minecraft fixture has no framebuffer");
                action.run();
            } finally {
                singleton.set(null, previous);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Unable to install headless Minecraft fixture", error);
        }
    }

    private static Unsafe unsafe() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (Unsafe) field.get(null);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Unable to access Unsafe for headless fixture", error);
        }
    }

    private static int readStencil(int x, int yFromTop) {
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        ByteBuffer value = BufferUtils.createByteBuffer(1);
        GL11.glReadPixels(x, HEIGHT - 1 - yFromTop, 1, 1,
                GL11.GL_STENCIL_INDEX, GL11.GL_UNSIGNED_BYTE, value);
        return value.get(0) & 255;
    }

    private static void resetTarget(int framebuffer) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glViewport(0, 0, WIDTH, HEIGHT);
        int[] disabled = {GL11.GL_SCISSOR_TEST, GL11.GL_BLEND, GL11.GL_ALPHA_TEST,
                GL11.GL_DEPTH_TEST, GL11.GL_CULL_FACE, GL11.GL_TEXTURE_2D};
        for (int capability : disabled) GL11.glDisable(capability);
        GL11.glColorMask(true, true, true, true);
        GL11.glDepthMask(true);
        GL11.glStencilMask(0xFF);
        GL11.glClearColor(0, 0, 0, 0);
        GL11.glClearDepth(1);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(0, WIDTH, HEIGHT, 0, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
    }

    private static int[] createTarget() {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, WIDTH, HEIGHT, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        int framebuffer = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, texture, 0);
        int stencil = GL30.glGenRenderbuffers();
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, stencil);
        GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, WIDTH, HEIGHT);
        GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT,
                GL30.GL_RENDERBUFFER, stencil);
        GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
        check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE,
                "complete color/depth/stencil framebuffer");
        return new int[]{framebuffer, texture, stencil};
    }

    private static boolean hasArgument(String[] args, String expected) {
        for (String arg : args) if (expected.equals(arg)) return true;
        return false;
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
