/*
 * Adapted from LiquidBounce SpiderVanilla, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.spider;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import team.sdhq.eventBus.annotations.EventTarget;

public class VanillaSpider extends Module {
    public VanillaSpider() {
        super(ModuleCategory.MOVEMENT, "Vanilla", "Spider for Vanilla");
        this.registerSetting(new NumberSetting<>("Motion", "Spider motion", 0.35F, 0.2F, 1.0F, 0.05F));
    }

    @EventTarget
    public void EventMove(EventMove event) {
        if (this.isEnabled() && mc.player != null && !mc.player.isPassenger() && mc.player.collidedHorizontally) {
            double motion = this.getNumberValueBySettingName("Motion");
            event.setY(motion);
            mc.player.setMotion(mc.player.getMotion().x, motion, mc.player.getMotion().z);
        }
    }
}
