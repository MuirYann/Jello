package net.minecraft.client.shader;

import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

/** Standalone compatibility-context regression for Framebuffer's packed depth/stencil texture. */
public final class FramebufferStencilGlCheck {
    private static int assertions;

    private FramebufferStencilGlCheck() { }

    public static void main(String[] args) {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0L;
        Framebuffer framebuffer = null;
        try {
            check(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(16, 16, "Framebuffer packed depth-stencil regression", 0L, 0L);
            check(window != 0L, "hidden compatibility OpenGL window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            check(GL.getCapabilities().OpenGL30, "OpenGL 3.0 framebuffer support");
            initializeFramebufferRouting();
            System.out.println("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            System.out.println("Renderer: " + GL11.glGetString(GL11.GL_RENDERER));

            framebuffer = new Framebuffer(48, 40, true, false);
            verifyPackedAttachment(framebuffer, 48, 40, "initial framebuffer");
            verifyDepthSurvivesStencilWrite(framebuffer, false);
            verifyDepthSurvivesStencilWrite(framebuffer, true);

            int previousDepthTexture = framebuffer.depthBuffer;
            framebuffer.resize(80, 64, false);
            verifyPackedAttachment(framebuffer, 80, 64, "resized framebuffer");
            verifyDepthSurvivesStencilWrite(framebuffer, false);
            check(GL11.glIsTexture(framebuffer.depthBuffer), "resized depth texture remains a texture");
            check(framebuffer.depthBuffer != -1, "resize retains the managed depth texture id");
            System.out.println("Depth texture before resize: " + previousDepthTexture
                    + ", after resize: " + framebuffer.depthBuffer);

            int depthTexture = framebuffer.depthBuffer;
            int framebufferObject = framebuffer.framebufferObject;
            framebuffer.deleteFramebuffer();
            check(!GL11.glIsTexture(depthTexture), "framebuffer deletion releases packed depth texture");
            check(!GL30.glIsFramebuffer(framebufferObject), "framebuffer deletion releases framebuffer object");
            check(framebuffer.depthBuffer == -1, "released depth texture id is cleared");
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "no OpenGL errors");
            System.out.println("PASSED: " + assertions + " framebuffer stencil GPU assertions");
        } finally {
            if (window != 0L) {
                GLFW.glfwMakeContextCurrent(window);
                if (framebuffer != null && framebuffer.framebufferObject >= 0) framebuffer.deleteFramebuffer();
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void initializeFramebufferRouting() {
        try {
            Class<?> framebufferExtension = Class.forName("com.mojang.blaze3d.platform.GlStateManager$FramebufferExtension");
            Field mode = GlStateManager.class.getDeclaredField("fboMode");
            mode.setAccessible(true);
            Object base = framebufferExtension.getEnumConstants()[0];
            check("BASE".equals(base.toString()), "OpenGL 3.0 FBO route is selected");
            mode.set(null, base);

            setFramebufferConstant("GL_FRAMEBUFFER", GL30.GL_FRAMEBUFFER);
            setFramebufferConstant("GL_RENDERBUFFER", GL30.GL_RENDERBUFFER);
            setFramebufferConstant("GL_COLOR_ATTACHMENT0", GL30.GL_COLOR_ATTACHMENT0);
            setFramebufferConstant("GL_DEPTH_ATTACHMENT", GL30.GL_DEPTH_ATTACHMENT);
            setFramebufferConstant("GL_FRAMEBUFFER_COMPLETE", GL30.GL_FRAMEBUFFER_COMPLETE);
            setFramebufferConstant("GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT", GL30.GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT);
            setFramebufferConstant("GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT", GL30.GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT);
            setFramebufferConstant("GL_FRAMEBUFFER_INCOMPLETE_DRAW_BUFFER", GL30.GL_FRAMEBUFFER_INCOMPLETE_DRAW_BUFFER);
            setFramebufferConstant("GL_FRAMEBUFFER_INCOMPLETE_READ_BUFFER", GL30.GL_FRAMEBUFFER_INCOMPLETE_READ_BUFFER);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not initialize standalone framebuffer routing", exception);
        }
    }

    private static void setFramebufferConstant(String name, int value) throws ReflectiveOperationException {
        Field field = FramebufferConstants.class.getDeclaredField(name);
        field.setInt(null, value);
    }

    private static void verifyPackedAttachment(Framebuffer framebuffer, int width, int height, String label) {
        int texture = framebuffer.depthBuffer;
        check(texture > 0 && GL11.glIsTexture(texture), label + " keeps depthBuffer as a live texture");
        framebuffer.bindFramebuffer(true);
        check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE,
                label + " is framebuffer-complete");
        equal(GL11.GL_TEXTURE, GL30.glGetFramebufferAttachmentParameteri(
                GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE),
                label + " depth attachment is a texture");
        equal(GL11.GL_TEXTURE, GL30.glGetFramebufferAttachmentParameteri(
                GL30.GL_FRAMEBUFFER, GL30.GL_STENCIL_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE),
                label + " stencil attachment is a texture");
        equal(texture, GL30.glGetFramebufferAttachmentParameteri(
                GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME),
                label + " depth uses depthBuffer texture id");
        equal(texture, GL30.glGetFramebufferAttachmentParameteri(
                GL30.GL_FRAMEBUFFER, GL30.GL_STENCIL_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME),
                label + " stencil uses the same depthBuffer texture id");

        GlStateManager.bindTexture(texture);
        equal(GL30.GL_DEPTH24_STENCIL8,
                GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT),
                label + " texture uses DEPTH24_STENCIL8 storage");
        equal(width, GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH),
                label + " depth texture width matches framebuffer");
        equal(height, GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT),
                label + " depth texture height matches framebuffer");
        GlStateManager.bindTexture(0);
        framebuffer.unbindFramebuffer();
    }

    private static void verifyDepthSurvivesStencilWrite(Framebuffer framebuffer, boolean legacyRoute) {
        framebuffer.bindFramebuffer(true);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glColorMask(false, false, false, false);
        GL11.glDepthMask(true);
        GL11.glClearDepth(0.375D);
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        float before = readDepth();
        near(0.375F, before, 0.01F, "seed depth is readable before stencil write");
        int textureBefore = framebuffer.depthBuffer;

        try {
            if (legacyRoute) RenderUtil.initStencilBuffer();
            else RenderUtil.beginStencilWrite();
            check(framebuffer.depthBuffer == textureBefore, "stencil helper preserves managed depth texture id");
            check(GL11.glIsTexture(textureBefore), "stencil helper does not delete the depth texture");
            drawStencilMask();
            float during = readDepth();
            near(before, during, 0.01F, (legacyRoute ? "legacy" : "begin") + " stencil write preserves depth value");
            equal(1, readStencil(), (legacyRoute ? "legacy" : "begin") + " stencil route writes packed stencil value");
        } finally {
            if (legacyRoute) RenderUtil.restorePreviousStencilBuffer();
            else RenderUtil.endStencilWrite();
        }
        near(before, readDepth(), 0.01F, "stencil cleanup leaves depth value intact");
        check(framebuffer.depthBuffer == textureBefore, "stencil cleanup retains depth texture id");
        framebuffer.unbindFramebuffer();
        GL11.glColorMask(true, true, true, true);
        GL11.glDepthMask(true);
        check(GL11.glGetError() == GL11.GL_NO_ERROR, "no GL errors after " + (legacyRoute ? "legacy" : "begin") + " stencil route");
    }

    private static void drawStencilMask() {
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(-1.0F, -1.0F);
        GL11.glVertex2f(1.0F, -1.0F);
        GL11.glVertex2f(1.0F, 1.0F);
        GL11.glVertex2f(-1.0F, 1.0F);
        GL11.glEnd();
    }

    private static float readDepth() {
        FloatBuffer value = BufferUtils.createFloatBuffer(1);
        GL11.glReadPixels(24, 20, 1, 1, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, value);
        return value.get(0);
    }

    private static int readStencil() {
        ByteBuffer value = BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(24, 20, 1, 1, GL11.GL_STENCIL_INDEX, GL11.GL_UNSIGNED_BYTE, value);
        return value.get(0) & 0xFF;
    }

    private static void near(float expected, float actual, float tolerance, String message) {
        check(Math.abs(expected - actual) <= tolerance, message + " (expected " + expected + ", got " + actual + ")");
    }

    private static void equal(int expected, int actual, String message) {
        check(expected == actual, message + " (expected " + expected + ", got " + actual + ")");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        assertions++;
    }
}
