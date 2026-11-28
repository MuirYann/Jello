package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;

   
                                                                     
  
                                                                                              
                                                                                                
                                                                                               
                                                                                                
                   
   
public class Chat extends Module {
    private static Chat instance;

    public Chat() {
        super(ModuleCategory.GUI, "Chat", "Blurs the vanilla chat background");

        this.registerSetting(new BooleanSetting(
                "Blur",
                "Replace the chat background with the Sigma blur",
                true
        ));
        this.registerSetting(new NumberSetting<Float>(
                "Tint",
                "Darkness of the gradient drawn over the blur (readability)",
                40.0F, 0.0F, 100.0F, 1.0F
        ));
        this.registerSetting(new BooleanSetting(
                "Vanilla Background",
                "Keep the original chat background on top of the blur",
                false
        ));
        instance = this;
    }

       
                                                                                               
       
    public static Chat getInstance() {
        if (Client.getInstance().moduleManager != null) {
            Module module = Client.getInstance().moduleManager.getModuleByClass(Chat.class);
            if (module instanceof Chat chat) {
                instance = chat;
                return chat;
            }
        }

        return instance;
    }

    public boolean shouldBlur() {
        return this.isEnabled()
                && this.getBooleanValueFromSettingName("Blur")
                && Client.getInstance().guiManager != null
                && Client.getInstance().guiManager.getGuiBlur();
    }

    public int getTintAlpha(float lineOpacity) {
        float tint = this.getNumberValueBySettingName("Tint") / 100.0F;
        int alpha = Math.round(255.0F * tint * lineOpacity);
        return Math.max(0, Math.min(255, alpha));
    }

    public boolean keepVanillaBackground() {
        return this.getBooleanValueFromSettingName("Vanilla Background");
    }
}
