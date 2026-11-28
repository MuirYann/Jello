package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import org.lwjgl.opengl.GL11;

public class HandShader extends Module {
    private static HandShader instance;

    private final ModeSetting modeSetting;
    private final ColorSetting colorSetting;
    private final ColorSetting outlineColorSetting;
    private final NumberSetting<Float> lineWidthSetting;

    public HandShader() {
        super(ModuleCategory.RENDER, "HandShader", "Colors and outlines your first-person hand and held item");
        this.registerSetting(this.modeSetting = new ModeSetting("Mode", "Fill, outline, or both", 2, "Fill", "Outline", "Both"));
        this.registerSetting(this.colorSetting = new ColorSetting("Fill Color", "The hand fill tint", 0x7000BFFF, true));
        this.registerSetting(this.outlineColorSetting = new ColorSetting("Outline Color", "The hand outline color", 0xFF00BFFF));
        this.registerSetting(this.lineWidthSetting = new NumberSetting<>("Line Width", "Outline width", 1.5F, 0.5F, 4.0F, 0.5F));
        instance = this;
    }

    public static HandShader getInstance() {
        if (instance == null && Client.getInstance() != null) {
            Module module = Client.getInstance().moduleManager.getModuleByClass(HandShader.class);
            if (module instanceof HandShader) {
                instance = (HandShader) module;
            }
        }
        return instance;
    }

    public static boolean isActive() {
        HandShader handShader = getInstance();
        return handShader != null && handShader.isEnabled();
    }

    public static void renderOverlay(float partialTicks, MatrixStack matrixStack, IRenderTypeBuffer.Impl bufferIn,
                                     ClientPlayerEntity player, int combinedLight) {
        HandShader handShader = getInstance();
        if (handShader == null || !handShader.isEnabled() || player == null || mc.gameRenderer == null) {
            return;
        }

        String mode = handShader.modeSetting.getCurrentValue();
        boolean fill = mode.equals("Fill") || mode.equals("Both");
        boolean outline = mode.equals("Outline") || mode.equals("Both");
        if (!fill && !outline) {
            return;
        }

        bufferIn.finish();

        if (GL11.glGetInteger(GL11.GL_STENCIL_BITS) <= 0) {
            return;
        }

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_STENCIL_BUFFER_BIT | GL11.GL_LINE_BIT);
        GL11.glPushMatrix();

        RenderSystem.disableDepthTest();
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        GL11.glStencilMask(0xFF);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);

        GL11.glColorMask(false, false, false, false);
        GL11.glStencilMask(0x01);
        GL11.glStencilFunc(GL11.GL_ALWAYS, 1, 0x01);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        renderHand(partialTicks, matrixStack, bufferIn, player, combinedLight);

        if (outline) {
            float pixels = handShader.lineWidthSetting.getCurrentValue();
            GL11.glStencilMask(0x02);
            GL11.glStencilFunc(GL11.GL_ALWAYS, 2, 0x02);
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);

            drawShifted(pixels, 0.0F, partialTicks, matrixStack, bufferIn, player, combinedLight);
            drawShifted(-pixels, 0.0F, partialTicks, matrixStack, bufferIn, player, combinedLight);
            drawShifted(0.0F, pixels, partialTicks, matrixStack, bufferIn, player, combinedLight);
            drawShifted(0.0F, -pixels, partialTicks, matrixStack, bufferIn, player, combinedLight);
        }

        GL11.glColorMask(true, true, true, true);
        GL11.glStencilMask(0xFF);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);

        if (fill) {
            drawMaskedQuad(handShader.colorSetting.getCurrentValue(), GL11.GL_NOTEQUAL, 0, 0x01);
        }
        if (outline) {
            drawMaskedQuad(handShader.outlineColorSetting.getCurrentValue(), GL11.GL_EQUAL, 2, 0x03);
        }

        GL11.glStencilMask(0xFF);
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableDepthTest();
        GL11.glEnable(GL11.GL_DEPTH_TEST);

        GL11.glPopMatrix();
        GL11.glPopAttrib();
    }

    private static void renderHand(float partialTicks, MatrixStack matrixStack, IRenderTypeBuffer.Impl bufferIn,
                                   ClientPlayerEntity player, int combinedLight) {
        mc.gameRenderer.itemRenderer.renderItemInFirstPerson(partialTicks, matrixStack, bufferIn, player, combinedLight);
        bufferIn.finish();
    }

    private static void drawShifted(float pixelsX, float pixelsY, float partialTicks, MatrixStack matrixStack,
                                    IRenderTypeBuffer.Impl bufferIn, ClientPlayerEntity player, int combinedLight) {
        Minecraft minecraft = Minecraft.getInstance();
        float frameWidth = (float) minecraft.getFramebuffer().framebufferWidth;
        float frameHeight = (float) minecraft.getFramebuffer().framebufferHeight;

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glTranslatef(2.0F * pixelsX / frameWidth, 2.0F * pixelsY / frameHeight, 0.0F);
        renderHand(partialTicks, matrixStack, bufferIn, player, combinedLight);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
    }

    private static void drawMaskedQuad(int color, int stencilFunc, int reference, int mask) {
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        if (alpha <= 0.0F) {
            return;
        }

        GL11.glStencilFunc(stencilFunc, reference, mask);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(red, green, blue, alpha);
        RenderSystem.color4f(red, green, blue, alpha);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();

        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex3f(-1.0F, -1.0F, 0.0F);
        GL11.glVertex3f(1.0F, -1.0F, 0.0F);
        GL11.glVertex3f(1.0F, 1.0F, 0.0F);
        GL11.glVertex3f(-1.0F, 1.0F, 0.0F);
        GL11.glEnd();

        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();

        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
