/*
 * Basic planner adapted from LiquidBounce ModuleTargetStrafe, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Existing Jello configuration names and public entry points are retained.
 */
package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowerPriority;

public class TargetStrafe extends Module {
    public int field23495 = 1;
    public boolean field23496;

    public TargetStrafe() {
        super(ModuleCategory.MOVEMENT, "TargetStrafe", "Allows you to strafe arround targets with speed");
        this.registerSetting(new ModeSetting("Mode", "Mode", 0, "Basic", "Ninja", "Random"));
        this.registerSetting(new NumberSetting<>("Radius", "Radius of the circle", 2.0F, 1.0F, 6.0F, 0.01F));
        this.registerSetting(new BooleanSetting("Only speed", "Use target strafe only when speed is enabled", true));
        this.registerSetting(new BooleanSetting("Hold Spacebar", "Use target strafe only when spacebar is held down", true));
        this.registerSetting(new BooleanSetting("Anti Scaffold", "Prevents strafing when scaffolding", true));
        this.registerSetting(new ModeSetting("AntiVoid", "The way you will avoid the void", 0, "Smart", "Halt", "Command", "None")
                .addObserver(value -> this.field23496 = false));
    }

    public static Minecraft method16156() {
        return mc;
    }

    public static Minecraft method16157() {
        return mc;
    }

    @Override
    public void onDisable() {
        this.field23496 = false;
        this.field23495 = 1;
    }

    @EventTarget
    @LowerPriority
    public void method16151(EventMove event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null || mc.player.isPassenger()
                || !MovementPhysics.moving(mc.player.movementInput.moveForward, mc.player.movementInput.moveStrafe)
                || this.getBooleanValueFromSettingName("Hold Spacebar") && !mc.gameSettings.keyBindJump.isKeyDown()
                || this.getBooleanValueFromSettingName("Anti Scaffold")
                && Client.getInstance().moduleManager.getModuleByClass(BlockFly.class).isEnabled()
                || this.getBooleanValueFromSettingName("Only speed")
                && !Client.getInstance().moduleManager.getModuleByClass(Speed.class).isEnabled2()) {
            this.field23496 = false;
            return;
        }
        Entity target = KillAura.targetData != null ? KillAura.targetData.getEntity() : KillAura.targetEntity;
        double radius = this.getNumberValueBySettingName("Radius");
        if (target == null || !target.isAlive() || target == mc.player
                || mc.player.getDistance(target) > radius + 4.0 || Math.abs(target.getPosY() - mc.player.getPosY()) > 2.0) {
            this.field23496 = false;
            return;
        }
        double speed = Math.hypot(event.getX(), event.getZ());
        if (speed < 1.0E-6) {
            return;
        }
        if (mc.player.movementInput.moveStrafe != 0.0F) {
            this.field23495 = mc.player.movementInput.moveStrafe > 0.0F ? -1 : 1;
        }
        String mode = this.getStringSettingValueByName("Mode");
        if ("Basic".equals(mode)) {
            this.method16152(target, speed, radius, event);
        } else {
            // Legacy position choices keep their appearance, but always use the current movement budget.
            double angle = "Ninja".equals(mode) ? Math.toRadians(target.getRotationYawHead() - 180.0F)
                    : Math.random() * Math.PI * 2.0;
            double x = target.getPosX() - Math.sin(angle) * radius - mc.player.getPosX();
            double z = target.getPosZ() + Math.cos(angle) * radius - mc.player.getPosZ();
            MovementPhysics.Horizontal motion = MovementPhysics.cap(x, z, speed);
            this.applyPlan(event, motion);
        }
    }

    public void method16152(Entity target, double speed, double radius, EventMove event) {
        if (mc.player == null || target == null || speed <= 0.0) {
            return;
        }
        double height = target.getPosY() - mc.player.getPosY();
        double orbitRadius = Math.sqrt(Math.max(0.0, radius * radius - height * height));
        MovementPhysics.Horizontal motion = MovementPhysics.orbit(target.getPosX() - mc.player.getPosX(),
                target.getPosZ() - mc.player.getPosZ(), speed, orbitRadius, this.field23495);
        if (!this.safePlan(event, motion)) {
            this.field23495 *= -1;
            motion = MovementPhysics.orbit(target.getPosX() - mc.player.getPosX(),
                    target.getPosZ() - mc.player.getPosZ(), speed, orbitRadius, this.field23495);
        }
        this.applyPlan(event, motion);
    }

    private boolean safePlan(EventMove event, MovementPhysics.Horizontal motion) {
        // LB validates the horizontal orbit point; gravity is resolved separately by the move hook.
        Vector3d next = mc.player.getPositionVec().add(motion.x(), 0.0, motion.z());
        AxisAlignedBB box = mc.player.getBoundingBox().offset(motion.x(), 0.0, motion.z());
        if (!mc.world.hasNoCollisions(mc.player, box)) {
            return false;
        }
        if ("None".equals(this.getStringSettingValueByName("AntiVoid"))
                || Client.getInstance().moduleManager.getModuleByClass(Fly.class).isEnabled()) {
            return true;
        }
        if (this.method16153(next)) {
            return false;
        }
        return !"Smart".equals(this.getStringSettingValueByName("AntiVoid")) || !mc.player.isOnGround()
                || !mc.world.hasNoCollisions(mc.player, box.offset(0.0, -1.2, 0.0));
    }

    private void applyPlan(EventMove event, MovementPhysics.Horizontal motion) {
        this.field23496 = !this.safePlan(event, motion);
        if (this.field23496) {
            // Both orbit directions failed. Smart/Command can retain safe manual movement; Halt stops.
            MovementPhysics.Horizontal manual = new MovementPhysics.Horizontal(event.getX(), event.getZ());
            if (!"Halt".equals(this.getStringSettingValueByName("AntiVoid")) && this.safePlan(event, manual)) {
                return;
            }
            event.setX(0.0);
            event.setZ(0.0);
            return;
        }
        event.setX(motion.x());
        event.setZ(motion.z());
    }

    public boolean method16153(Vector3d point) {
        if (mc.player == null || mc.world == null || point.y < 1.0) {
            return true;
        }
        AxisAlignedBB column = new AxisAlignedBB(point.x - 0.15, 0.0, point.z - 0.15,
                point.x + 0.15, point.y + 0.01, point.z + 0.15);
        return mc.world.hasNoCollisions(mc.player, column);
    }

    public boolean method16154(double x, double y, double z) {
        return mc.player != null && mc.world != null
                && mc.world.hasNoCollisions(mc.player, mc.player.getBoundingBox().offset(x, y, z));
    }
}
