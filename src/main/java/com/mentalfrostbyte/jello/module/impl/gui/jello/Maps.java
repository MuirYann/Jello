package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.MapsScreen;

public class Maps extends ScreenLauncher {
    public Maps() {
        super(ModuleCategory.MORE, "Maps", "Opens the Jello Maps / waypoint manager");
    }

    @Override
    protected Screen createScreen() {
        return new MapsScreen();
    }
}
