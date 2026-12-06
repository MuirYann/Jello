/*
 * Horizontal vehicle control adapted from LiquidBounce ModuleVehicleControl,
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveRideable;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.horse.HorseEntity;
import net.minecraft.network.play.client.CMoveVehiclePacket;
import net.minecraft.network.play.server.SMoveVehiclePacket;
import team.sdhq.eventBus.annotations.EventTarget;

public class EntitySpeed extends Module {
    public float field23546 = 3.0F;
    public int field23547 = 0;

    public EntitySpeed() {
        super(ModuleCategory.MOVEMENT, "EntitySpeed", "Speed up your rideable entities");
        this.registerSetting(new NumberSetting<>("Speed", "Horizontal vehicle speed", 2.75F, 0.1F, 10.0F, 0.05F));
    }

    @Override
    public void onEnable() {
        this.field23547 = 0;
    }

    @EventTarget
    public void method16240(EventMoveRideable event) {
        if (!this.isEnabled() || mc.player == null) {
            return;
        }
        Entity vehicle = mc.player.getRidingEntity();
        if (vehicle == null || vehicle.getControllingPassenger() != mc.player
                || vehicle instanceof net.minecraft.entity.item.BoatEntity
                && Client.getInstance().moduleManager.getModuleByClass(BoatFly.class).isEnabled()) {
            return;
        }
        this.field23546 = this.getNumberValueBySettingName("Speed");
        MovementPhysics.Horizontal horizontal = MovementPhysics.strafe(event.getX(), event.getZ(), mc.player.rotationYaw,
                mc.player.movementInput.moveForward, mc.player.movementInput.moveStrafe, this.field23546, 1.0);
        event.setX(horizontal.x());
        event.setZ(horizontal.z());
        // Preserve natural gravity, buoyancy, jumping and step height of the vehicle.
        vehicle.setMotion(horizontal.x(), vehicle.getMotion().y, horizontal.z());
        if (vehicle instanceof HorseEntity && vehicle.isOnGround() && mc.player.movementInput.jump) {
            mc.player.horseJumpPower = 1.0F;
        }
    }

    @EventTarget
    public void method16241(EventReceivePacket event) {
        if (this.isEnabled() && event.packet instanceof SMoveVehiclePacket) {
            this.field23547 = 0;
        }
    }

    @EventTarget
    public void method16242(EventSendPacket event) {
        if (this.isEnabled() && mc.player != null && mc.player.getRidingEntity() != null
                && event.packet instanceof CMoveVehiclePacket) {
            this.field23547++;
        }
    }
}
