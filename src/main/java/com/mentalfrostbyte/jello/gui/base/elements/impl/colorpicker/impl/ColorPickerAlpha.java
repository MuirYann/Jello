package com.mentalfrostbyte.jello.gui.base.elements.impl.colorpicker.impl;

import com.mentalfrostbyte.jello.gui.base.elements.Element;
import com.mentalfrostbyte.jello.gui.base.elements.impl.colorpicker.ColorPicker;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;

public class ColorPickerAlpha extends Element {
    private float value;
    private int rgb = 0xFFFFFF;
    private boolean dragging;

    public ColorPickerAlpha(CustomGuiScreen parent, String name, int x, int y, int width, int height, int rgb,
                            float value) {
        super(parent, name, x, y, width, height, false);
        this.rgb = rgb & 0xFFFFFF;
        this.value = Math.max(0.0F, Math.min(1.0F, value));
    }

    public void setRgb(int rgb) {
        this.rgb = rgb & 0xFFFFFF;
    }

    public float getValue() {
        return this.value;
    }

    public void setValue(float value, boolean notify) {
        float clamped = Math.max(0.0F, Math.min(1.0F, value));
        float previous = this.value;
        this.value = clamped;
        if (notify && previous != clamped) {
            this.callUIHandlers();
        }
    }

    public int getColor() {
        return (Math.round(this.value * 255.0F) << 24) | this.rgb;
    }

    @Override
    public void updatePanelDimensions(int newHeight, int newWidth) {
        if (this.dragging) {
            int offset = this.getHeightO() - this.method13271();
            this.setValue((float) offset / (float) Math.max(1, this.getWidthA()), true);
        }

        super.updatePanelDimensions(newHeight, newWidth);
    }

    @Override
    public void draw(float partialTicks) {
        for (int pixel = 0; pixel < this.widthA; pixel++) {
            float ratio = (float) pixel / (float) Math.max(1, this.widthA);
            int color = (Math.round(ratio * 255.0F) << 24) | this.rgb;
            RenderUtil.drawRoundedRect2((float) (this.xA + pixel), (float) this.yA, 1.0F, (float) this.heightA,
                    RenderUtil2.applyAlpha(color, partialTicks));
        }

        RenderUtil.method11428(
                (float) this.getXA(),
                (float) this.getYA(),
                (float) (this.getXA() + this.getWidthA()),
                (float) (this.getYA() + this.getHeightA()),
                RenderUtil2.applyAlpha(ClientColors.MID_GREY.getColor(), 0.5F * partialTicks)
        );
        ColorPicker.method13052(
                this.xA + Math.round((float) this.widthA * this.value) + 1, this.yA + 4, this.getColor(),
                partialTicks
        );
        super.draw(partialTicks);
    }

    @Override
    public boolean onClick(int mouseX, int mouseY, int mouseButton) {
        this.dragging = true;
        int offset = this.getHeightO() - this.method13271();
        this.setValue((float) offset / (float) Math.max(1, this.getWidthA()), true);
        return super.onClick(mouseX, mouseY, mouseButton);
    }

    @Override
    public void onClick2(int mouseX, int mouseY, int mouseButton) {
        this.dragging = false;
    }
}
