package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import org.lwjgl.opengl.GL11;

public class HandShader extends Module {
    private static HandShader instance;

    private final ModeSetting modeSetting;
    private final ColorSetting colorSetting;
    private final ColorSetting outlineColorSetting;

    public HandShader() {
        super(ModuleCategory.RENDER, "HandShader", "Tints your first-person hand and held item");
        this.registerSetting(this.modeSetting = new ModeSetting("Mode", "Fill or outline color", 1, "Fill", "Outline"));
        this.registerSetting(this.colorSetting = new ColorSetting("Fill Color", "The hand fill tint", 0x7000BFFF, true));
        this.registerSetting(this.outlineColorSetting = new ColorSetting("Outline Color", "Used when Mode is Outline", 0xFF00BFFF));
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

        int color = handShader.modeSetting.getCurrentValue().equals("Outline")
                ? handShader.outlineColorSetting.getCurrentValue()
                : handShader.colorSetting.getCurrentValue();

        if ((color >>> 24) <= 0) {
            return;
        }

        bufferIn.finish();

        if (GL11.glGetInteger(GL11.GL_STENCIL_BITS) <= 0) {
            return;
        }

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        RenderSystem.colorMask(false, false, false, false);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        GL11.glStencilMask(0xFF);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
        GL11.glStencilFunc(GL11.GL_ALWAYS, 1, 0x01);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);

        matrixStack.push();
        renderHand(partialTicks, matrixStack, bufferIn, player, combinedLight);
        matrixStack.pop();

        RenderSystem.colorMask(true, true, true, true);
        GL11.glStencilMask(0x00);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        drawMaskedQuad(color, GL11.GL_NOTEQUAL, 0, 0x01);

        GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glStencilMask(0xFF);
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.enableTexture();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableAlphaTest();
    }

    private static void renderHand(float partialTicks, MatrixStack matrixStack, IRenderTypeBuffer.Impl bufferIn,
                                   ClientPlayerEntity player, int combinedLight) {
        mc.gameRenderer.itemRenderer.renderItemInFirstPerson(partialTicks, matrixStack, bufferIn, player, combinedLight);
        bufferIn.finish();
    }

    private static void drawMaskedQuad(int color, int stencilFunc, int reference, int mask) {
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;

        GL11.glStencilFunc(stencilFunc, reference, mask);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.disableTexture();
        RenderSystem.disableAlphaTest();
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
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

        RenderSystem.disableBlend();
        RenderSystem.enableTexture();
        RenderSystem.enableAlphaTest();
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
