package com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.musicplayer.elements;

import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.client.render.text.TextLayout;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;

/** A normal child of the music window, so position, clipping, DPI and opacity follow its parent. */
public final class MusicPlayerHeader extends CustomGuiScreen {
    private String title = "Music Player";
    private float scrollProgress;

    public MusicPlayerHeader(CustomGuiScreen parent, int x, int width, int height) {
        super(parent, "musicHeader", x, 0, width, height, ColorHelper.field27961, null, null);
        this.setListening(false);
        this.setReAddChildren(true);
    }

    public void setTitle(String title) {
        this.title = title == null || title.isBlank() ? "Music Player" : title;
    }

    public void setScrollOffset(int offset) {
        this.scrollProgress = Math.max(0F, Math.min(1F, offset / 50F));
    }

    @Override
    public void draw(float opacity) {
        int x = this.getXA();
        int y = this.getYA();
        int width = this.getWidthA();
        int height = this.getHeightA();
        if (width <= 0 || height <= 0) return;
        RenderUtil.startScissor(x, y, x + width, y + height, true);
        try {
            boolean blurred = RenderUtil.drawSampledBlur(x, y, width, height);
            float backgroundOpacity = blurred ? 0.58F + this.scrollProgress * 0.15F : 0.94F;
            RenderUtil.drawRoundedRect(x, y, x + width, y + height,
                    RenderUtil2.applyAlpha(0xFF151515, opacity * backgroundOpacity));
            TextLayout layout = SigmaFont.layout(this.title, 25);
            float titleX = x + Math.max(8F, (width - layout.getAdvance()) / 2F);
            float titleY = y + (height - layout.getHeight()) / 2F;
            // The title is also visible at scroll offset zero; only the backdrop changes with scrolling.
            SigmaFont.draw(this.title, titleX, titleY, 25, RenderUtil2.applyAlpha(0xFFFDFDFD, opacity));
            RenderUtil.drawRoundedRect(x, y + height - 1, x + width, y + height,
                    RenderUtil2.applyAlpha(0xFF000000, opacity * 0.35F));
        } finally {
            RenderUtil.restoreScissor();
        }
    }
}
