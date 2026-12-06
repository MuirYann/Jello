package com.mentalfrostbyte.jello.module.impl.world;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import team.sdhq.eventBus.annotations.EventTarget;

public class Timer extends Module {
    public Timer() {
        super(ModuleCategory.WORLD, "Timer", "Speeds up the world's timer");
        this.registerSetting(new NumberSetting<>("Timer", "Timer value", 0.1F, 0.1F, 10.0F, 0.1F));
    }

    @Override
    public void onEnable() {
        if (mc.timer != null) {
            mc.timer.timerSpeed = this.getNumberValueBySettingName("Timer");
        }
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (this.isEnabled() && mc.timer != null) {
            mc.timer.timerSpeed = this.getNumberValueBySettingName("Timer");
        }
    }

    @Override
    public void onDisable() {
        if (mc.timer != null) {
            mc.timer.timerSpeed = 1.0F;
        }
    }
}