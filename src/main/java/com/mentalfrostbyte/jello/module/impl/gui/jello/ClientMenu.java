package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClientHolder;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.text.StringTextComponent;

public final class ClientMenu extends HolderScreenLauncher {
    public ClientMenu() {
        super("Client", "Opens the Client content store");
    }

    @Override
    protected Screen createHolder() {
        return new ClientHolder(new StringTextComponent(this.getName()));
    }
}
