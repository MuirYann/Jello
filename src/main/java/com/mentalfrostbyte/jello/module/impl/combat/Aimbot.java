/*
 * Adapted from LiquidBounce ModuleAimbot.kt and TargetTracker.kt.
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.data.ModuleWithModuleSettings;
import com.mentalfrostbyte.jello.module.impl.combat.aimbot.BasicAimbot;
import com.mentalfrostbyte.jello.module.impl.combat.aimbot.SmoothAimbot;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatTargeting;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;

public class Aimbot extends ModuleWithModuleSettings {
    public Aimbot() {
        super(ModuleCategory.COMBAT, "Aimbot", "Target selection and aim assistance", new BasicAimbot(), new SmoothAimbot());
        registerSetting(new BooleanSetting("Players", "Aim at players", true));
        registerSetting(new BooleanSetting("Animals/Monsters", "Aim at other living targets", false));
        registerSetting(new BooleanSetting("Invisible", "Aim at invisible entities", true));
        registerSetting(new BooleanSetting("Only On Click", "Aim only while holding attack", false));
        registerSetting(new BooleanSetting("Horizontal", "Adjust yaw", true));
        registerSetting(new BooleanSetting("Vertical", "Adjust pitch", true));
        registerSetting(new NumberSetting<>("FOV", "Maximum crosshair angle", 180F, 1F, 180F, 1F));
        registerSetting(new NumberSetting<>("Wall Range", "Distance for aiming through a wall", 0F, 0F, 8F, 0.1F));
    }

    public boolean canAim() {
        return mc.player != null && mc.world != null && mc.currentScreen == null
                && mc.player.isAlive() && !mc.player.isSpectator()
                && (!getBooleanValueFromSettingName("Only On Click") || mc.gameSettings.keyBindAttack.isKeyDown())
                && KillAura.targetEntity == null;
    }

    public Entity getTarget(float maxDistance) {
        if (!canAim()) return null;
        Rotation reference = new Rotation(mc.player.rotationYaw, mc.player.rotationPitch);
        for (LivingEntity entity : CombatTargeting.collect(this, maxDistance, "Angle", null)) {
            if (CombatTargeting.findAim(entity, maxDistance, Math.min(maxDistance, getNumberValueBySettingName("Wall Range")), reference) != null) return entity;
        }
        return null;
    }

    public Rotation aim(Entity entity, float range) {
        if (entity == null || !canAim()) return null;
        CombatTargeting.Aim aim = CombatTargeting.findAim(entity, range, Math.min(range, getNumberValueBySettingName("Wall Range")),
                new Rotation(mc.player.rotationYaw, mc.player.rotationPitch));
        return aim == null ? null : aim.rotation();
    }
}
