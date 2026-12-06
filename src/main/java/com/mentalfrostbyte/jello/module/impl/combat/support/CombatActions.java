/*
 * Java 1.16 adapter of LiquidBounce utils/combat/CombatExtensions.kt::attackEntity.
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat.support;

import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.client.Minecraft;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.potion.Effects;
import net.minecraft.util.Hand;

/** Protocol-aware attack and swing sequence without movement-boundary reservations. */
public final class CombatActions {
    private static final Minecraft mc = Minecraft.getInstance();
    private CombatActions() { }

    public static boolean attack(Entity target, boolean swing) {
        return attack(target, swing, true);
    }

    public static boolean attack(Entity target, boolean swing, boolean keepSprint) {
        return attack(target, swing, keepSprint, null);
    }

    /**
     * Dispatches an optional protocol-specific packet sequence immediately after ATTACK,
     * before cooldown reset and the modern post-attack swing.
     */
    public static boolean attack(Entity target, boolean swing, boolean keepSprint, Runnable afterAttack) {
        if (mc.player == null || mc.world == null || mc.playerController == null || mc.getConnection() == null
                || !mc.player.isAlive() || mc.player.isSpectator() || target == null || target == mc.player
                || target.removed || !target.isAlive() || target.world != mc.world
                || mc.world.getEntityByID(target.getEntityId()) != target) return false;
        boolean legacy = JelloPortal.getVersion().olderThanOrEqualTo(ProtocolVersion.v1_8);
        // This is the protocol-dependent order in LiquidBounce itself.
        if (legacy && swing) mc.player.swingArm(Hand.MAIN_HAND);
        if (keepSprint) {
            mc.playerController.syncCurrentPlayItem();
            mc.getConnection().sendPacket(new CUseEntityPacket(target, mc.player.isSneaking()));
            if (afterAttack != null) afterAttack.run();
            if (target instanceof LivingEntity living) {
                if (EnchantmentHelper.getModifierForCreature(mc.player.getHeldItemMainhand(), living.getCreatureAttribute()) > 0) {
                    mc.player.onEnchantmentCritical(target);
                }
                if (mc.player.fallDistance > 0 && !mc.player.isOnGround() && !mc.player.isOnLadder()
                        && !mc.player.isInWater() && !mc.player.isPotionActive(Effects.BLINDNESS)
                        && !mc.player.isPassenger() && !mc.player.isSprinting()) {
                    mc.player.onCriticalHit(target);
                }
            }
        } else {
            mc.playerController.attackEntity(mc.player, target);
            if (afterAttack != null) afterAttack.run();
        }
        mc.player.resetCooldown();
        if (!legacy && swing) mc.player.swingArm(Hand.MAIN_HAND);
        return true;
    }
}
