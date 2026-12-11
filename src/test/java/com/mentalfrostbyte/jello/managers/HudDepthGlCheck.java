package com.mentalfrostbyte.jello.managers;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.Arrays;

/** Checks the production HUD/screen depth boundary with synthetic model and screen geometry. */
public final class HudDepthGlCheck {
    private static final int WIDTH = 96;
    private static final int HEIGHT = 64;
    private static int assertions;

    public static void main(String[] args) {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0L;
        int framebuffer = 0;
        int color = 0;
        int depthStencil = 0;
        try {
            check(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(16, 16, "HUD depth boundary regression", 0L, 0L);
            check(window != 0L, "hidden compatibility window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            System.out.println("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            System.out.println("Renderer: " + GL11.glGetString(GL11.GL_RENDERER));

            framebuffer = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            color = GL30.glGenRenderbuffers();
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, color);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, WIDTH, HEIGHT);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                    GL30.GL_RENDERBUFFER, color);
            depthStencil = GL30.glGenRenderbuffers();
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depthStencil);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, WIDTH, HEIGHT);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT,
                    GL30.GL_RENDERBUFFER, depthStencil);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE,
                    "color/depth/stencil target is complete");

            // Both the flattened legacy Info HUD icon and InventoryHUD's real model depth.
            for (boolean flattened : new boolean[]{true, false}) {
                for (boolean clearBoundary : new boolean[]{false, true}) {
                    checkScreenComposition(flattened, clearBoundary);
                }
            }
            checkStateAndBufferPreservation();
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "no OpenGL errors");
            System.out.println("PASSED: " + assertions + " HUD depth boundary GPU assertions");
        } finally {
            if (window != 0L) {
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
                if (depthStencil != 0) GL30.glDeleteRenderbuffers(depthStencil);
                if (color != 0) GL30.glDeleteRenderbuffers(color);
                if (framebuffer != 0) GL30.glDeleteFramebuffers(framebuffer);
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void reset() {
        GL11.glViewport(0, 0, WIDTH, HEIGHT);
        for (int capability : new int[]{GL11.GL_SCISSOR_TEST, GL11.GL_STENCIL_TEST, GL11.GL_BLEND,
                GL11.GL_ALPHA_TEST, GL11.GL_LIGHTING, GL11.GL_TEXTURE_2D, GL11.GL_CULL_FACE}) {
            GL11.glDisable(capability);
        }
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glColorMask(true, true, true, true);
        GL11.glStencilMask(0xFF);
        GL11.glClearColor(0, 0, 0, 0);
        GL11.glClearDepth(1.0D);
        GL11.glClearStencil(37);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT);
        // The same projection and base transform as GameRenderer's GUI pass.
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(0, WIDTH, HEIGHT, 0, 1000, 3000);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glTranslatef(0, 0, -2000);
    }

    private static void drawHud(boolean flattened) {
        GL11.glPushMatrix();
        GL11.glTranslatef(0, 0, 1000); // GameRenderer's Jello HUD offset.
        if (!flattened) GL11.glTranslatef(0, 0, -300); // InventoryHUD's model offset.
        GL11.glScalef(1, 1, flattened ? 0 : 1);
        GL11.glTranslatef(0, 0, 150); // GUI item model/effect translation.
        quad(12, 12, 40, 40, 4, 1, 0, 0);
        quad(12, 12, 40, 40, -4, 0, 0, 1);
        if (!flattened) {
            check((rgba(24, 24).get(0) & 255) == 255, "model front occludes rear geometry");
            GL11.glDepthMask(false);
            GL11.glDepthFunc(GL11.GL_EQUAL);
            quad(12, 12, 40, 40, 4, 1, 0, 1);
            check((rgba(24, 24).get(2) & 255) == 255, "equal-depth glint pass reaches model front");
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glDepthMask(true);
        }
        GL11.glPopMatrix();
    }

    private static void checkScreenComposition(boolean flattened, boolean clearBoundary) {
        reset();
        drawHud(flattened);
        byte[] hudColor = colors();
        if (clearBoundary) {
            GuiManager.clearHudDepth();
            check(Arrays.equals(hudColor, colors()), "HUD color survives the production depth boundary");
        }
        // Vanilla screen geometry is farther away than either HUD item model.
        quad(0, 0, WIDTH, HEIGHT, 0, 0, 1, 0);
        boolean covered = (rgba(24, 24).get(1) & 255) == 255;
        check(covered == clearBoundary, clearBoundary
                ? "later screen covers HUD icon (flattened=" + flattened + ")"
                : "control reproduces HUD icon piercing later screen (flattened=" + flattened + ")");
        check((rgba(80, 48).get(1) & 255) == 255, "screen also renders outside icon bounds");
    }

    private static void checkStateAndBufferPreservation() {
        for (boolean depthEnabled : new boolean[]{false, true}) {
            for (boolean depthWrites : new boolean[]{false, true}) {
                for (boolean clipped : new boolean[]{false, true}) {
                    reset();
                    quad(0, 0, WIDTH, HEIGHT, 900, 0.25F, 0.5F, 0.75F);
                    if (!depthEnabled) GL11.glDisable(GL11.GL_DEPTH_TEST);
                    GL11.glDepthMask(depthWrites);
                    GL11.glDepthFunc(GL11.GL_GEQUAL);
                    GL11.glClearDepth(0.375D);
                    GL11.glScissor(4, 5, 7, 9);
                    if (clipped) GL11.glEnable(GL11.GL_SCISSOR_TEST);
                    GlStateManager.resyncUiState();
                    byte[] beforeColor = colors();
                    ByteBuffer beforeStencil = BufferUtils.createByteBuffer(WIDTH * HEIGHT);
                    GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_STENCIL_INDEX, GL11.GL_UNSIGNED_BYTE, beforeStencil);

                    GuiManager.clearHudDepth();

                    check(Arrays.equals(beforeColor, colors()), "depth clear preserves every color pixel");
                    ByteBuffer stencil = BufferUtils.createByteBuffer(WIDTH * HEIGHT);
                    GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_STENCIL_INDEX, GL11.GL_UNSIGNED_BYTE, stencil);
                    check(beforeStencil.equals(stencil), "depth clear preserves every stencil value");
                    FloatBuffer depth = BufferUtils.createFloatBuffer(WIDTH * HEIGHT);
                    GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, depth);
                    for (int i = 0; i < depth.capacity(); i++) {
                        check(depth.get(i) == 1.0F, "all HUD depth is cleared despite mask/scissor");
                    }
                    check(GL11.glIsEnabled(GL11.GL_DEPTH_TEST) == depthEnabled, "depth enable is restored");
                    check(GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK) == depthWrites, "depth write mask is restored");
                    check(GL11.glGetInteger(GL11.GL_DEPTH_FUNC) == GL11.GL_GEQUAL, "depth function is restored");
                    check(GL11.glGetDouble(GL11.GL_DEPTH_CLEAR_VALUE) == 0.375D, "depth clear value is restored");
                    check(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST) == clipped, "scissor enable is restored");
                    int[] box = new int[4];
                    GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, box);
                    check(Arrays.equals(box, new int[]{4, 5, 7, 9}), "scissor bounds are restored");
                    // Cached API calls must still agree with the restored driver state.
                    RenderSystem.depthMask(depthWrites);
                    RenderSystem.depthFunc(GL11.GL_GEQUAL);
                    if (depthEnabled) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
                    check(GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK) == depthWrites
                            && GL11.glGetInteger(GL11.GL_DEPTH_FUNC) == GL11.GL_GEQUAL
                            && GL11.glIsEnabled(GL11.GL_DEPTH_TEST) == depthEnabled, "Minecraft depth cache remains valid");
                }
            }
        }
    }

    private static void quad(float x, float y, float width, float height, float z,
                             float red, float green, float blue) {
        GL11.glColor4f(red, green, blue, 1);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex3f(x, y, z);
        GL11.glVertex3f(x + width, y, z);
        GL11.glVertex3f(x + width, y + height, z);
        GL11.glVertex3f(x, y + height, z);
        GL11.glEnd();
    }

    private static ByteBuffer rgba(int x, int y) {
        ByteBuffer pixel = BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(x, HEIGHT - 1 - y, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
        return pixel;
    }

    private static byte[] colors() {
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        byte[] result = new byte[pixels.capacity()];
        pixels.get(result);
        return result;
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
