package com.mentalfrostbyte.jello.gui.base.elements.impl.button.types;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.elements.impl.VerticalScrollBar;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.ScrollableContentPanel;
import com.mentalfrostbyte.jello.gui.combined.AnimatedIconPanel;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;

public class VerticalScrollBarButton extends AnimatedIconPanel {
    private final ScrollableContentPanel field20780;
    public final VerticalScrollBar field20781;

    public VerticalScrollBarButton(VerticalScrollBar var1, VerticalScrollBar var2, int var3) {
        super(var2, "verticalScrollBarButton", 0, 0, var3, 10, true);
        this.field20781 = var1;
        this.field20886 = true;
        this.field20780 = (ScrollableContentPanel) var2.getParent();
        this.setListening(false);
    }

    @Override
    public void updatePanelDimensions(int mouseX, int mouseY) {
        super.updatePanelDimensions(mouseX, mouseY);
        int contentHeight = this.field20780.getButtonList().getHeightA();
        int viewportHeight = this.field20780.getHeightA();
        int trackHeight = Math.max(0, this.parent.getHeightA());
        int maxOffset = Math.max(0, contentHeight - viewportHeight);
        int thumbHeight = contentHeight <= 0 ? trackHeight
                : Math.min(trackHeight, Math.max(20, Math.round(trackHeight * (float) viewportHeight / contentHeight)));
        this.setHeightA(thumbHeight);
        int travel = Math.max(0, trackHeight - thumbHeight);
        if (maxOffset == 0 || travel == 0) {
            this.field20781.offset = 0;
            this.setYA(0);
            this.method13217(false);
        } else if (this.method13216()) {
            this.setYA(Math.max(0, Math.min(this.getYA(), travel)));
            this.field20781.offset = Math.round(this.getYA() * (float) maxOffset / travel);
            this.field20781.field20797.reset();
            this.field20781.field20797.start();
        } else {
            this.field20781.offset = Math.max(0, Math.min(this.field20781.offset, maxOffset));
            this.setYA(Math.round(travel * (float) this.field20781.offset / maxOffset));
        }
    }

    @Override
    public void draw(float partialTicks) {
        int var4 = 5;
        partialTicks *= !this.field20877 ? (!this.field20908 ? 0.3F : 0.7F) : 0.75F;
        int var5 = this.xA;
        int var6 = this.widthA;
        if (Client.getInstance().clientMode != ClientMode.JELLO) {
            var4 = 0;
            var6 -= 7;
            var5 += 7;
            RenderUtil.drawRoundedRect(
                    (float) var5,
                    (float) (this.yA + var4),
                    (float) (var5 + var6),
                    (float) (this.yA + this.getHeightA() - var4),
                    RenderUtil2.applyAlpha(ClientColors.MID_GREY.getColor(), partialTicks)
            );
        } else {
            RenderUtil.drawImage((float) var5, (float) this.yA, (float) var6, (float) var4, Resources.verticalScrollBarTopPNG, partialTicks);
            RenderUtil.drawImage((float) var5, (float) (this.yA + this.heightA - var4), (float) var6, (float) var4, Resources.verticalScrollBarBottomPNG, partialTicks);
            RenderUtil.drawRoundedRect(
                    (float) var5,
                    (float) (this.yA + var4),
                    (float) (var5 + var6),
                    (float) (this.yA + this.getHeightA() - var4),
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.45F * partialTicks)
            );
        }

        super.draw(partialTicks);
    }
}
