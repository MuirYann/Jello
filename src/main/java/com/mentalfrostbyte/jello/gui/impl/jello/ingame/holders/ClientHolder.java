package com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.text.ITextComponent;

/** Vanilla hand-off screen used by GuiManager to open the custom Client UI. */
public class ClientHolder extends Screen {
    public ClientHolder(ITextComponent title) {
        super(title);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
