/*
 * Adapted from LiquidBounce SpeedCustom/SpeedBHopBase, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.speed;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import team.sdhq.eventBus.annotations.EventTarget;

public class VanillaSpeed extends Module {
    public VanillaSpeed() {
        super(ModuleCategory.MOVEMENT, "Vanilla", "Vanilla speed");
        this.registerSetting(new BooleanSetting("AutoJump", "AutoJumps", false));
        this.registerSetting(new NumberSetting<>("Speed", "Speed value", 4.0F, 1.0F, 10.0F, 0.1F));
    }

    @EventTarget
    public void onInput(EventMoveInput event) {
        if (canOperate() && this.getBooleanValueFromSettingName("AutoJump") && mc.player.isOnGround()
                && !event.sneaking && MovementPhysics.moving(event.forward, event.strafe)) {
            // Request a jump for this input frame. Never latch the global key binding.
            event.jumping = true;
        }
    }

    @EventTarget
    public void EventMove(EventMove event) {
        if (canOperate()) {
            // Keep the existing Speed multiplier convention for saved Jello configurations.
            MovementUtil.setMotion(event, MovementUtil.getSmartSpeed() * this.getNumberValueBySettingName("Speed"));
        }
    }

    private boolean canOperate() {
        return this.isEnabled() && mc.player != null && mc.world != null && !mc.player.isPassenger()
                && !mc.player.isInWater() && !mc.player.isInLava() && !mc.player.isOnLadder()
                && !mc.player.isElytraFlying() && !mc.player.abilities.isFlying;
    }
}
