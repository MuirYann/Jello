/*
 * Adapted from LiquidBounce SpeedLegitHop/SpeedBHopBase, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.speed;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import team.sdhq.eventBus.annotations.EventTarget;

public class LegitSpeed extends Module {
    public LegitSpeed() {
        super(ModuleCategory.MOVEMENT, "Legit", "Legit Sprint jumping.");
        this.registerSetting(new BooleanSetting("Sprint", "Sprints when walking", true));
        this.registerSetting(new BooleanSetting("AutoJump", "Automatically jumps for you.", true));
    }

    @EventTarget
    public void onInput(EventMoveInput event) {
        if (canOperate() && this.getBooleanValueFromSettingName("AutoJump") && mc.player.isOnGround()
                && !event.sneaking && MovementPhysics.moving(event.forward, event.strafe)) {
            event.jumping = true;
        }
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (canOperate() && event.isPre() && this.getBooleanValueFromSettingName("Sprint")
                && mc.player.movementInput.moveForward > 0.0F && !mc.player.isSneaking()
                && !mc.player.isHandActive() && mc.player.getFoodStats().getFoodLevel() > 6) {
            mc.player.setSprinting(true);
        }
    }

    private boolean canOperate() {
        return this.isEnabled() && mc.player != null && !mc.player.isPassenger() && !mc.player.isInWater()
                && !mc.player.isInLava() && !mc.player.isOnLadder() && !mc.player.isElytraFlying()
                && !mc.player.abilities.isFlying;
    }
}
