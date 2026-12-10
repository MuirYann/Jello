package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.ui.UiShapeRenderer;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MainWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.newdawn.slick.TrueTypeFont;
import sun.misc.Unsafe;

import javax.imageio.ImageIO;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Runs the production SimpleJelloRenderer, stencil helpers, sampled-blur route and atlas text
 * in a hidden compatibility OpenGL window. No Minecraft constructor, world or server is used.
 * The installed full-screen blur texture is deterministic test data: blur convolution itself
 * is covered by HudBlurGlCheck. Run this check in its own JVM because render utilities cache
 * Minecraft.getInstance() in static fields. Optional --preview saves the actual GPU readback.
 */
public final class SimpleJelloGlCheck {
    private static final int WIDTH = 960;
    private static final int HEIGHT = 600;
    private static final float[][] TRANSFORMS = {{1.0F, 0.8F}, {1.75F, 1.25F}};
    private static int assertions;

    private SimpleJelloGlCheck() { }

    public static void main(String[] args) throws Exception {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0L;
        Target target = null;
        TrueTypeFont font = null;
        int blurTexture = 0;
        try {
            check(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(16, 16, "Simple Jello production regression", 0L, 0L);
            check(window != 0L, "hidden compatibility OpenGL window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            check(GL.getCapabilities().OpenGL30, "OpenGL 3.0 framebuffer support");
            System.out.println("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            System.out.println("Renderer: " + GL11.glGetString(GL11.GL_RENDERER));
            target = Target.create();
            blurTexture = createBlurTexture();
            try (Fixture fixture = new Fixture(window, target, blurTexture)) {
                testPanelOpacity(target);
                testTransformsAndSeparateMasks(target);
                testAvatarClip(target);
                testStateRestoration(target, blurTexture);
                // Positive padding forces the real legacy atlas path without consulting GuiManager
                // or ResourceRegistry. The one-pixel font halo retains opaque glyph interiors.
                font = new TrueTypeFont(new Font("Arial", Font.BOLD, 24), false, null, 1);
                check(font.fontTexture != null, "Arial atlas texture is created");
                testTextOpacity(target, font);
                if (Arrays.asList(args).contains("--preview")) savePreview(target, font);
                fixture.checkInstalledCoverage();
                check(!RenderUtil.stencilOpInProgress, "no unfinished stencil write");
                check(UiDrawContext.current() == null, "UI context is closed");
                check(GL11.glGetError() == GL11.GL_NO_ERROR, "no OpenGL errors");
                System.out.println("PASSED: " + assertions + " Simple Jello production GPU assertions");
            }
        } finally {
            if (window != 0L) {
                GLFW.glfwMakeContextCurrent(window);
                if (font != null && font.fontTexture != null) GL11.glDeleteTextures(font.fontTexture.getTextureID());
                UiShapeRenderer.cleanup();
                if (blurTexture != 0) GL11.glDeleteTextures(blurTexture);
                if (target != null) target.close();
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void testPanelOpacity(Target target) {
        for (boolean blur : new boolean[]{false, true}) {
            for (float presence : new float[]{0.25F, 0.5F, 1.0F}) {
                for (float ratio : new float[]{0.0F, 0.5F, 1.0F}) {
                    resetTarget(target, 1.0F);
                    try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, 1.0)) {
                        drawCard(context, 24, 24, 1.0F, presence, ratio, 0, blur);
                    }
                    for (float fraction : new float[]{0.25F, 0.75F}) {
                        int x = 24 + (int) (TargetHudModel.CARD_WIDTH * fraction);
                        int y = 24 + TargetHudModel.CARD_HEIGHT / 2;
                        assertPanelPixel(read(x, y), x, y, presence, fraction < ratio, blur,
                                "panel blur=" + blur + " presence=" + presence + " ratio=" + ratio);
                    }
                    transparent(read(24, 24), "rounded panel corner is clipped");
                    transparent(read(23, 40), "panel does not draw outside the mask");
                }
            }
        }
        resetTarget(target, 1.0F);
        try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, 1.0)) {
            drawCard(context, 24, 24, 1, 1, 0, TargetHudModel.PROGRESS_HEIGHT, true);
        }
        int bottom = 24 + TargetHudModel.CARD_HEIGHT + TargetHudModel.PROGRESS_HEIGHT;
        check(read(80, bottom - 6).alpha > 240, "production progress extension receives blur and background");
        transparent(read(80, bottom + 1), "progress extension stops at its own card boundary");
    }

    private static void testTransformsAndSeparateMasks(Target target) {
        for (float[] transform : TRANSFORMS) {
            float dpi = transform[0];
            float scale = transform[1];
            float left = 20;
            float top = 24;
            float second = left + TargetHudModel.CARD_WIDTH * scale + 20;
            resetTarget(target, dpi);
            try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, dpi)) {
                drawCard(context, left, top, scale, 1.0F, 1.0F, 0, true);
                drawCard(context, second, top, scale, 0.5F, 0.0F, TargetHudModel.PROGRESS_HEIGHT, true);
            }
            int firstX = pixel(left + TargetHudModel.CARD_WIDTH * scale * 0.5F, dpi);
            int secondX = pixel(second + TargetHudModel.CARD_WIDTH * scale * 0.5F, dpi);
            int centerY = pixel(top + TargetHudModel.CARD_HEIGHT * scale * 0.5F, dpi);
            assertPanelPixel(read(firstX, centerY), firstX, centerY, 1, true, true, "first transformed card");
            assertPanelPixel(read(secondX, centerY), secondX, centerY, 0.5F, false, true, "second transformed card");
            transparent(read(pixel(left + 0.1F, dpi), pixel(top + 0.1F, dpi)), "first transformed rounded corner");
            transparent(read(pixel(second + 0.1F, dpi), pixel(top + 0.1F, dpi)), "second mask does not become rectangular");
            transparent(read(pixel(second - 10, dpi), centerY), "space between two cards stays transparent");
            int extraY = pixel(top + (TargetHudModel.CARD_HEIGHT + TargetHudModel.PROGRESS_HEIGHT - 6) * scale, dpi);
            check(read(secondX, extraY).alpha > 100, "second card progress area is inside its transformed mask");
            transparent(read(firstX, extraY), "second card mask cannot extend the first card");
        }
    }

    private static void testAvatarClip(Target target) {
        for (float[] transform : TRANSFORMS) {
            float dpi = transform[0];
            float scale = transform[1];
            resetTarget(target, dpi);
            try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, dpi);
                 UiDrawContext.Scope card = context.push()) {
                context.translate(32, 32);
                context.scale(scale, scale);
                context.multiplyOpacity(0.5F);
                SimpleJelloRenderer.prepareOverlay();
                // Intentionally exceed the avatar on every side: only production stencil clips it.
                SimpleJelloRenderer.drawAvatar(() -> RenderUtil.drawRect2(-20, -20, 240, 160, 0xFFFF0000));
            }
            float pad = SimpleJelloRenderer.AVATAR_PAD;
            float middle = pad + SimpleJelloRenderer.AVATAR_SIZE * 0.5F;
            Pixel center = read(pixel(32 + middle * scale, dpi), pixel(32 + middle * scale, dpi));
            near(center.red, 128, 3, "avatar center inherits presence once");
            near(center.alpha, 128, 3, "avatar alpha inherits presence once");
            transparent(read(pixel(32 + (pad + 0.1F) * scale, dpi), pixel(32 + (pad + 0.1F) * scale, dpi)),
                    "avatar rounded corner clips oversized contents");
            transparent(read(pixel(32 + (pad - 3) * scale, dpi), pixel(32 + middle * scale, dpi)),
                    "avatar left edge clips oversized contents");
            transparent(read(pixel(32 + 90 * scale, dpi), pixel(32 + middle * scale, dpi)),
                    "avatar cannot spill across the whole card");
        }
    }

    private static void testTextOpacity(Target target, TrueTypeFont font) {
        for (float[] transform : TRANSFORMS) {
            float dpi = transform[0];
            float scale = transform[1];
            int opaquePeak = 0;
            for (float presence : new float[]{1.0F, 0.5F, 0.25F}) {
                resetTarget(target, dpi);
                try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, dpi);
                     UiDrawContext.Scope card = context.push()) {
                    context.translate(20, 20);
                    context.scale(scale, scale);
                    context.multiplyOpacity(presence);
                    SimpleJelloRenderer.prepareOverlay();
                    RenderUtil.drawString(font, 0, 0, "MMMM", 0xFFFFFFFF);
                }
                int peak = maxAlpha(0, 0, pixel(200, dpi), pixel(100, dpi));
                if (presence == 1.0F) {
                    opaquePeak = peak;
                    check(opaquePeak > 230, "real Arial atlas has opaque glyph interiors");
                } else {
                    near(peak, Math.round(opaquePeak * presence), 4,
                            "real atlas text inherits presence once at DPI=" + dpi + " Scale=" + scale);
                }
            }
        }
    }

    private static void testStateRestoration(Target target, int sentinelTexture) {
        for (boolean throwInsideAvatar : new boolean[]{false, true}) {
            resetTarget(target, 1.0F);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glDepthFunc(GL11.GL_GEQUAL);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.42F);
            GL11.glDisable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ZERO, GL11.GL_ONE, GL11.GL_ZERO);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glCullFace(GL11.GL_FRONT);
            GL11.glEnable(GL11.GL_LIGHTING);
            // Enter on another texture unit; prepareOverlay deliberately switches to unit zero.
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinelTexture);
            GL11.glColor4f(0.2F, 0.3F, 0.4F, 0.7F);
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(2, 3, WIDTH - 4, HEIGHT - 6);
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            GL11.glStencilFunc(GL11.GL_NOTEQUAL, 3, 0x7F);
            GL11.glStencilMask(0x7F);
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_INCR, GL11.GL_DECR);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glTranslatef(2, 3, 0);
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            GlStateManager.resyncUiState();
            Map<String, String> before = captureState();
            boolean caught = false;
            try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, 1.0)) {
                drawCard(context, 24, 24, 1, 0.5F, 0.6F, 0, true);
                SimpleJelloRenderer.drawAvatar(() -> {
                    if (throwInsideAvatar) throw new ExpectedFailure();
                    RenderUtil.drawRect2(-10, -10, 100, 100, 0xFF44BBFF);
                });
            } catch (ExpectedFailure expected) {
                caught = true;
            }
            check(caught == throwInsideAvatar, "avatar exception reaches caller after cleanup");
            Map<String, String> after = captureState();
            for (Map.Entry<String, String> entry : before.entrySet()) {
                check(entry.getValue().equals(after.get(entry.getKey())),
                        "UI context restores " + entry.getKey() + " on exception=" + throwInsideAvatar
                                + ": " + entry.getValue() + " -> " + after.get(entry.getKey()));
            }
            check(!RenderUtil.stencilOpInProgress, "production finally closes stencil on exception=" + throwInsideAvatar);
            check(UiDrawContext.current() == null, "context restores active scope on exception=" + throwInsideAvatar);
        }
    }

    private static Map<String, String> captureState() {
        Map<String, String> values = new LinkedHashMap<>();
        int[] enables = {GL11.GL_DEPTH_TEST, GL11.GL_ALPHA_TEST, GL11.GL_BLEND, GL11.GL_CULL_FACE,
                GL11.GL_LIGHTING, GL11.GL_TEXTURE_2D, GL11.GL_SCISSOR_TEST, GL11.GL_STENCIL_TEST};
        for (int capability : enables) values.put("enable " + capability, Boolean.toString(GL11.glIsEnabled(capability)));
        int[] integers = {GL11.GL_DEPTH_FUNC, GL11.GL_ALPHA_TEST_FUNC, GL14.GL_BLEND_SRC_RGB,
                GL14.GL_BLEND_DST_RGB, GL14.GL_BLEND_SRC_ALPHA, GL14.GL_BLEND_DST_ALPHA,
                GL11.GL_CULL_FACE_MODE, GL11.GL_TEXTURE_BINDING_2D, GL13.GL_ACTIVE_TEXTURE,
                GL11.GL_STENCIL_FUNC, GL11.GL_STENCIL_REF, GL11.GL_STENCIL_VALUE_MASK,
                GL11.GL_STENCIL_WRITEMASK, GL11.GL_STENCIL_FAIL, GL11.GL_STENCIL_PASS_DEPTH_FAIL,
                GL11.GL_STENCIL_PASS_DEPTH_PASS, GL11.GL_MATRIX_MODE, GL20.GL_CURRENT_PROGRAM,
                GL30.GL_FRAMEBUFFER_BINDING};
        for (int name : integers) values.put("integer " + name, Integer.toString(GL11.glGetInteger(name)));
        values.put("depth mask", Boolean.toString(GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)));
        values.put("alpha ref", Float.toString(GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF)));
        for (int name : new int[]{GL11.GL_SCISSOR_BOX, GL11.GL_VIEWPORT}) {
            int[] vector = new int[4];
            GL11.glGetIntegerv(name, vector);
            values.put("vector " + name, Arrays.toString(vector));
        }
        for (int name : new int[]{GL11.GL_CURRENT_COLOR, GL11.GL_MODELVIEW_MATRIX, GL11.GL_PROJECTION_MATRIX}) {
            float[] vector = new float[name == GL11.GL_CURRENT_COLOR ? 4 : 16];
            GL11.glGetFloatv(name, vector);
            values.put("float vector " + name, Arrays.toString(vector));
        }
        return values;
    }

    private static void drawCard(UiDrawContext context, float x, float y, float scale, float presence,
                                 float ratio, int extra, boolean blur) {
        try (UiDrawContext.Scope card = context.push()) {
            context.translate(x, y);
            context.scale(scale, scale);
            context.multiplyOpacity(presence);
            SimpleJelloRenderer.prepareOverlay();
            SimpleJelloRenderer.drawPanel(ratio, extra, blur);
        }
    }

    private static void assertPanelPixel(Pixel actual, int x, int y, float presence,
                                         boolean whiteFill, boolean blur, String message) {
        int[] source = sceneColor(x, y);
        float r = blur ? source[0] * presence : 0;
        float g = blur ? source[1] * presence : 0;
        float b = blur ? source[2] * presence : 0;
        float alpha = blur ? presence : 0;
        float darkAlpha = Math.round((blur ? 0xB3 : 0xED) * presence) / 255.0F;
        r = 20 * darkAlpha + r * (1 - darkAlpha);
        g = 20 * darkAlpha + g * (1 - darkAlpha);
        b = 31 * darkAlpha + b * (1 - darkAlpha);
        alpha = darkAlpha + alpha * (1 - darkAlpha);
        if (whiteFill) {
            float fillAlpha = Math.round(0x96 * presence) / 255.0F;
            r = 255 * fillAlpha + r * (1 - fillAlpha);
            g = 255 * fillAlpha + g * (1 - fillAlpha);
            b = 255 * fillAlpha + b * (1 - fillAlpha);
            alpha = fillAlpha + alpha * (1 - fillAlpha);
        }
        near(actual.red, Math.round(r), 4, message + " red");
        near(actual.green, Math.round(g), 4, message + " green");
        near(actual.blue, Math.round(b), 4, message + " blue/source coordinates");
        near(actual.alpha, Math.round(alpha * 255), 4, message + " alpha");
    }

    private static int[] sceneColor(int x, int yFromTop) {
        return new int[]{32 + x * 160 / (WIDTH - 1), 48 + yFromTop * 128 / (HEIGHT - 1), x < WIDTH / 2 ? 192 : 64};
    }

    private static int createBlurTexture() {
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        for (int row = 0; row < HEIGHT; row++) {
            for (int x = 0; x < WIDTH; x++) {
                int[] color = sceneColor(x, HEIGHT - 1 - row);
                pixels.put((byte) color[0]).put((byte) color[1]).put((byte) color[2]).put((byte) 255);
            }
        }
        pixels.flip();
        return createTexture(pixels);
    }

    private static int createTexture(ByteBuffer pixels) {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, WIDTH, HEIGHT, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        return texture;
    }

    private static void resetTarget(Target target, float dpi) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.framebuffer);
        GL11.glViewport(0, 0, WIDTH, HEIGHT);
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        int[] disabled = {GL11.GL_SCISSOR_TEST, GL11.GL_STENCIL_TEST, GL11.GL_BLEND,
                GL11.GL_ALPHA_TEST, GL11.GL_DEPTH_TEST, GL11.GL_CULL_FACE, GL11.GL_LIGHTING,
                GL11.GL_TEXTURE_2D, GL11.GL_DITHER};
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
        GL11.glOrtho(0, WIDTH / (double) dpi, HEIGHT / (double) dpi, 0, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glColor4f(1, 1, 1, 1);
        GlStateManager.resyncUiState();
    }

    private static Pixel read(int x, int yFromTop) {
        check(x >= 0 && x < WIDTH && yFromTop >= 0 && yFromTop < HEIGHT, "pixel probe fits framebuffer");
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        ByteBuffer pixel = BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(x, HEIGHT - 1 - yFromTop, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
        return new Pixel(pixel.get(0) & 255, pixel.get(1) & 255, pixel.get(2) & 255, pixel.get(3) & 255);
    }

    private static int maxAlpha(int x, int top, int width, int height) {
        ByteBuffer pixels = BufferUtils.createByteBuffer(width * height * 4);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(x, HEIGHT - top - height, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        int peak = 0;
        for (int i = 3; i < pixels.capacity(); i += 4) peak = Math.max(peak, pixels.get(i) & 255);
        return peak;
    }

    private static int pixel(float logical, float dpi) { return (int) Math.floor(logical * dpi); }
    private static void transparent(Pixel pixel, String message) { near(pixel.alpha, 0, 1, message); }
    private static void near(int actual, int expected, int tolerance, String message) {
        check(Math.abs(actual - expected) <= tolerance, message + ": " + actual + " != " + expected);
    }
    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static void savePreview(Target target, TrueTypeFont font) throws IOException {
        resetTarget(target, 1.5F);
        try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, 1.5)) {
            int row = 0;
            for (float presence : new float[]{1, 0.5F, 0.25F}) {
                try (UiDrawContext.Scope card = context.push()) {
                    context.translate(20, 20 + row++ * 100);
                    context.multiplyOpacity(presence);
                    SimpleJelloRenderer.prepareOverlay();
                    SimpleJelloRenderer.drawPanel(0.65F, TargetHudModel.PROGRESS_HEIGHT, true);
                    SimpleJelloRenderer.drawAvatar(() -> {
                        RenderUtil.drawRect2(0, 0, 45, 45, 0xFF4CC2FF);
                        RenderUtil.drawRect2(22, 0, 22, 45, 0xFF164C90);
                    });
                    RenderUtil.drawString(font, 48, 4, "Jello", 0xFFFFFFFF);
                }
            }
        }
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int offset = ((HEIGHT - 1 - y) * WIDTH + x) * 4;
                int argb = (pixels.get(offset + 3) & 255) << 24 | (pixels.get(offset) & 255) << 16
                        | (pixels.get(offset + 1) & 255) << 8 | pixels.get(offset + 2) & 255;
                image.setRGB(x, y, argb);
            }
        }
        Path directory = Path.of("target", "targethud-port-check");
        Files.createDirectories(directory);
        Path output = directory.resolve("simple-jello-production-gpu.png");
        check(ImageIO.write(image, "png", output.toFile()), "GPU preview PNG writer exists");
        System.out.println("Actual GPU readback (synthetic cached scene): " + output.toAbsolutePath());
    }

    private record Pixel(int red, int green, int blue, int alpha) { }
    private static final class ExpectedFailure extends RuntimeException { }

    private record Target(int framebuffer, int texture, int depthStencil) implements AutoCloseable {
        static Target create() {
            int texture = createTexture(null);
            int framebuffer = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                    GL11.GL_TEXTURE_2D, texture, 0);
            int depthStencil = GL30.glGenRenderbuffers();
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depthStencil);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, WIDTH, HEIGHT);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT,
                    GL30.GL_RENDERBUFFER, depthStencil);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE,
                    "complete raw color/depth/stencil target");
            return new Target(framebuffer, texture, depthStencil);
        }
        @Override public void close() {
            GL30.glDeleteFramebuffers(framebuffer);
            GL11.glDeleteTextures(texture);
            GL30.glDeleteRenderbuffers(depthStencil);
        }
    }

    /** Installs only the fields accessed by the production cache-hit sampling route. */
    private static final class Fixture implements AutoCloseable {
        private final Field singleton;
        private final Object previousMinecraft;
        private final GuiManager previousGuiManager;
        private final Framebuffer previousBlur;
        private final Object previousScene;
        private final boolean previousValid;
        private final Object region;
        private final int[] previousBounds = new int[4];
        private final Framebuffer installedBlur;

        Fixture(long window, Target target, int blurTexture) throws ReflectiveOperationException {
            Unsafe unsafe = unsafe();
            singleton = accessible(Minecraft.class, "instance");
            previousMinecraft = singleton.get(null);
            Minecraft minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            MainWindow mainWindow = (MainWindow) unsafe.allocateInstance(MainWindow.class);
            for (String name : new String[]{"width", "framebufferWidth", "scaledWidth"}) {
                accessible(MainWindow.class, name).setInt(mainWindow, WIDTH);
            }
            for (String name : new String[]{"height", "framebufferHeight", "scaledHeight"}) {
                accessible(MainWindow.class, name).setInt(mainWindow, HEIGHT);
            }
            accessible(MainWindow.class, "guiScaleFactor").setDouble(mainWindow, 1.0);
            accessible(MainWindow.class, "handle").setLong(mainWindow, window);
            accessible(Minecraft.class, "mainWindow").set(minecraft, mainWindow);
            accessible(Minecraft.class, "framebuffer").set(minecraft,
                    framebuffer(unsafe, target.framebuffer, target.texture));
            singleton.set(null, minecraft);
            Client client = Client.getInstance();
            previousGuiManager = client.guiManager;
            GuiManager guiManager = (GuiManager) unsafe.allocateInstance(GuiManager.class);
            // Unsafe skips the field initializers; cached sampling requires both blur switches.
            accessible(GuiManager.class, "guiBlur").setBoolean(guiManager, true);
            accessible(GuiManager.class, "hqIngameBlur").setBoolean(guiManager, true);
            client.guiManager = guiManager;
            // Initialize BlurEngine only after Minecraft has a non-null main framebuffer.
            previousBlur = BlurEngine.frameBuff;
            Field scene = accessible(BlurEngine.class, "sceneFramebuffer");
            Field valid = accessible(BlurEngine.class, "sceneValid");
            previousScene = scene.get(null);
            previousValid = valid.getBoolean(null);
            region = accessible(BlurEngine.class, "blurredPixels").get(null);
            String[] names = {"left", "top", "right", "bottom"};
            int[] bounds = {0, 0, WIDTH, HEIGHT};
            for (int i = 0; i < names.length; i++) {
                Field field = accessible(region.getClass(), names[i]);
                previousBounds[i] = field.getInt(region);
                field.setInt(region, bounds[i]);
            }
            installedBlur = framebuffer(unsafe, 0, blurTexture);
            BlurEngine.frameBuff = installedBlur;
            scene.set(null, installedBlur);
            valid.setBoolean(null, true);
            check(Minecraft.getInstance() == minecraft, "Minecraft fixture installed without constructor");
            checkInstalledCoverage();
        }

        void checkInstalledCoverage() {
            check(BlurEngine.frameBuff == installedBlur && BlurEngine.isCoveredPixels(0, 0, WIDTH, HEIGHT),
                    "production sampled blur uses installed current-scene coverage");
        }

        @Override public void close() throws ReflectiveOperationException {
            BlurEngine.frameBuff = previousBlur;
            accessible(BlurEngine.class, "sceneFramebuffer").set(null, previousScene);
            accessible(BlurEngine.class, "sceneValid").setBoolean(null, previousValid);
            String[] names = {"left", "top", "right", "bottom"};
            for (int i = 0; i < names.length; i++) accessible(region.getClass(), names[i]).setInt(region, previousBounds[i]);
            Client.getInstance().guiManager = previousGuiManager;
            singleton.set(null, previousMinecraft);
        }

        private static Framebuffer framebuffer(Unsafe unsafe, int object, int texture) throws ReflectiveOperationException {
            Framebuffer framebuffer = (Framebuffer) unsafe.allocateInstance(Framebuffer.class);
            framebuffer.framebufferWidth = framebuffer.framebufferTextureWidth = WIDTH;
            framebuffer.framebufferHeight = framebuffer.framebufferTextureHeight = HEIGHT;
            framebuffer.framebufferObject = object;
            // Raw Target owns the packed attachment; resetDepthBuffer must not recreate it.
            framebuffer.depthBuffer = -1;
            accessible(Framebuffer.class, "framebufferTexture").setInt(framebuffer, texture);
            return framebuffer;
        }

        private static Unsafe unsafe() throws ReflectiveOperationException {
            Field field = accessible(Unsafe.class, "theUnsafe");
            return (Unsafe) field.get(null);
        }
    }

    private static Field accessible(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
