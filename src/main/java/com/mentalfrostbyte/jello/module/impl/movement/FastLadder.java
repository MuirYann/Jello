/*
 * Adapted from LiquidBounce FastClimb.Motion, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import team.sdhq.eventBus.annotations.EventTarget;

public class FastLadder extends Module {
    public FastLadder() {
        super(ModuleCategory.MOVEMENT, "FastLadder", "Allows you to climp ladders faster");
        this.registerSetting(new NumberSetting<>("Motion", "Climbing motion", 0.35F, 0.2F, 1.0F, 0.05F));
        this.registerSetting(new ModeSetting("Down mode", "The way you will go down on ladders", 0, "None", "OnSneak", "Always"));
    }

    @EventTarget
    public void EventMove(EventMove event) {
        if (!this.isEnabled() || mc.player == null || mc.player.isPassenger() || !mc.player.isOnLadder()) {
            return;
        }
        String downMode = this.getStringSettingValueByName("Down mode");
        boolean down = "Always".equals(downMode)
                || "OnSneak".equals(downMode) && mc.player.movementInput.sneaking;
        if (down) {
            event.setY(-this.getNumberValueBySettingName("Motion"));
        } else if (mc.player.collidedHorizontally || mc.player.movementInput.jump) {
            event.setY(this.getNumberValueBySettingName("Motion"));
        } else {
            return;
        }
        mc.player.setMotion(mc.player.getMotion().x, event.getY(), mc.player.getMotion().z);
    }
}
