package com.mentalfrostbyte.jello.util.game.render;

import com.google.gson.JsonSyntaxException;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.util.game.render.shader.SigmaBlurShader;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.client.shader.Shader;
import net.minecraft.client.shader.ShaderGroup;
import net.minecraft.client.shader.FramebufferConstants;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import net.optifine.render.GlAlphaState;
import net.optifine.render.GlBlendState;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.io.IOException;

public class BlurEngine {
    private static final Minecraft mc = Minecraft.getInstance();
    private static ShaderGroup blurShader;
    public static Framebuffer frameBuff;
    public static Framebuffer frameBuff2;
    public static int frameBuffWidth = mc.getFramebuffer().framebufferWidth;
    public static int frameBuffHeight = mc.getFramebuffer().framebufferHeight;
    public static int screenWidth = 0;
    public static int screenHeight = 0;
    public static int blurredLeft;
    public static int blurredTop;
    public static int blurredRight;
    public static int blurredBottom;
    private static final BlurRegion blurredPixels = new BlurRegion();
    private static final BlurRegion requestedPixels = new BlurRegion();
    private static final BlurRegion legacyPixels = new BlurRegion();
    private static Framebuffer sceneFramebuffer;
    private static boolean sceneValid;
    private static final int BLUR_RADIUS = 35;
    private static final int COVER_MARGIN = 10;

    public static boolean isEnabled() {
        GuiManager manager = Client.getInstance().guiManager;
        return manager != null && manager.getHqIngameBlur();
    }

    public static void invalidateScene() {
        sceneValid = false;
        blurredPixels.invalidate();
        blurredLeft = blurredTop = blurredRight = blurredBottom = 0;
    }

    public static boolean isCoveredPixels(int x, int y, int width, int height) {
        return isEnabled() && frameBuff != null && sceneValid && sceneFramebuffer != null
                && frameBuff.framebufferWidth == mc.getFramebuffer().framebufferWidth
                && frameBuff.framebufferHeight == mc.getFramebuffer().framebufferHeight
                && sceneFramebuffer.framebufferWidth == frameBuff.framebufferWidth
                && sceneFramebuffer.framebufferHeight == frameBuff.framebufferHeight
                && blurredPixels.covers(x, y, width, height);
    }

    private static boolean ensureShader() {
        if (frameBuff != null) {
            return true;
        }

        Minecraft client = Minecraft.getInstance();

        try {
            blurShader = new ShaderGroup(client.getTextureManager(), new SigmaBlurShader(), client.getFramebuffer(), new ResourceLocation("jelloblur"));
            blurShader.createBindFramebuffers(client.getFramebuffer().framebufferWidth, client.getFramebuffer().framebufferHeight);
            blurShader.listShaders.get(0).getShaderManager().getShaderUniform("Radius").set((float) BLUR_RADIUS);
            blurShader.listShaders.get(1).getShaderManager().getShaderUniform("Radius").set((float) BLUR_RADIUS);
            frameBuff = blurShader.getFramebuffer("jello");
            frameBuff2 = blurShader.getFramebuffer("jelloswap");
            return true;
        } catch (IOException | JsonSyntaxException exc) {
            exc.printStackTrace();
            return false;
        }
    }

    public static void captureScene() {
        invalidateScene();
        if (!isEnabled()) {
            return;
        }

        Framebuffer source = mc.getFramebuffer();
        int width = source.framebufferWidth;
        int height = source.framebufferHeight;
        int framebuffer = GL11.glGetInteger(36006);
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(activeTexture);
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        boolean depthEnabled = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        try {
            if (!ensureShader()) {
                return;
            }
            if (sceneFramebuffer == null) {
                sceneFramebuffer = new Framebuffer(width, height, false, Minecraft.IS_RUNNING_ON_MAC);
            } else if (sceneFramebuffer.framebufferWidth != width || sceneFramebuffer.framebufferHeight != height) {
                sceneFramebuffer.resize(width, height, Minecraft.IS_RUNNING_ON_MAC);
            }

            // Copy color only. Drawing a fullscreen quad here changed alpha/depth state
            // and allocated a depth attachment that no blur pass ever used.
            source.bindFramebuffer(false);
            sceneFramebuffer.bindFramebufferTexture();
            GlStateManager.copySubImage(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
            sceneValid = true;
        } finally {
            RenderSystem.activeTexture(activeTexture);
            GlStateManager.bindTexture(0);
            GlStateManager.bindTexture(previousTexture);
            GlStateManager.bindFramebuffer(FramebufferConstants.GL_FRAMEBUFFER, framebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            RenderSystem.enableDepthTest();
            if (!depthEnabled) {
                RenderSystem.disableDepthTest();
            }
        }
    }

    public static void blurNow(int pixelX, int pixelY, int pixelWidth, int pixelHeight) {
        if (!isEnabled()) {
            invalidateScene();
            return;
        }
        if (pixelWidth <= 0 || pixelHeight <= 0) {
            return;
        }
        if (!sceneValid || frameBuff == null || sceneFramebuffer == null
                || sceneFramebuffer.framebufferWidth != mc.getFramebuffer().framebufferWidth
                || sceneFramebuffer.framebufferHeight != mc.getFramebuffer().framebufferHeight) {
            captureScene();
        }
        if (!sceneValid) {
            return;
        }

        int framebufferWidth = mc.getFramebuffer().framebufferWidth;
        int framebufferHeight = mc.getFramebuffer().framebufferHeight;
        if (!requestedPixels.set(pixelX, pixelY, pixelWidth, pixelHeight, framebufferWidth, framebufferHeight)) {
            return;
        }

        boolean scissorEnabled = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int[] scissor = new int[4];
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor);
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        int framebuffer = GL11.glGetInteger(36006); // GL_FRAMEBUFFER_BINDING, including EXT FBOs
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(activeTexture);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        boolean textureEnabled = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        boolean depthEnabled = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunction = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        GlAlphaState alpha = new GlAlphaState(GL11.glIsEnabled(GL11.GL_ALPHA_TEST),
                GL11.glGetInteger(GL11.GL_ALPHA_TEST_FUNC), GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF));
        GlBlendState blend = new GlBlendState(GL11.glIsEnabled(GL11.GL_BLEND),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA));
        Shader firstPass = blurShader.listShaders.get(0);
        Framebuffer originalSource = firstPass.framebufferIn;

        try {
            if (frameBuff.framebufferWidth != framebufferWidth || frameBuff.framebufferHeight != framebufferHeight) {
                blurShader.createBindFramebuffers(framebufferWidth, framebufferHeight);
                blurredPixels.invalidate();
            }

            // Synchronize legacy raw GL callers with Minecraft's state cache.
            RenderSystem.enableDepthTest();
            RenderSystem.disableDepthTest();
            RenderSystem.enableAlphaTest();
            RenderSystem.disableAlphaTest();
            RenderSystem.enableBlend();
            RenderSystem.disableBlend();
            RenderSystem.depthMask(false);
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            firstPass.setFramebufferIn(sceneFramebuffer);

            // The vertical pass samples neighboring rows from the horizontal pass.
            // Those rows must be rendered this frame too, rather than read from old regions.
            int firstTop = requestedPixels.firstPassTop(BLUR_RADIUS + 1);
            int firstBottom = requestedPixels.firstPassBottom(BLUR_RADIUS + 1, framebufferHeight);
            GL11.glScissor(requestedPixels.left, framebufferHeight - firstBottom,
                    requestedPixels.right - requestedPixels.left, firstBottom - firstTop);
            firstPass.render(mc.timer.renderPartialTicks);

            GL11.glScissor(requestedPixels.left, framebufferHeight - requestedPixels.bottom,
                    requestedPixels.right - requestedPixels.left, requestedPixels.bottom - requestedPixels.top);
            blurShader.listShaders.get(1).render(mc.timer.renderPartialTicks);
            blurredPixels.set(requestedPixels.left, requestedPixels.top,
                    requestedPixels.right - requestedPixels.left, requestedPixels.bottom - requestedPixels.top,
                    framebufferWidth, framebufferHeight);
        } finally {
            firstPass.setFramebufferIn(originalSource);
            GlStateManager.bindFramebuffer(FramebufferConstants.GL_FRAMEBUFFER, framebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            GlStateManager.bindTexture(0);
            GlStateManager.bindTexture(texture);
            RenderSystem.enableTexture();
            if (!textureEnabled) {
                RenderSystem.disableTexture();
            }
            RenderSystem.activeTexture(activeTexture);
            GL11.glScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
            if (scissorEnabled) {
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
            } else {
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
            }
            RenderSystem.depthFunc(depthFunction);
            RenderSystem.depthMask(depthMask);
            if (depthEnabled) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            GlStateManager.setAlphaState(alpha);
            GlStateManager.setBlendState(blend);
            RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    public static boolean isCovered(int x, int y, int width, int height) {
        if (!isEnabled() || !sceneValid || frameBuff == null || width <= 0 || height <= 0) {
            return false;
        }

        return x >= blurredLeft - 1 && y >= blurredTop - 1
                && x + width <= blurredRight + 1 && y + height <= blurredBottom + 1;
    }

    public static boolean isCovered(float x, float y, float width, float height) {
        return isCovered((int) Math.floor(x), (int) Math.floor(y),
                (int) Math.ceil(width), (int) Math.ceil(height));
    }

    public void init() {
        EventBus.register(this);
    }

    public static void drawBlur(int var0, int var1, int var2, int var3) {
        if (!isEnabled()) return;
        frameBuffWidth = Math.min(var0, frameBuffWidth);
        frameBuffHeight = Math.min(var1, frameBuffHeight);
        screenWidth = Math.max(var0 + var2, screenWidth);
        screenHeight = Math.max(var1 + var3, screenHeight);
    }

    @EventTarget
    @LowestPriority
    public void on3DRender(EventRender3D event) {
        // Coverage is invalid after every new scene, even when no legacy HUD queued a region.
        captureScene();
        if (sceneValid && frameBuffWidth < screenWidth && frameBuffHeight < screenHeight) {
            int regionLeft = Math.max(0, frameBuffWidth - COVER_MARGIN);
            int regionTop = Math.max(0, frameBuffHeight - COVER_MARGIN);
            int regionRight = screenWidth + COVER_MARGIN;
            int regionBottom = screenHeight + COVER_MARGIN;
            float scale = GuiManager.getRenderScaleFactor();
            int pixelLeft = (int) Math.floor(regionLeft * scale);
            int pixelTop = (int) Math.floor(regionTop * scale);
            int pixelRight = (int) Math.ceil(regionRight * scale);
            int pixelBottom = (int) Math.ceil(regionBottom * scale);
            blurNow(pixelLeft, pixelTop, pixelRight - pixelLeft, pixelBottom - pixelTop);
            blurredLeft = regionLeft;
            blurredTop = regionTop;
            blurredRight = regionRight;
            blurredBottom = regionBottom;
        }

        frameBuffWidth = mc.getFramebuffer().framebufferWidth;
        frameBuffHeight = mc.getFramebuffer().framebufferHeight;
        screenWidth = 0;
        screenHeight = 0;
    }

    public static void endBlur() {
        if (!isEnabled()) {
            return;
        }
        int framebufferWidth = mc.getFramebuffer().framebufferWidth;
        int framebufferHeight = mc.getFramebuffer().framebufferHeight;
        int[] scissor = new int[]{0, 0, framebufferWidth, framebufferHeight};
        if (GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)) {
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor);
        }
        if (!legacyPixels.set(scissor[0], framebufferHeight - scissor[1] - scissor[3], scissor[2], scissor[3],
                framebufferWidth, framebufferHeight)) {
            return;
        }
        int width = legacyPixels.right - legacyPixels.left;
        int height = legacyPixels.bottom - legacyPixels.top;
        if (!isCoveredPixels(legacyPixels.left, legacyPixels.top, width, height)) {
            blurNow(legacyPixels.left, legacyPixels.top, width, height);
        }
        if (isCoveredPixels(legacyPixels.left, legacyPixels.top, width, height)) {
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPushMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPushMatrix();

            GL11.glPushMatrix();
            frameBuff.bindFramebufferTexture();
            frameBuff.framebufferRender(mc.getFramebuffer().framebufferWidth, mc.getFramebuffer().framebufferHeight);
            GL11.glPopMatrix();
            RenderSystem.clear(256, Minecraft.IS_RUNNING_ON_MAC);
            RenderSystem.matrixMode(GL11.GL_PROJECTION);
            RenderSystem.loadIdentity();
            RenderSystem.ortho(
                    0.0,
                    (double) mc.mainWindow.getFramebufferWidth() / mc.mainWindow.getGuiScaleFactor(),
                    (double) mc.mainWindow.getFramebufferHeight() / mc.mainWindow.getGuiScaleFactor(),
                    0.0,
                    1000.0,
                    3000.0
            );
            RenderSystem.matrixMode(GL11.GL_MODELVIEW);
            RenderSystem.loadIdentity();
            RenderSystem.translatef(0.0F, 0.0F, -2000.0F);
            GL11.glScaled(
                    1.0 / mc.mainWindow.getGuiScaleFactor() * (double) GuiManager.getRenderScaleFactor(),
                    1.0 / mc.mainWindow.getGuiScaleFactor() * (double) GuiManager.getRenderScaleFactor(),
                    1.0
            );
            mc.getFramebuffer().bindFramebuffer(true);

            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
        }
    }
}
