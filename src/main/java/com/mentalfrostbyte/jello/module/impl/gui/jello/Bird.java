package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.BirdGameScreen;

public class Bird extends ScreenLauncher {
    public Bird() {
        super(ModuleCategory.MORE, "Bird", "Opens the Jello Bird minigame");
    }

    @Override
    protected Screen createScreen() {
        return new BirdGameScreen();
    }
}
