/*
 * Jump Reset adapted from LiquidBounce VelocityJumpReset.kt.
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
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.network.play.server.SEntityVelocityPacket;

import java.util.concurrent.ThreadLocalRandom;

public final class JumpResetAntiKB extends AntiKBMode {
    private final NumberSetting<Float> chance = new NumberSetting<>("Chance", "Chance to jump on an eligible hit", 100, 0, 100, 1);
    private final BooleanSetting byHits = new BooleanSetting("JumpByReceivedHits", "Count previous confirmed hits before jumping", false);
    private final NumberSetting<Float> hits = new NumberSetting<>("HitsUntilJump", "Previous hits required before jumping", 2, 0, 10, 1);
    private final BooleanSetting byDelay = new BooleanSetting("JumpByDelay", "Use an input-tick cooldown when hit counting is disabled", true);
    private final NumberSetting<Float> ticks = new NumberSetting<>("UntilJump", "Input ticks between automatic jumps", 2, 0, 20, 1);
    private final KnockbackEvidence evidence = new KnockbackEvidence();
    private final JumpResetState state = new JumpResetState();
    private float previousFallDistance;

    public JumpResetAntiKB() {
        super("JumpReset", "Jumps through movement input on eligible sprinting hurt ticks");
        registerSetting(chance, byHits, hits, byDelay, ticks);
    }

    @Override
    public boolean needsDamageEvents() {
        return true;
    }

    @Override
    public void onDamage(AntiKBSession session, long tick) {
        // MC 1.16.4 cannot identify the exact damage type. Reject a recent significant fall.
        if (previousFallDistance > 2.5F || session.player.fallDistance > 2.5F) {
            evidence.clear();
        } else {
            evidence.damage(tick);
        }
    }

    @Override
    public void handleVelocity(SEntityVelocityPacket packet, AntiKBSession session, long tick) {
        evidence.velocity(tick, packet.motionX, packet.motionZ);
        super.handleVelocity(packet, session, tick);
    }

    @Override
    public void moveInput(EventMoveInput event, AntiKBSession session, long tick) {
        boolean confirmed = session.player.hurtTime == 9 && evidence.consume(tick);
        boolean safe = !session.player.isInWater() && !session.player.isInLava()
                && !session.player.isOnLadder() && !session.player.isPassenger()
                && !session.player.abilities.isFlying && !session.player.isHandActive();
        if (state.input(tick, confirmed, session.player.hurtTime, session.player.isOnGround(),
                session.player.isSprinting(), event.jumping, safe, byHits.getCurrentValue(),
                VelocityMath.ticks(hits.getCurrentValue(), 0, 10, 2), byDelay.getCurrentValue(),
                VelocityMath.ticks(ticks.getCurrentValue(), 0, 20, 2),
                VelocityMath.rollChance(chance.getCurrentValue(), ThreadLocalRandom.current().nextDouble()))) {
            event.jumping = true;
        }
        previousFallDistance = session.player.fallDistance;
    }

    @Override
    public void reset(boolean releasePending) {
        evidence.clear();
        state.reset();
        previousFallDistance = 0;
    }
}
