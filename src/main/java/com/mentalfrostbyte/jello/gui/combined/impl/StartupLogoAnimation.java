package com.mentalfrostbyte.jello.gui.combined.impl;

import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.client.render.ui.UiColors;
import com.mentalfrostbyte.jello.util.game.render.SafeTextureUploader;
import org.newdawn.slick.opengl.Texture;

/** A one-shot, elapsed-time startup wordmark. Coordinates use the original logo's canvas. */
final class StartupLogoAnimation {
    static final long S_MOVE_START = 200L;
    static final long S_MOVE_END = 680L;
    static final long SIGMA_END = 1320L;
    static final long PRODUCTION_START = 1440L;
    static final long PRODUCTION_END = 2160L;
    static final long RETRACT_START = 2480L;
    static final long RETRACT_END = 3040L;
    static final long DURATION = 3200L;

    private static final float S_LEFT = 11;
    private static final float S_RIGHT = 115;
    private static final float P_LEFT = 656;
    private static final float P_RIGHT = 702;
    private static final float PROD_RIGHT = 896;
    private static final float PRODUCTION_RIGHT = 1271;
    private static final char[] MAIN = {'I', 'G', 'M', 'A'};
    private static final float[] MAIN_X = {136, 182, 351, 517};
    private static final char[] PRODUCTION_TAIL = {'r', 'o', 'd', 'u', 'c', 't', 'i', 'o', 'n'};
    private static final float[] PRODUCTION_X = {709, 761, 839, 908, 974, 1055, 1115, 1133, 1214};
    private static Texture atlas;

    private StartupLogoAnimation() { }

    static void draw(float x, float y, float width, float height, float screenRight, int color, long elapsed) {
        if (atlas == null) {
            atlas = SafeTextureUploader.upload("sigma-startup-code-glyphs", StartupLogoArtwork.createAtlas(), false);
        }
        Frame frame = sample(elapsed);
        float scaleX = width / StartupLogoArtwork.WIDTH;
        float scaleY = height / StartupLogoArtwork.HEIGHT;

        // The moving strip is clipped at S, so nothing can enter from the screen's left edge.
        float mainOffset = -(651 - S_RIGHT) * (1 - frame.sigmaSlide);
        for (int i = 0; i < MAIN.length; i++) {
            drawGlyph(MAIN[i], MAIN_X[i] + mainOffset, x, y, scaleX, scaleY, S_RIGHT, 651, color);
        }
        float centeredS = (StartupLogoArtwork.WIDTH - StartupLogoArtwork.get('S').width) * 0.5F;
        float sPosition = S_LEFT + (centeredS - S_LEFT) * (1 - frame.sMove);
        drawGlyph('S', sPosition, x, y, scaleX, scaleY, -Float.MAX_VALUE, Float.MAX_VALUE, color);

        if (frame.productionOpacity > 0) {
            // Keep P anchored at its original position, including on a narrow window.
            float pScreenX = x + P_LEFT * scaleX;
            float productionScale = Math.min(scaleX, Math.max(0, screenRight - pScreenX) / (PRODUCTION_RIGHT - P_LEFT));
            float productionScaleY = scaleY * (productionScale / scaleX);
            float productionOrigin = pScreenX - P_LEFT * productionScale;
            int productionColor = UiColors.multiplyAlpha(color, frame.productionOpacity);
            drawGlyph('p', P_LEFT, productionOrigin, y, productionScale, productionScaleY, P_LEFT, P_RIGHT, productionColor);
            float tailOffset = -(PRODUCTION_RIGHT - P_RIGHT) * (1 - frame.productionSlide);
            for (int i = 0; i < PRODUCTION_TAIL.length; i++) {
                drawGlyph(PRODUCTION_TAIL[i], PRODUCTION_X[i] + tailOffset,
                        productionOrigin, y, productionScale, productionScaleY,
                        P_RIGHT, frame.productionRight, productionColor);
            }
        }
    }

    private static void drawGlyph(char character, float position, float x, float y, float scaleX, float scaleY,
                                  float clipLeft, float clipRight, int color) {
        StartupLogoArtwork.Glyph glyph = StartupLogoArtwork.get(character);
        float left = Math.max(0, clipLeft - position);
        float right = Math.min(glyph.width, clipRight - position);
        if (right <= left || scaleX <= 0 || scaleY <= 0) return;
        RenderUtil.drawImage(x + (position + left) * scaleX, y, (right - left) * scaleX,
                StartupLogoArtwork.HEIGHT * scaleY, atlas, color,
                glyph.atlasX + left, glyph.atlasY, right - left, StartupLogoArtwork.HEIGHT);
    }

    static Frame sample(long elapsed) {
        float sMove = ease(elapsed, S_MOVE_START, S_MOVE_END);
        float sigmaSlide = ease(elapsed, S_MOVE_END, SIGMA_END);
        float productionOpacity = ease(elapsed, PRODUCTION_START, PRODUCTION_START + 120);
        float productionSlide = ease(elapsed, PRODUCTION_START + 120, PRODUCTION_END);
        float retract = ease(elapsed, RETRACT_START, RETRACT_END);
        return new Frame(sMove, sigmaSlide, productionOpacity, productionSlide,
                PRODUCTION_RIGHT + (PROD_RIGHT - PRODUCTION_RIGHT) * retract);
    }

    private static float ease(long elapsed, long start, long end) {
        if (elapsed <= start) return 0;
        if (elapsed >= end) return 1;
        float t = (float) (elapsed - start) / (end - start);
        // Cubic ease-in-out gives every phase a slower start and finish, with a faster middle.
        if (t < 0.5F) return 4.0F * t * t * t;
        float remaining = 1.0F - t;
        return 1.0F - 4.0F * remaining * remaining * remaining;
    }

    static void release() {
        if (atlas != null) {
            atlas.release();
            atlas = null;
        }
    }

    static final class Frame {
        final float sMove;
        final float sigmaSlide;
        final float productionOpacity;
        final float productionSlide;
        final float productionRight;

        Frame(float sMove, float sigmaSlide, float productionOpacity, float productionSlide, float productionRight) {
            this.sMove = sMove;
            this.sigmaSlide = sigmaSlide;
            this.productionOpacity = productionOpacity;
            this.productionSlide = productionSlide;
            this.productionRight = productionRight;
        }
    }
}
