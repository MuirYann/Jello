package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;

/** The original notification-style Jello surface, with its separate health bar. */
public final class NormalJelloRenderer {
    private NormalJelloRenderer() { }

    public static void drawPanel(int extra, boolean useBlur) {
        int width = TargetHudStyle.NORMAL.width();
        int height = TargetHudStyle.NORMAL.height()
                + Math.max(0, Math.min(TargetHudModel.PROGRESS_HEIGHT, extra));
        boolean blurred = useBlur && RenderUtil.drawSampledBlur(0, 0, width, height);
        SimpleJelloRenderer.prepareOverlay();
        RenderUtil.drawRect2(0.0F, 0.0F, width, height,
                RenderUtil2.applyAlpha(0xF214141F, blurred ? 0.52F : 0.93F));
        RenderUtil.drawRect2(0.0F, 0.0F, width, 1.0F, 0x13FFFFFF);
        RenderUtil.drawRect2(0.0F, height - 1.0F, width, 1.0F, 0x13FFFFFF);
    }

    public static void drawHealth(float healthRatio) {
        float ratio = Float.isFinite(healthRatio) ? Math.max(0.0F, Math.min(1.0F, healthRatio)) : 0.0F;
        int color = ratio > 0.5F ? 0xFF57D98B : ratio > 0.25F ? 0xFFF2C14E : 0xFFE05A5A;
        int width = TargetHudStyle.NORMAL.width() - 64;
        RenderUtil.drawRect2(56.0F, 50.0F, width, 5.0F, 0xFF292933);
        RenderUtil.drawRect2(56.0F, 50.0F, width * ratio, 5.0F, color);
    }
}
