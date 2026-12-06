/*
 * Height behavior adapted from LiquidBounce ModuleStep.Instant, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.step;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import team.sdhq.eventBus.annotations.EventTarget;

public class VanillaStep extends Module {
    private float previousHeight = 0.6F;

    public VanillaStep() {
        super(ModuleCategory.MOVEMENT, "Vanilla", "Step for Vanilla");
        this.registerSetting(new NumberSetting<>("Maximum heigh", "Maximum heigh", 2.0F, 1.0F, 10.0F, 0.5F));
    }

    @Override
    public void onEnable() {
        if (mc.player != null) {
            this.previousHeight = mc.player.stepHeight;
        }
    }

    @Override
    public void onDisable() {
        if (mc.player != null) {
            mc.player.stepHeight = this.previousHeight;
        }
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (event.isPre()) {
            this.applyHeight();
        }
    }

    @EventTarget
    public void onSafeWalk(EventSafeWalk event) {
        // Both notifications run before collision stepping; onEdge is an event phase, not an actual ledge test.
        this.applyHeight();
    }

    private void applyHeight() {
        if (this.isEnabled() && mc.player != null) {
            mc.player.stepHeight = mc.player.isOnGround() && !mc.player.isPassenger()
                    && !mc.player.isInWater() && !mc.player.isInLava()
                    ? this.getNumberValueBySettingName("Maximum heigh") : this.previousHeight;
        }
    }
}
