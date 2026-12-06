package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.client.Minecraft;
import net.minecraft.potion.EffectInstance;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;

public class PotionHUD extends Module {
    private static final int MUSIC_OFFSET = 105;
    private static final int LINE_HEIGHT = 20;

    public PotionHUD() {
        super(ModuleCategory.GUI, "PotionHUD", "Shows active potion effects, level and time");
        this.setAvailableOnClassic(false);
    }

    @EventTarget
    public void onRender2D(EventRender2DOffset event) {
        Minecraft mc = Minecraft.getInstance();
        if (!this.isEnabled() || mc.player == null || mc.gameSettings.hideGUI
                || mc.player.getActivePotionEffects().isEmpty()) {
            return;
        }

        List<EffectInstance> effects = new ArrayList<>(mc.player.getActivePotionEffects());
        effects.sort((a, b) -> Integer.compare(b.getDuration(), a.getDuration()));

        int right = GuiManager.getHudWidth() - 6;
        int bottom = GuiManager.getHudHeight() - 8;
        if (Client.getInstance().musicManager.isPlayingSong()) {
            bottom -= MUSIC_OFFSET;
        }

        int color = RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.8F);
        for (int index = 0; index < effects.size(); index++) {
            EffectInstance effect = effects.get(index);
            String line = effect.getPotion().getDisplayName().getString()
                    + " " + roman(effect.getAmplifier() + 1)
                    + " " + formatTime(effect.getDuration());
            int y = bottom - (effects.size() - index) * LINE_HEIGHT;
            float x = (float) (right - ResourceRegistry.JelloMediumFont20.getWidth(line));
            RenderUtil.drawString(ResourceRegistry.JelloMediumFont20, x, (float) y, line, color);
        }
    }

    private static String formatTime(int ticks) {
        int total = Math.max(0, ticks / 20);
        int minutes = total / 60;
        int seconds = total % 60;
        return minutes + ":" + (seconds < 10 ? "0" : "") + seconds;
    }

    private static String roman(int value) {
        String[] numerals = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return value > 0 && value < numerals.length ? numerals[value] : Integer.toString(value);
    }
}
