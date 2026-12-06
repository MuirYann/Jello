/*
 * Adapted from LiquidBounce ModuleSafeWalk.Safe, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import team.sdhq.eventBus.annotations.EventTarget;

public class SafeWalk extends Module {
    public SafeWalk() {
        super(ModuleCategory.MOVEMENT, "SafeWalk", "Doesn't let you run off edges");
    }

    @EventTarget
    public void onSafeWalk(EventSafeWalk event) {
        if (this.isEnabled() && mc.player != null && mc.player.isOnGround()
                && !mc.player.isPassenger() && !mc.player.abilities.isFlying) {
            event.setSafe(true);
        }
    }
}
