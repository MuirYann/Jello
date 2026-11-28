package com.mentalfrostbyte.jello.gui.impl.jello.musicplayer;

import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.musicplayer.MusicPlayer;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.musicplayer.elements.MusicTabButton;
import com.mentalfrostbyte.jello.util.client.render.FontSizeAdjust;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.MainMenuHolder;

   
                                                                                            
                                                                    
   
public class MusicPlayerScreen extends Screen {
    private final MusicPlayer musicPlayer;
    private final MusicTabButton closeButton;

    public MusicPlayerScreen() {
        super("Sigma Music");
        this.addToList(this.musicPlayer = new MusicPlayer(this, "musicPlayer"));
        this.musicPlayer.setWidthA(800);
        this.musicPlayer.setHeightA(600);
        this.musicPlayer.method13215(true);

        ColorHelper closeColor = new ColorHelper(0xFF131313, 0xFF131313)
                .setTextColor(0xFFFDFDFD)
                .method19414(FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2);
        this.closeButton = new MusicTabButton(this, "closeMusic", 0, 0, 20, 20, closeColor, "\u00d7",
                com.mentalfrostbyte.jello.util.client.render.ResourceRegistry.JelloLightFont14);
        this.closeButton.onClick((a, b) -> Minecraft.getInstance().displayGuiScreen(new MainMenuHolder()));
        this.addToList(this.closeButton);
    }

    @Override
    public void keyPressed(int keyCode) {
        super.keyPressed(keyCode);
        if (keyCode == 256) {
            Minecraft.getInstance().displayGuiScreen(new MainMenuHolder());
        }
    }

    @Override
    public void updatePanelDimensions(int newHeight, int newWidth) {
        int x = Math.max(0, (this.getWidthA() - this.musicPlayer.getWidthA()) / 2);
        int y = Math.max(0, (this.getHeightA() - this.musicPlayer.getHeightA()) / 2);
        this.musicPlayer.setXA(x);
        this.musicPlayer.setYA(y);
        this.musicPlayer.relayoutFolderButton();
        this.closeButton.setXA(x + 224);
        this.closeButton.setYA(y + 8);
        super.updatePanelDimensions(newHeight, newWidth);
    }
}

