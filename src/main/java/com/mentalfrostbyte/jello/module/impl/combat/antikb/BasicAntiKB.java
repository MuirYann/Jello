/*
 * Basic modification adapted from LiquidBounce VelocityModify.kt for MC 1.16.4.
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

import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.network.play.server.SExplosionPacket;
import net.minecraft.util.math.vector.Vector3d;

import java.util.concurrent.ThreadLocalRandom;

public class BasicAntiKB extends AntiKBMode {
    private final BooleanSetting explosions;
    private final NumberSetting<Float> horizontal;
    private final NumberSetting<Float> vertical;
    private final NumberSetting<Float> motionHorizontal;
    private final NumberSetting<Float> motionVertical;
    private final NumberSetting<Float> chance;
    private final ModeSetting filter;
    private final BooleanSetting onlyMove;

    public BasicAntiKB() {
        this("Basic", "Scales incoming velocity and explosion impulses");
    }

    protected BasicAntiKB(String name, String description) {
        super(name, description);
        // Keep the original config keys; the signed range also permits LB's reversal behavior.
        registerSetting(explosions = new BooleanSetting("Explosions", "Modify explosion knockback while retaining explosion effects", true));
        registerSetting(horizontal = new NumberSetting<>("H-Multiplier", "Horizontal velocity multiplier", 0.0F, -1.0F, 1.0F, 0.01F));
        registerSetting(vertical = new NumberSetting<>("V-Multiplier", "Vertical velocity multiplier", 0.0F, -1.0F, 1.0F, 0.01F));
        registerSetting(motionHorizontal = new NumberSetting<>("MotionHorizontal", "Keep this fraction of current horizontal motion when H is zero", 0.0F, 0.0F, 1.0F, 0.01F));
        registerSetting(motionVertical = new NumberSetting<>("MotionVertical", "Keep this fraction of current vertical motion when V is zero", 0.0F, 0.0F, 1.0F, 0.01F));
        registerSetting(chance = new NumberSetting<>("Chance", "Percentage of impulses to modify", 100.0F, 0.0F, 100.0F, 1.0F));
        registerSetting(filter = new ModeSetting("Filter", "When incoming knockback is modified", 0, "Always", "On Ground", "In Air"));
        registerSetting(onlyMove = new BooleanSetting("OnlyMove", "Modify only with horizontal movement input", false));
    }

    protected final float horizontal() {
        return VelocityMath.bounded(horizontal.getCurrentValue(), -1.0F, 1.0F, 0.0F);
    }

    protected final float vertical() {
        return VelocityMath.bounded(vertical.getCurrentValue(), -1.0F, 1.0F, 0.0F);
    }

    protected final boolean shouldModify(AntiKBSession session) {
        if (!VelocityMath.rollChance(chance.getCurrentValue(), ThreadLocalRandom.current().nextDouble())) {
            return false;
        }
        if ("On Ground".equals(filter.getCurrentValue()) && !session.player.isOnGround()
                || "In Air".equals(filter.getCurrentValue()) && session.player.isOnGround()) {
            return false;
        }
        return !onlyMove.getCurrentValue() || session.player.movementInput != null
                && (session.player.movementInput.moveForward != 0.0F || session.player.movementInput.moveStrafe != 0.0F);
    }

    @Override
    public void handleVelocity(SEntityVelocityPacket packet, AntiKBSession session, long tick) {
        if (shouldModify(session)) {
            float h = horizontal();
            float v = vertical();
            // LB's all-zero setting leaves current motion intact by suppressing the replacement.
            if (h == 0.0F && v == 0.0F) {
                return;
            }
            Vector3d current = session.player.getMotion();
            packet.motionX = VelocityMath.replacementProtocol(packet.motionX, current.x, h, motionHorizontal.getCurrentValue());
            packet.motionY = VelocityMath.replacementProtocol(packet.motionY, current.y, v, motionVertical.getCurrentValue());
            packet.motionZ = VelocityMath.replacementProtocol(packet.motionZ, current.z, h, motionHorizontal.getCurrentValue());
        }
        session.connection.handleEntityVelocity(packet);
    }

    @Override
    public void handleExplosion(SExplosionPacket packet, AntiKBSession session, long tick) {
        if (explosions.getCurrentValue() && shouldModify(session)) {
            packet.motionX = VelocityMath.scaleExplosion(packet.motionX, horizontal());
            packet.motionY = VelocityMath.scaleExplosion(packet.motionY, vertical());
            packet.motionZ = VelocityMath.scaleExplosion(packet.motionZ, horizontal());
        }
        // Even a zero impulse must run the original explosion handler (blocks, particles and sound).
        session.connection.handleExplosion(packet);
    }

    protected final void applyExplosionImpulse(float x, float y, float z, AntiKBSession session) {
        if (explosions.getCurrentValue() && shouldModify(session)) {
            x = VelocityMath.scaleExplosion(x, horizontal());
            y = VelocityMath.scaleExplosion(y, vertical());
            z = VelocityMath.scaleExplosion(z, horizontal());
        }
        session.player.setMotion(session.player.getMotion().add(x, y, z));
    }
}
