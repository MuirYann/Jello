package com.mentalfrostbyte.jello.util.game.render;

import com.google.gson.JsonSyntaxException;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.util.game.render.shader.SigmaBlurShader;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.client.shader.Shader;
import net.minecraft.client.shader.ShaderGroup;
import net.minecraft.network.play.server.SCloseWindowPacket;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.io.IOException;
import java.nio.IntBuffer;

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
    private static int blurredPixelLeft;
    private static int blurredPixelTop;
    private static int blurredPixelRight;
    private static int blurredPixelBottom;
    private static Framebuffer sceneFramebuffer;
    private static boolean sceneValid;
    private static final int COVER_MARGIN = 10;

    public static boolean isCoveredPixels(int x, int y, int width, int height) {
        if (frameBuff == null || width <= 0 || height <= 0) {
            return false;
        }

        return x >= blurredPixelLeft - 1 && y >= blurredPixelTop - 1
                && x + width <= blurredPixelRight + 1 && y + height <= blurredPixelBottom + 1;
    }

    private static boolean ensureShader() {
        if (frameBuff != null) {
            return true;
        }

        Minecraft client = Minecraft.getInstance();

        try {
            blurShader = new ShaderGroup(client.getTextureManager(), new SigmaBlurShader(), client.getFramebuffer(), new ResourceLocation("jelloblur"));
            blurShader.createBindFramebuffers(client.getFramebuffer().framebufferWidth, client.getFramebuffer().framebufferHeight);
            blurShader.listShaders.get(0).getShaderManager().getShaderUniform("Radius").set(35.0F);
            blurShader.listShaders.get(1).getShaderManager().getShaderUniform("Radius").set(35.0F);
            frameBuff = blurShader.getFramebuffer("jello");
            frameBuff2 = blurShader.getFramebuffer("jelloswap");
            return true;
        } catch (IOException | JsonSyntaxException exc) {
            exc.printStackTrace();
            return false;
        }
    }

    public static void captureScene() {
        if (!Client.getInstance().guiManager.getHqIngameBlur() || !ensureShader()) {
            sceneValid = false;
            return;
        }

        Minecraft client = Minecraft.getInstance();
        int width = client.getFramebuffer().framebufferWidth;
        int height = client.getFramebuffer().framebufferHeight;

        if (sceneFramebuffer == null) {
            sceneFramebuffer = new Framebuffer(width, height, true, Minecraft.IS_RUNNING_ON_MAC);
        } else if (sceneFramebuffer.framebufferWidth != width || sceneFramebuffer.framebufferHeight != height) {
            sceneFramebuffer.createBuffers(width, height, Minecraft.IS_RUNNING_ON_MAC);
        }

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();

        sceneFramebuffer.bindFramebuffer(false);
        client.getFramebuffer().framebufferRender(width, height);
        client.getFramebuffer().bindFramebuffer(true);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableTexture();
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        sceneValid = true;
    }

    public static void blurNow(int pixelX, int pixelY, int pixelWidth, int pixelHeight) {
        if (pixelWidth <= 0 || pixelHeight <= 0 || !ensureShader()) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        int framebufferWidth = client.getFramebuffer().framebufferWidth;
        int framebufferHeight = client.getFramebuffer().framebufferHeight;

        if (frameBuff.framebufferWidth != framebufferWidth || frameBuff.framebufferHeight != framebufferHeight) {
            blurShader.createBindFramebuffers(framebufferWidth, framebufferHeight);
        }

        int scissorX = Math.max(0, pixelX);
        int scissorY = Math.max(0, pixelY);
        int scissorWidth = Math.min(pixelWidth, framebufferWidth - scissorX);
        int scissorHeight = Math.min(pixelHeight, framebufferHeight - scissorY);
        if (scissorWidth <= 0 || scissorHeight <= 0) {
            return;
        }

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();

        RenderUtil.clearScissor();
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(scissorX, framebufferHeight - scissorY - scissorHeight, scissorWidth, scissorHeight);

        RenderSystem.disableBlend();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        RenderSystem.matrixMode(GL11.GL_PROJECTION);
        RenderSystem.loadIdentity();
        RenderSystem.ortho(
                0.0,
                (double) client.mainWindow.getFramebufferWidth() / client.mainWindow.getGuiScaleFactor(),
                (double) client.mainWindow.getFramebufferHeight() / client.mainWindow.getGuiScaleFactor(),
                0.0,
                1000.0,
                3000.0
        );
        RenderSystem.matrixMode(GL11.GL_MODELVIEW);
        RenderSystem.loadIdentity();
        RenderSystem.translatef(0.0F, 0.0F, -2000.0F);
        GL11.glScaled(
                1.0 / client.mainWindow.getGuiScaleFactor() * (double) GuiManager.scaleFactor,
                1.0 / client.mainWindow.getGuiScaleFactor() * (double) GuiManager.scaleFactor,
                1.0
        );

        Shader firstPass = blurShader.listShaders.get(0);
        Framebuffer originalSource = firstPass.framebufferIn;
        if (sceneValid && sceneFramebuffer != null) {
            firstPass.setFramebufferIn(sceneFramebuffer);
        }

        blurShader.render(client.timer.renderPartialTicks);

        if (sceneValid && sceneFramebuffer != null) {
            firstPass.setFramebufferIn(originalSource);
        }

        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        frameBuff.bindFramebuffer(true);
        client.getFramebuffer().bindFramebuffer(true);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableTexture();
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glEnable(GL11.GL_ALPHA_TEST);

        blurredPixelLeft = scissorX;
        blurredPixelTop = scissorY;
        blurredPixelRight = scissorX + scissorWidth;
        blurredPixelBottom = scissorY + scissorHeight;
    }

    public static boolean isCovered(int x, int y, int width, int height) {
        if (frameBuff == null || width <= 0 || height <= 0) {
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
        frameBuffWidth = Math.min(var0, frameBuffWidth);
        frameBuffHeight = Math.min(var1, frameBuffHeight);
        screenWidth = Math.max(var0 + var2, screenWidth);
        screenHeight = Math.max(var1 + var3, screenHeight);
    }

    @EventTarget
    public void onReceivePacket(EventReceivePacket event) {
        if (event.packet instanceof SCloseWindowPacket) {
            RenderUtil2.resetShaders();
        }
    }

    @EventTarget
    @LowestPriority
    public void on3DRender(EventRender3D event) {
        if (Client.getInstance().guiManager.getHqIngameBlur() && frameBuffWidth < screenWidth && frameBuffHeight < screenHeight) {
            if (frameBuff == null) {
                try {
                    blurShader = new ShaderGroup(mc.getTextureManager(), new SigmaBlurShader(), mc.getFramebuffer(), new ResourceLocation("jelloblur"));
                    blurShader.createBindFramebuffers(mc.getFramebuffer().framebufferWidth, mc.getFramebuffer().framebufferHeight);
                    blurShader.listShaders.get(0).getShaderManager().getShaderUniform("Radius").set(35.0F);
                    blurShader.listShaders.get(1).getShaderManager().getShaderUniform("Radius").set(35.0F);
                    frameBuff = blurShader.getFramebuffer("jello");
                    frameBuff2 = blurShader.getFramebuffer("jelloswap");
                } catch (IOException | JsonSyntaxException exc) {
                    exc.printStackTrace();
                }
            }

            if (frameBuff.framebufferHeight != mc.getFramebuffer().framebufferHeight || frameBuff.framebufferWidth != mc.getFramebuffer().framebufferWidth) {
                blurShader.createBindFramebuffers(mc.getFramebuffer().framebufferWidth, mc.getFramebuffer().framebufferHeight);
            }

            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
            RenderSystem.enableBlend();
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            RenderUtil.clearScissor();
            RenderSystem.disableBlend();
            frameBuff.framebufferClear(true);
            frameBuff2.framebufferClear(true);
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
            GL11.glScaled(1.0 / mc.mainWindow.getGuiScaleFactor() * (double) GuiManager.scaleFactor, 1.0 / mc.mainWindow.getGuiScaleFactor() * (double) GuiManager.scaleFactor, 1.0);
            int var4 = 35;
            int regionLeft = Math.max(0, frameBuffWidth - COVER_MARGIN);
            int regionTop = Math.max(0, frameBuffHeight - var4 - COVER_MARGIN);
            int regionRight = screenWidth + COVER_MARGIN;
            int regionBottom = screenHeight + var4 + COVER_MARGIN;
            RenderUtil.drawBlurredBackground(regionLeft, regionTop, regionRight, regionBottom);
            blurShader.render(mc.timer.renderPartialTicks);
            IntBuffer scissorBox = BufferUtils.createIntBuffer(16);
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissorBox);
            blurredPixelLeft = scissorBox.get(0);
            blurredPixelTop = mc.getFramebuffer().framebufferHeight - scissorBox.get(1) - scissorBox.get(3);
            blurredPixelRight = blurredPixelLeft + scissorBox.get(2);
            blurredPixelBottom = blurredPixelTop + scissorBox.get(3);
            RenderUtil.restoreScissor();
            blurredLeft = regionLeft;
            blurredTop = regionTop;
            blurredRight = regionRight;
            blurredBottom = regionBottom;
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            frameBuff.bindFramebuffer(true);
            mc.getFramebuffer().bindFramebuffer(true);
        }

        captureScene();
        frameBuffWidth = mc.getFramebuffer().framebufferWidth;
        frameBuffHeight = mc.getFramebuffer().framebufferHeight;
        screenWidth = 0;
        screenHeight = 0;
    }

    public static void endBlur() {
        if (frameBuff != null) {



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
                    1.0 / mc.mainWindow.getGuiScaleFactor() * (double) GuiManager.scaleFactor,
                    1.0 / mc.mainWindow.getGuiScaleFactor() * (double) GuiManager.scaleFactor,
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
