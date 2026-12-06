/*
 * Input / velocity policy adapted from LiquidBounce VelocityModify.kt and VelocityJumpReset.kt.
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

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.network.play.server.SEntityVelocityPacket;

/** Preserves the user's local Jump Reset / Reduce settings. The historical name is no compatibility guarantee. */
public final class GrimAntiKB extends AntiKBMode {
    private final ModeSetting mode;
    private final NumberSetting<Float> reduceFactor;
    private final NumberSetting<Float> jumpDelay;
    private final BooleanSetting resetSprint;
    private final BooleanSetting onlyOnGround;
    private final KnockbackEvidence evidence = new KnockbackEvidence();
    private long jumpAt = -1;
    private float previousFallDistance;

    public GrimAntiKB() {
        super("Grim", "Local Jump Reset / horizontal scaling; historical config name");
        registerSetting(mode = new ModeSetting("Mode", "Local knockback behavior", 0, "Jump Reset", "Reduce"));
        registerSetting(reduceFactor = new NumberSetting<>("Reduce", "Horizontal velocity multiplier", 0.75F, 0.0F, 1.0F, 0.05F));
        registerSetting(jumpDelay = new NumberSetting<>("Jump Delay", "Input ticks before the jump", 0.0F, 0.0F, 2.0F, 1.0F));
        registerSetting(resetSprint = new BooleanSetting("Reset Sprint", "Stop sprinting when requesting the jump", true));
        registerSetting(onlyOnGround = new BooleanSetting("Only On Ground", "Do not arm a jump from an airborne impulse", true));
        mode.addObserver(setting -> reset(false));
    }

    @Override
    public boolean needsDamageEvents() {
        return true;
    }

    @Override
    public void onDamage(AntiKBSession session, long tick) {
        if (previousFallDistance > 2.5F || session.player.fallDistance > 2.5F) {
            evidence.clear();
        } else {
            evidence.damage(tick);
        }
    }

    @Override
    public void handleVelocity(SEntityVelocityPacket packet, AntiKBSession session, long tick) {
        if ("Reduce".equals(mode.getCurrentValue())) {
            float factor = VelocityMath.bounded(reduceFactor.getCurrentValue(), 0.0F, 1.0F, 0.75F);
            packet.motionX = VelocityMath.scaleProtocol(packet.motionX, factor);
            packet.motionZ = VelocityMath.scaleProtocol(packet.motionZ, factor);
        } else if (!onlyOnGround.getCurrentValue() || session.player.isOnGround()) {
            evidence.velocity(tick, packet.motionX, packet.motionZ);
        } else {
            evidence.clear();
        }
        // Preserve the user's vertical component and never buffer a transaction packet.
        super.handleVelocity(packet, session, tick);
    }

    @Override
    public void moveInput(EventMoveInput event, AntiKBSession session, long tick) {
        if (!"Jump Reset".equals(mode.getCurrentValue())) {
            return;
        }
        if (evidence.consume(tick)) {
            jumpAt = tick + VelocityMath.ticks(jumpDelay.getCurrentValue(), 0, 2, 0);
        }
        if (jumpAt >= 0 && tick >= jumpAt) {
            if (event.jumping || tick > jumpAt + 2) {
                jumpAt = -1;
            } else if (session.player.isOnGround() && session.player.isSprinting()
                    && !session.player.isInWater() && !session.player.isInLava()
                    && !session.player.isOnLadder() && !session.player.isPassenger()
                    && !session.player.abilities.isFlying && !session.player.isHandActive()) {
                jumpAt = -1;
                event.jumping = true;
                if (resetSprint.getCurrentValue()) {
                    session.player.setSprinting(false);
                }
            }
        }
        previousFallDistance = session.player.fallDistance;
    }

    @Override
    public void reset(boolean releasePending) {
        evidence.clear();
        jumpAt = -1;
        previousFallDistance = 0;
    }
}
