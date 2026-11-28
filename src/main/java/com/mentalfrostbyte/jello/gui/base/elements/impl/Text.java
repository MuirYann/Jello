package com.mentalfrostbyte.jello.gui.base.elements.impl;

import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.combined.AnimatedIconPanel;
import com.mentalfrostbyte.jello.util.client.render.FontSizeAdjust;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.TrueTypeFont;

public class Text extends AnimatedIconPanel {
    public static ColorHelper defaultColorHelper = new ColorHelper(
            ClientColors.DEEP_TEAL.getColor(),
            ClientColors.DEEP_TEAL.getColor(),
            ClientColors.DEEP_TEAL.getColor(),
            ClientColors.DEEP_TEAL.getColor(),
            FontSizeAdjust.field14488,
            FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2
    );
    public boolean shadow = false;

    public Text(CustomGuiScreen screen, String id, int var3, int var4, int var5, int var6, ColorHelper colorHelper, String var8) {
        super(screen, id, var3, var4, var5, var6, colorHelper, var8, false);
    }

    public Text(CustomGuiScreen screen, String id, int var3, int var4, int var5, int var6, ColorHelper colorHelper, String var8, TrueTypeFont font) {
        super(screen, id, var3, var4, var5, var6, colorHelper, var8, font, false);
    }

    @Override
    public void draw(float partialTicks) {
        if (this.shadow && this.text != null) {
            GL11.glAlphaFunc(518, 0.01F);
            drawText(
                    this.getFont(),
                    (float) (this.getXA() + 1),
                    (float) (this.getYA() + 2),
                    this.getText(),
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), partialTicks)
            );
            GL11.glAlphaFunc(519, 0.0F);
        }

        if (this.text != null) {
            drawText(
                    this.getFont(),
                    (float) this.getXA(),
                    (float) this.getYA(),
                    this.getText(),
                    RenderUtil2.applyAlpha(this.textColor.getTextColor(), partialTicks * RenderUtil2.getAlpha(this.textColor.getTextColor()))
            );
        }
    }

    private static void drawText(TrueTypeFont font, float x, float y, String text, int color) {
        if (text == null) {
            return;
        }
        boolean unicode = false;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 127) {
                unicode = true;
                break;
            }
        }
        if (unicode && font != null) {
            RenderUtil.drawHybridString(font, x, y + 4.0F, text, color);
        } else {
            RenderUtil.drawString(font, x, y, text, color);
        }
    }
}
