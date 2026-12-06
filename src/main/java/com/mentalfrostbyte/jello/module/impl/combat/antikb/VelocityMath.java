/*
 * Adapted from LiquidBounce VelocityModify.kt / VelocityReduce.kt
 * https://github.com/CCBlueX/LiquidBounce/tree/7be2a92c2c79b4ce33b9d1dc87e9049940bdf335
 * Copyright (c) 2015 - 2026 CCBlueX
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License, version 3 or any later version.
 * This program is distributed WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See https://www.gnu.org/licenses/ for the GNU General Public License.
 */
package com.mentalfrostbyte.jello.module.impl.combat.antikb;

/** MC 1.16.4 velocity uses signed integers in 1/8000 blocks per tick; explosion uses floats. */
public final class VelocityMath {
    private VelocityMath() {
    }

    public static float bounded(float value, float minimum, float maximum, float fallback) {
        return Float.isFinite(value) ? Math.max(minimum, Math.min(maximum, value)) : fallback;
    }

    public static int ticks(float value, int minimum, int maximum, int fallback) {
        return (int) bounded(value, minimum, maximum, fallback);
    }

    /** Truncate both signs toward zero, like the native packet constructor; do not Math.round. */
    public static int scaleProtocol(int component, float factor) {
        return (int) (component * (double) bounded(factor, -1.0F, 1.0F, 1.0F));
    }

    public static int replacementProtocol(int incoming, double currentMotion, float factor, float motionFactor) {
        float scale = bounded(factor, -1.0F, 1.0F, 1.0F);
        if (scale != 0.0F) {
            return scaleProtocol(incoming, scale);
        }
        double replacement = currentMotion * bounded(motionFactor, 0.0F, 1.0F, 0.0F);
        if (!Double.isFinite(replacement)) {
            return 0;
        }
        // Match the native SEntityVelocityPacket constructor's representable velocity range.
        return (int) (Math.max(-3.9D, Math.min(3.9D, replacement)) * 8000.0D);
    }

    /** Explosion is an additive impulse; no current-motion fallback belongs here. */
    public static float scaleExplosion(float impulse, float factor) {
        if (!Float.isFinite(impulse)) {
            return 0.0F;
        }
        return impulse * bounded(factor, -1.0F, 1.0F, 1.0F);
    }

    public static boolean rollChance(float percentage, double roll) {
        float chance = bounded(percentage, 0.0F, 100.0F, 100.0F);
        return chance >= 100.0F || chance > 0.0F && roll < chance / 100.0D;
    }
}
