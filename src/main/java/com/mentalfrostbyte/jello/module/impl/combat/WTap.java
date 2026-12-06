/*
 * Semantic port of LiquidBounce ModuleSuperKnockback (WTap).
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.data.ModuleWithModuleSettings;
import com.mentalfrostbyte.jello.module.impl.combat.wtap.LegitWTap;
import com.mentalfrostbyte.jello.module.impl.combat.wtap.NormalWTap;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.play.client.CUseEntityPacket;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.util.concurrent.ThreadLocalRandom;

/** LB ModuleSuperKnockback (WTap alias, 7be2a92), driven by actual attack packets. */
public class WTap extends ModuleWithModuleSettings {
    private int lastAttackTick = Integer.MIN_VALUE;

    public WTap() {
        super(ModuleCategory.COMBAT, "WTap", "Increase knockback with a sprint reset", new NormalWTap(), new LegitWTap());
        registerSetting(new NumberSetting<>("HurtTime", "Maximum target hurt ticks", 10, 0, 10, 1));
        registerSetting(new NumberSetting<>("Chance", "Chance per attack (%)", 100, 0, 100, 1));
        registerSetting(new BooleanSetting("Only On Move", "Require movement input", true));
        registerSetting(new BooleanSetting("Only Forward", "Require forward movement without strafing", true));
        registerSetting(new BooleanSetting("Only On Ground", "Require grounded player", false));
        registerSetting(new BooleanSetting("Not In Water", "Skip water and bubble columns", true));
        registerSetting(new BooleanSetting("Only Facing", "Only tap when the enemy faces us", false));
    }

    @Override
    public void onEnable() {
        reset();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        reset();
        super.onDisable();
    }

    private void reset() {
        lastAttackTick = Integer.MIN_VALUE;
        for (Module mode : moduleArray) if (mode instanceof LegitWTap legit) legit.reset();
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) { reset(); }

    @EventTarget
    @LowestPriority
    public void onAttack(EventSendPacket event) {
        if (!isEnabled() || event.cancelled || mc.player == null || mc.world == null || mc.getConnection() == null
                || mc.currentScreen != null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.player.isPassenger() || mc.player.isElytraFlying()
                || lastAttackTick == mc.player.ticksExisted || !(event.packet instanceof CUseEntityPacket use)
                || use.getAction() != CUseEntityPacket.Action.ATTACK) return;
        if (!(use.getEntityFromWorld(mc.world) instanceof LivingEntity target) || !target.isAlive()
                || target.hurtTime > getNumberValueBySettingName("HurtTime") || !shouldOperate(target)
                || Criticals.wouldDoCriticalHit() || Criticals.willInjectCritical(target)
                || ThreadLocalRandom.current().nextDouble(100.0) >= getNumberValueBySettingName("Chance")) return;
        lastAttackTick = mc.player.ticksExisted;
        Module mode = getModWithTypeSetToName();
        if (mode instanceof NormalWTap normal) normal.tap();
        else if (mode instanceof LegitWTap legit) legit.tap();
    }

    private boolean shouldOperate(LivingEntity target) {
        if (getBooleanValueFromSettingName("Only On Move")) {
            float forward = mc.player.movementInput.moveForward;
            float sideways = mc.player.movementInput.moveStrafe;
            if (forward == 0.0F && sideways == 0.0F) return false;
            if (getBooleanValueFromSettingName("Only Forward") && (forward <= 0.0F || sideways != 0.0F)) return false;
        }
        if (getBooleanValueFromSettingName("Only On Ground") && !mc.player.isOnGround()) return false;
        if (getBooleanValueFromSettingName("Not In Water") && mc.player.isInWaterOrBubbleColumn()) return false;
        return !getBooleanValueFromSettingName("Only Facing")
                || target.getLookVec().dotProduct(mc.player.getPositionVec().subtract(target.getPositionVec())) >= 0.0;
    }

    @EventTarget
    public void onInput(EventMoveInput event) {
        if (isEnabled() && getModWithTypeSetToName() instanceof LegitWTap legit) legit.onInput(event);
    }
}
