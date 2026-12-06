/*
 * Adapted from LiquidBounce FlyGeneric.kt/FlyJetpack, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.fly;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import team.sdhq.eventBus.annotations.EventTarget;

public class JetpackFly extends Module {
    public JetpackFly() {
        super(ModuleCategory.MOVEMENT, "Jetpack", "A jetpack type fly");
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (this.isEnabled() && mc.player != null && !mc.player.isPassenger() && mc.player.movementInput.jump) {
            mc.player.setMotion(mc.player.getMotion().x * 1.1,
                    mc.player.getMotion().y + 0.15, mc.player.getMotion().z * 1.1);
        }
    }
}
