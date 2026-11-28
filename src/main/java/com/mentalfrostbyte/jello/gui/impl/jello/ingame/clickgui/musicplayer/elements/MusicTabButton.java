package com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.musicplayer.elements;

import com.mentalfrostbyte.jello.gui.base.elements.impl.button.Button;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.util.client.render.FontSizeAdjust;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import org.newdawn.slick.TrueTypeFont;

   
                                                                                            
                                                                                                  
                                                        
   
public class MusicTabButton extends Button {

    public MusicTabButton(CustomGuiScreen screen, String iconName, int x, int y, int width, int height,
                          ColorHelper colorHelper, String text, TrueTypeFont font) {
        super(screen, iconName, x, y, width, height, colorHelper, text, font);
    }

    @Override
    public void draw(float partialTicks) {
                                                                        
        if (this.getText() != null) {
            int size = Math.max(9, this.getFont().getHeight() - 4);
            int textColor = RenderUtil2.applyAlpha(this.textColor.getTextColor(), partialTicks);

            float textWidth = SigmaFont.width(this.getText(), size);
            float textX = this.getXA() + 10.0F;
            if (this.textColor.method19411() == FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2) {
                textX = this.getXA() + (this.getWidthA() - textWidth) / 2.0F;
            } else if (this.textColor.method19411() == FontSizeAdjust.WIDTH_NEGATE) {
                textX = this.getXA() + this.getWidthA() - textWidth - 10.0F;
            }

            float textY = this.getYA() + (this.getHeightA() - SigmaFont.height(size)) / 2.0F;
            SigmaFont.draw(this.getText(), textX, textY, size, textColor);
        }

        this.drawChildren(partialTicks);
    }
}
