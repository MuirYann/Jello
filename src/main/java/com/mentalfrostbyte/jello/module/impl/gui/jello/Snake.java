package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.SnakeGameScreen;

public class Snake extends ScreenLauncher {
    public Snake() {
        super(ModuleCategory.MORE, "Snake", "Opens the Jello Snake minigame");
    }

    @Override
    protected Screen createScreen() {
        return new SnakeGameScreen();
    }
}
