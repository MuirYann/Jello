package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;

/** A one-shot More entry that keeps vanilla input and GuiManager's holder mapping in sync. */
public abstract class HolderScreenLauncher extends Module {
    protected HolderScreenLauncher(String name, String description) {
        super(ModuleCategory.MORE, name, description);
        this.setAvailableOnClassic(false);
    }

    protected abstract Screen createHolder();

    @Override
    public void onEnable() {
        this.setEnabledBasic(false);
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> minecraft.displayGuiScreen(this.createHolder()));
    }

    @Override
    public boolean shouldNotifyToggle() {
        return false;
    }
}
