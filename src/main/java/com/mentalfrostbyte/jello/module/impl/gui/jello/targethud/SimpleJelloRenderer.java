package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.RenderShapeMode;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/** The Simple Jello card surface. Caller supplies position, scale and inherited opacity. */
public final class SimpleJelloRenderer {
    public static final int AVATAR_SIZE = 35;
    public static final int AVATAR_PAD = 5;
    private static final float CORNER_RADIUS = 4.0F;

    private SimpleJelloRenderer() { }

    public static void drawPanel(float healthRatio, int extra, boolean useBlur) {
        int height = TargetHudModel.CARD_HEIGHT + Math.max(0, Math.min(TargetHudModel.PROGRESS_HEIGHT, extra));
        float ratio = Float.isFinite(healthRatio) ? Math.max(0.0F, Math.min(1.0F, healthRatio)) : 0.0F;
        RenderUtil.beginStencilWrite();
        try {
            RenderUtil.drawRoundedRect(0.0F, 0.0F, TargetHudModel.CARD_WIDTH, height,
                    CORNER_RADIUS, 0xFFFFFFFF);
            RenderUtil.configureStencilTest(RenderShapeMode.FILLED);
            prepareOverlay();
            boolean blurred = useBlur && RenderUtil.drawSampledBlur(0, 0, TargetHudModel.CARD_WIDTH, height);
            prepareOverlay();
            RenderUtil.drawRect2(0.0F, 0.0F, TargetHudModel.CARD_WIDTH, height,
                    blurred ? 0xB314141F : 0xED14141F);
            // Elara's default theme uses a translucent white fill over the entire card.
            if (ratio > 0.0F) {
                RenderUtil.drawRoundedRect(0.0F, 0.0F, TargetHudModel.CARD_WIDTH * ratio, height,
                        CORNER_RADIUS, 0x96FFFFFF);
            }
        } finally {
            RenderUtil.endStencilWrite();
            prepareOverlay();
        }
    }

    public static void drawAvatar(Runnable drawContents) {
        RenderUtil.beginStencilWrite();
        try {
            RenderUtil.drawRoundedRect(AVATAR_PAD, AVATAR_PAD, AVATAR_SIZE, AVATAR_SIZE,
                    AVATAR_SIZE * 0.22F, 0xFFFFFFFF);
            RenderUtil.configureStencilTest(RenderShapeMode.FILLED);
            prepareOverlay();
            drawContents.run();
        } finally {
            RenderUtil.endStencilWrite();
            prepareOverlay();
        }
    }

    public static void prepareOverlay() {
        GL20.glUseProgram(0);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        RenderSystem.disableCull();
        RenderSystem.disableLighting();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        // The legacy stencil helper changes this through raw GL, outside the state cache.
        GL11.glDepthMask(false);
        RenderSystem.disableAlphaTest();
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        RenderSystem.enableBlend();
        GL11.glEnable(GL11.GL_BLEND);
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableTexture();
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
