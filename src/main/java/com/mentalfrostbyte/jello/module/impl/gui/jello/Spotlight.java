package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.SpotlightHolder;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.text.StringTextComponent;

public final class Spotlight extends HolderScreenLauncher {
    public Spotlight() {
        super("Spotlight", "Opens Spotlight module search");
    }

    @Override
    protected Screen createHolder() {
        return new SpotlightHolder(new StringTextComponent(this.getName()));
    }
}
