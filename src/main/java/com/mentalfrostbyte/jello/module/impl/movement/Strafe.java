/*
 * Adapted from LiquidBounce ModuleStrafe, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import team.sdhq.eventBus.annotations.EventTarget;

public class Strafe extends Module {
    public Strafe() {
        super(ModuleCategory.MOVEMENT, "Strafe", "Strafe in mid air");
        this.registerSetting(new NumberSetting<>("StrengthInAir", "Midair direction control", 1.0F, 0.0F, 1.0F, 0.05F));
        this.registerSetting(new NumberSetting<>("StrengthOnGround", "Ground direction control", 1.0F, 0.0F, 1.0F, 0.05F));
        this.registerSetting(new BooleanSetting("StrictMovement", "Stop horizontal motion with no movement input", false));
    }

    @EventTarget
    public void onMove(EventMove event) {
        if (!this.isEnabled() || mc.player == null || mc.player.isPassenger() || mc.player.isElytraFlying()) {
            return;
        }
        float forward = mc.player.movementInput.moveForward;
        float sideways = mc.player.movementInput.moveStrafe;
        double strength = this.getNumberValueBySettingName(mc.player.isOnGround() ? "StrengthOnGround" : "StrengthInAir");
        if (strength == 0.0 || !MovementPhysics.moving(forward, sideways)
                && !this.getBooleanValueFromSettingName("StrictMovement")) {
            return;
        }
        MovementPhysics.Horizontal motion = MovementPhysics.strafe(event.getX(), event.getZ(), RotationCore.currentYaw,
                forward, sideways, Math.hypot(event.getX(), event.getZ()), strength);
        event.setX(motion.x());
        event.setZ(motion.z());
    }
}
