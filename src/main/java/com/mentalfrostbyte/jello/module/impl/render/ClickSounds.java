package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.jello.event.impl.game.action.EventClick;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.client.audio.SimpleSound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import org.apache.commons.lang3.RandomUtils;
import team.sdhq.eventBus.annotations.EventTarget;

/** Rise 6.9.5's left-click sounds and pitch variation. */
public final class ClickSounds extends Module {
    private static final SoundEvent STANDARD = new SoundEvent(new ResourceLocation("jello", "rise.click.standard"));
    private static final SoundEvent DOUBLE = new SoundEvent(new ResourceLocation("jello", "rise.click.double"));
    private static final SoundEvent ALAN = new SoundEvent(new ResourceLocation("jello", "rise.click.alan"));

    public ClickSounds() {
        super(ModuleCategory.RENDER, "ClickSounds", "Plays a mouse click sound when you left-click");
        registerSetting(new ModeSetting("Sound", "Mouse click sound", 0, "Standard", "Double", "Alan"));
        registerSetting(new NumberSetting<>("Volume", "Click sound volume", 0.5F, 0.1F, 2F, 0.1F));
        registerSetting(new NumberSetting<>("Variation", "Maximum random pitch increase in percent", 5F, 0F, 100F, 1F));
    }

    @EventTarget
    public void onClick(EventClick event) {
        if (!isEnabled() || event.getButton() != EventClick.Button.LEFT
                || mc.player == null || mc.world == null || mc.getLeftClickCounter() > 0) {
            return;
        }
        SoundEvent sound = switch (getStringSettingValueByName("Sound")) {
            case "Double" -> DOUBLE;
            case "Alan" -> ALAN;
            default -> STANDARD;
        };
        float pitch = RandomUtils.nextFloat(1F, 1F + getNumberValueBySettingName("Variation") / 100F);
        mc.getSoundHandler().play(new SimpleSound(sound, SoundCategory.MASTER,
                getNumberValueBySettingName("Volume"), pitch,
                mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ()));
    }
}
