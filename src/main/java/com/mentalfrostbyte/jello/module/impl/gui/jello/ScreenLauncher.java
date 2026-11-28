package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import net.minecraft.client.Minecraft;

   
                                                                                             
                                                                      
   
public abstract class ScreenLauncher extends Module {
    protected ScreenLauncher(String name, String description) {
        super(ModuleCategory.GUI, name, description);
    }

    protected abstract Screen createScreen();

    @Override
    public void onEnable() {
                                                                        
        this.setEnabledBasic(false);
                                                                             
        Minecraft.getInstance().execute(() -> Client.getInstance().guiManager.handleScreen(this.createScreen()));
    }

    @Override
    public boolean shouldNotifyToggle() {
        return false;
    }
}
