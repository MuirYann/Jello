package com.mentalfrostbyte.jello.gui.impl.jello.musicplayer;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.elements.impl.button.Button;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.musicplayer.elements.MusicTabButton;
import com.mentalfrostbyte.jello.managers.MusicManager;
import com.mentalfrostbyte.jello.util.client.render.FontSizeAdjust;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.MainMenuHolder;
import org.newdawn.slick.opengl.Texture;

   
                                                                                            
                                                                                        
   
public class MiniMusicPlayerScreen extends Screen {
    private static final int PANEL_WIDTH = 420;
    private static final int PANEL_HEIGHT = 128;
    private static final int WHITE = 0xFFFDFDFD;
    private static final int MUTED = 0xFF9AA1AC;
    private static final int PANEL = 0xF2101216;

    private final MusicManager musicManager = Client.getInstance().musicManager;
    private final Button actionButton;
    private final MusicTabButton closeButton;
    private int panelX;
    private int panelY;

    public MiniMusicPlayerScreen() {
        super("Sigma Music");
        ColorHelper buttonColor = new ColorHelper(0xFF23262C, 0xFF30353C).setTextColor(WHITE);
        this.actionButton = new Button(this, "miniMusicAction", 0, 0, 76, 30, buttonColor, "Play",
                ResourceRegistry.JelloLightFont18);
        this.actionButton.onClick((button, mouseButton) -> {
            if (mouseButton == 0) {
                this.musicManager.setPlaying(!this.musicManager.isPlayingSong());
            }
        });
        this.addToList(this.actionButton);

        ColorHelper closeColor = new ColorHelper(0xFF131313, 0xFF131313)
                .setTextColor(WHITE)
                .method19414(FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2);
        this.closeButton = new MusicTabButton(this, "closeMiniMusic", 0, 0, 20, 20, closeColor, "\u00d7",
                ResourceRegistry.JelloLightFont14);
        this.closeButton.onClick((button, mouseButton) -> Minecraft.getInstance().displayGuiScreen(new MainMenuHolder()));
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
        this.panelX = (this.getWidthA() - PANEL_WIDTH) / 2;
        this.panelY = (this.getHeightA() - PANEL_HEIGHT) / 2;
        this.actionButton.setXA(this.panelX + PANEL_WIDTH - 92);
        this.actionButton.setYA(this.panelY + PANEL_HEIGHT / 2 - 15);
        this.closeButton.setXA(this.panelX + PANEL_WIDTH - 24);
        this.closeButton.setYA(this.panelY + 4);
        super.updatePanelDimensions(newHeight, newWidth);
    }

    @Override
    public void draw(float partialTicks) {
        boolean playing = this.musicManager.isPlayingSong();
        String wanted = playing ? "Pause" : "Play";
        if (!wanted.equals(this.actionButton.getText())) {
            this.actionButton.setText(wanted);
        }

        RenderUtil.drawRoundedRect((float) this.panelX, (float) this.panelY,
                (float) (this.panelX + PANEL_WIDTH), (float) (this.panelY + PANEL_HEIGHT), 12.0F, PANEL);

        int coverX = this.panelX + 14;
        int coverY = this.panelY + 20;
        Texture artwork = this.musicManager.getNotificationImage();
        if (artwork == null) {
            artwork = Resources.artworkPNG;
        }
        RenderUtil.drawImage((float) coverX, (float) coverY, 86.0F, 86.0F, artwork, -1);
        RenderUtil.drawRoundedRect((float) coverX, (float) coverY, (float) (coverX + 86), (float) (coverY + 86),
                6.0F, 0x33000000);

        String title = this.musicManager.getSongTitle();
        if (title == null || title.isEmpty()) {
            title = "No song playing";
        }

        int textX = coverX + 98;
        int textRight = this.actionButton.getXA() - 10;
        int titleSize = 17;
        RenderUtil.startScissor(textX, this.panelY + 18, textRight, this.panelY + 54, true);
        SigmaFont.draw(title, (float) textX, (float) (this.panelY + 26), titleSize, WHITE);
        RenderUtil.restoreScissor();

        int duration = this.musicManager.getDurationInt();
        double current = this.musicManager.method24322();
        String time = this.formatTime((int) current) + " / " + this.formatTime(duration);
        SigmaFont.draw(time, (float) textX, (float) (this.panelY + 50), 12, MUTED);

        int barX = textX;
        int barY = this.panelY + 82;
        int barWidth = Math.max(40, textRight - barX);
        RenderUtil.drawRoundedRect((float) barX, (float) barY, (float) (barX + barWidth),
                (float) (barY + 4), 2.0F, 0xFF2A2E36);
        float ratio = duration > 0 ? Math.max(0.0F, Math.min(1.0F, (float) current / (float) duration)) : 0.0F;
        RenderUtil.drawRoundedRect((float) barX, (float) barY, (float) (barX + barWidth * ratio),
                (float) (barY + 4), 2.0F, WHITE);

        SigmaFont.draw("Jello Music", (float) textX, (float) (this.panelY + 96), 11, 0xFF6F7681);

        super.draw(partialTicks);
    }

    private String formatTime(int seconds) {
        if (seconds <= 0) {
            return "0:00";
        }

        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }
}
