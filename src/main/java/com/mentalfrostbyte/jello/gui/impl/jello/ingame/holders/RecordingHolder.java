package com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.text.ITextComponent;

/** Native screen bridge; Escape is handled by Recording's confirmation dialog. */
public final class RecordingHolder extends Screen {
    public RecordingHolder(ITextComponent title) { super(title); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean shouldCloseOnEsc() { return false; }
}
