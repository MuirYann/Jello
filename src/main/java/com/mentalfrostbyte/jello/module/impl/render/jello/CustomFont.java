package com.mentalfrostbyte.jello.module.impl.render.jello;

import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;

   
                                                                          
  
                                                                                                   
                                                                                           
                                                                                                       
   
public class CustomFont extends Module {
    private float spectrumFontScale = 1.0F;
    private int spectrumTextColor = ClientColors.LIGHT_GREYISH_BLUE.getColor();

    public CustomFont() {
        super(ModuleCategory.RENDER, "CustomFont", "Loads a custom typeface for HUD and spectrum text");
    }

                                                                                              
    public boolean ensureSpectrumTypeface() {
        return false;
    }

    public float getSpectrumFontScale() {
        return this.spectrumFontScale;
    }

    public int getSpectrumTextColor() {
        return this.spectrumTextColor;
    }

    public void setSpectrumFontScale(float spectrumFontScale) {
        this.spectrumFontScale = spectrumFontScale;
    }

    public void setSpectrumTextColor(int spectrumTextColor) {
        this.spectrumTextColor = spectrumTextColor;
    }
}
