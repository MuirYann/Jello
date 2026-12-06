/*
 * Adapted from LiquidBounce ModuleVehicleControl (BoatFly), Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.action.EventMouse;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveRideable;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.BoatEntity;
import team.sdhq.eventBus.annotations.EventTarget;

public class BoatFly extends Module {
    public boolean field23643 = false;

    public BoatFly() {
        super(ModuleCategory.MOVEMENT, "BoatFly", "Fly with a boat");
        this.registerSetting(new NumberSetting<>("Speed", "Fly speed", 4.0F, 0.28F, 10.0F, 0.01F));
    }

    private Entity boat() {
        if (!this.isEnabled() || mc.player == null) {
            return null;
        }
        Entity vehicle = mc.player.getRidingEntity();
        return vehicle instanceof BoatEntity && vehicle.getControllingPassenger() == mc.player ? vehicle : null;
    }

    @EventTarget
    public void onInput(EventMoveInput event) {
        Entity vehicle = this.boat();
        this.field23643 = vehicle != null && event.sneaking;
        if (vehicle != null && !vehicle.isOnGround() && !vehicle.isInWater()) {
            // Descend while airborne; permit normal dismounting on ground and in water.
            event.sneaking = false;
        }
    }

    @EventTarget
    public void method16416(EventUpdate event) {
        Entity vehicle = this.boat();
        if (vehicle != null) {
            vehicle.rotationYaw = mc.player.rotationYaw;
        } else {
            this.field23643 = false;
        }
    }

    @EventTarget
    public void onVehicleMove(EventMoveRideable event) {
        Entity vehicle = this.boat();
        if (vehicle == null) {
            return;
        }
        double speed = this.getNumberValueBySettingName("Speed");
        MovementPhysics.Horizontal horizontal = MovementPhysics.strafe(event.getX(), event.getZ(), mc.player.rotationYaw,
                mc.player.movementInput.moveForward, mc.player.movementInput.moveStrafe, speed, 1.0);
        double y = MovementPhysics.vertical(mc.player.movementInput.jump, this.field23643, speed, speed, 0.0);
        event.setX(horizontal.x());
        event.setY(y);
        event.setZ(horizontal.z());
        vehicle.setMotion(horizontal.x(), y, horizontal.z());
    }

    // Kept as public entry points for compatibility. Raw key and scroll events no longer own descent state.
    public void method16417(EventKeyPress event) {
        this.field23643 = this.boat() != null && mc.gameSettings.keyBindSneak.isKeyDown();
    }

    public void method16418(EventMouse event) {
        this.field23643 = this.boat() != null && mc.gameSettings.keyBindSneak.isKeyDown();
    }

    @Override
    public void onEnable() {
        this.field23643 = false;
    }

    @Override
    public void onDisable() {
        this.field23643 = false;
    }
}
