/*
 * Feasible attack reduction adapted from LiquidBounce VelocityReduce.kt.
 * https://github.com/CCBlueX/LiquidBounce/tree/7be2a92c2c79b4ce33b9d1dc87e9049940bdf335
 * Copyright (c) 2015 - 2026 CCBlueX
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the GNU General Public License, version 3 or any later version, WITHOUT ANY
 * WARRANTY; without even MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See https://www.gnu.org/licenses/ for the GNU General Public License.
 */
package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatActions;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatTargeting;
import com.mentalfrostbyte.jello.module.impl.player.Blink;
import com.mentalfrostbyte.jello.module.impl.world.FakeLag;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.MinecraftUtil;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.util.math.EntityRayTraceResult;
import net.minecraft.util.math.vector.Vector3d;

/** No inbound blink: the target must already be reachable and is checked again before each attack. */
public final class AttackReduceAntiKB extends AntiKBMode {
    private final NumberSetting<Float> keepAttackTicks = new NumberSetting<>("KeepAttackTick", "Maximum ticks in one attack burst", 5, 1, 20, 1);
    private final NumberSetting<Float> count = new NumberSetting<>("Once Count", "Total attacks per confirmed hit; at most one per tick", 1, 0, 20, 1);
    private final BooleanSetting onlySprint = new BooleanSetting("Only Sprint", "Require sprinting when arming a burst", true);
    private final BooleanSetting rayTrace = new BooleanSetting("RayTrace", "Require the original target to remain under the crosshair", true);
    private final BooleanSetting disableOnUse = new BooleanSetting("Disable on use", "Cancel reduction while using an item", true);
    private final BooleanSetting debug = new BooleanSetting("Debug", "Log completed attack bursts", false);
    private final NumberSetting<Float> horizontal = new NumberSetting<>("Horizontal", "Motion retained after each sent attack", 0.6F, 0, 1, 0.01F);
    private final NumberSetting<Float> vertical = new NumberSetting<>("Vertical", "Vertical motion retained after each sent attack", 1, 0, 1, 0.01F);
    private final KnockbackEvidence evidence = new KnockbackEvidence();
    private final AttackReduceState state = new AttackReduceState();
    private LivingEntity target;
    private long forwardTick = Long.MIN_VALUE;
    private float previousFallDistance;

    public AttackReduceAntiKB() {
        super("AttackReduce", "Uses a bounded burst of reachable attacks to reduce motion");
        registerSetting(keepAttackTicks, count, onlySprint, rayTrace, disableOnUse, debug, horizontal, vertical);
        registerSetting(new BooleanSetting("Players", "Allow player targets", true));
        registerSetting(new BooleanSetting("Monsters", "Allow hostile mob targets", false));
        registerSetting(new BooleanSetting("Animals", "Allow animal and villager targets", false));
        registerSetting(new BooleanSetting("Invisible", "Allow invisible targets", false));
        registerSetting(new BooleanSetting("Anti-Bot", "Exclude entities identified as bots", true));
        registerSetting(new BooleanSetting("Teams", "Allow teammates", false));
        // Preserve user config keys while retiring unsupported packet withholding / sprint spoofing.
        registerSetting(new BooleanSetting("UseC0B", "Legacy sprint spoofing setting (inactive)", false));
        registerSetting(new BooleanSetting("Attacking Alink", "Legacy packet hold setting (inactive)", false));
        registerSetting(new BooleanSetting("Alink If hurt Air", "Legacy packet hold setting (inactive)", false));
        registerSetting(new NumberSetting<>("AirAlinkDelay(MS)", "Legacy packet hold setting (inactive)", 1000, 50, 3000, 50));
        registerSetting(new BooleanSetting("AutoSprint", "Legacy forced sprint setting (inactive)", false));
        registerSetting(new BooleanSetting("Ground JumpReset", "Legacy setting (inactive); use JumpReset mode", false));
    }

    @Override
    public boolean needsDamageEvents() {
        return true;
    }

    @Override
    public void onDamage(AntiKBSession session, long tick) {
        if (hasPacketBufferConflict() || previousFallDistance > 2.5F || session.player.fallDistance > 2.5F) {
            evidence.clear();
        } else {
            evidence.damage(tick);
        }
    }

    @Override
    public void handleVelocity(SEntityVelocityPacket packet, AntiKBSession session, long tick) {
        if (hasPacketBufferConflict()) {
            evidence.clear();
            cancelBurst();
        } else {
            evidence.velocity(tick, packet.motionX, packet.motionZ);
        }
        super.handleVelocity(packet, session, tick);
    }

    @Override
    public void tick(AntiKBSession session, long tick) {
        if (hasPacketBufferConflict() || session.player.abilities.isFlying || session.player.isPassenger()
                || disableOnUse.getCurrentValue() && session.player.isHandActive()) {
            cancelBurst();
            evidence.clear();
            return;
        }
        if (evidence.consume(tick)) {
            LivingEntity candidate = crosshairTarget();
            if ((!onlySprint.getCurrentValue() || session.player.isSprinting()) && validTarget(candidate, session)) {
                target = candidate;
                state.arm(tick, target.getEntityId(), VelocityMath.ticks(count.getCurrentValue(), 0, 20, 1),
                        VelocityMath.ticks(keepAttackTicks.getCurrentValue(), 1, 20, 5));
            }
        }
        if (target == null || !validTarget(target, session)
                || rayTrace.getCurrentValue() && crosshairTarget() != target
                || !state.canAttack(tick, target.getEntityId())) {
            cancelBurst();
            return;
        }
        Vector3d before = session.player.getMotion();
        boolean wasSprinting = session.player.isSprinting();
        // Same policy as LB Reduce: no local vanilla sprint attack multiplication on top of this one.
        session.player.setSprinting(false);
        if (!CombatActions.attack(target, true)) {
            session.player.setSprinting(wasSprinting);
            cancelBurst();
            return;
        }
        float h = VelocityMath.bounded(horizontal.getCurrentValue(), 0, 1, 0.6F);
        float v = VelocityMath.bounded(vertical.getCurrentValue(), 0, 1, 1.0F);
        session.player.setMotion(before.x * h, before.y * v, before.z * h);
        state.attacked(tick);
        forwardTick = tick;
        if (state.remaining() == 0) {
            target = null;
            if (debug.getCurrentValue()) {
                MinecraftUtil.addChatMessage("[AttackReduce] Completed configured attack burst");
            }
        }
    }

    private LivingEntity crosshairTarget() {
        return mc.objectMouseOver instanceof EntityRayTraceResult hit && hit.getEntity() instanceof LivingEntity living
                ? living : null;
    }

    private boolean validTarget(LivingEntity entity, AntiKBSession session) {
        return CombatTargeting.valid(this, entity, 3.0D)
                && entity.canBeCollidedWith() && session.player.canEntityBeSeen(entity);
    }

    private boolean hasPacketBufferConflict() {
        Client client = Client.getInstance();
        if (client == null || client.moduleManager == null) {
            return true;
        }
        Blink blink = (Blink) client.moduleManager.getModuleByClass(Blink.class);
        FakeLag fakeLag = (FakeLag) client.moduleManager.getModuleByClass(FakeLag.class);
        return blink != null && blink.isEnabled() || fakeLag != null && fakeLag.isEnabled();
    }

    @Override
    public void moveInput(EventMoveInput event, AntiKBSession session, long tick) {
        if (forwardTick == tick) {
            event.forward = 1.0F;
        }
        previousFallDistance = session.player.fallDistance;
    }

    private void cancelBurst() {
        target = null;
        state.clear();
    }

    @Override
    public void reset(boolean releasePending) {
        evidence.clear();
        state.reset();
        target = null;
        forwardTick = Long.MIN_VALUE;
        previousFallDistance = 0;
    }
}
