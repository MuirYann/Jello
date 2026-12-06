/*
 * Delayed velocity behavior adapted from LiquidBounce ModuleVelocity.kt.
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

import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.network.play.server.SExplosionPacket;

/** Delays knockback only. Transaction, keepalive and world packets keep their normal timing. */
public final class DelayAntiKB extends BasicAntiKB {
    private final NumberSetting<Float> delayTicks;
    private final KnockbackDelayQueue<Runnable> pending = new KnockbackDelayQueue<>(256);

    public DelayAntiKB() {
        super("Delay", "Delays individual knockback impulses before applying Basic scaling");
        registerSetting(delayTicks = new NumberSetting<>("Delay", "Ticks before each impulse is applied", 7.0F, 0.0F, 40.0F, 1.0F));
    }

    @Override
    public void handleVelocity(SEntityVelocityPacket packet, AntiKBSession session, long tick) {
        enqueue(tick, () -> {
            if (session.isCurrent()) {
                super.handleVelocity(packet, session, tick);
            }
        });
    }

    @Override
    public void handleExplosion(SExplosionPacket packet, AntiKBSession session, long tick) {
        float x = packet.motionX;
        float y = packet.motionY;
        float z = packet.motionZ;
        packet.motionX = packet.motionY = packet.motionZ = 0.0F;
        try {
            // Apply the explosion once, immediately, without its knockback.
            session.connection.handleExplosion(packet);
        } finally {
            packet.motionX = x;
            packet.motionY = y;
            packet.motionZ = z;
        }
        enqueue(tick, () -> {
            if (session.isCurrent()) {
                applyExplosionImpulse(x, y, z, session);
            }
        });
    }

    private void enqueue(long tick, Runnable impulse) {
        int delay = VelocityMath.ticks(delayTicks.getCurrentValue(), 0, 40, 7);
        pending.drainDue(tick, Runnable::run);
        if (!pending.offer(tick, delay, impulse)) {
            // Bound memory without silently dropping already accepted impulses.
            pending.drainAll(Runnable::run);
            pending.offer(tick, delay, impulse);
        }
        pending.drainDue(tick, Runnable::run);
    }

    @Override
    public void tick(AntiKBSession session, long tick) {
        pending.drainDue(tick, Runnable::run);
    }

    @Override
    public void reset(boolean releasePending) {
        if (releasePending) {
            pending.drainAll(Runnable::run);
        } else {
            pending.clear();
        }
    }
}
