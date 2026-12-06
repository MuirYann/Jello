/*
 * Damage/velocity pairing adapted from LiquidBounce VelocityReduce.kt.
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

/** 1.16.4 has no damage-source packet. Pair a hurt status with a nearby horizontal impulse. */
public final class KnockbackEvidence {
    private static final long UNSET = Long.MIN_VALUE;
    private long damageTick = UNSET;
    private long velocityTick = UNSET;

    public void damage(long tick) {
        damageTick = tick;
    }

    public void velocity(long tick, int x, int z) {
        if (x != 0 || z != 0) {
            velocityTick = tick;
        }
    }

    public boolean consume(long tick) {
        if (damageTick == UNSET || velocityTick == UNSET) {
            return false;
        }
        if (tick - damageTick > 3 || tick - velocityTick > 3) {
            clear();
            return false;
        }
        if (Math.abs(damageTick - velocityTick) > 2) {
            return false;
        }
        clear();
        return true;
    }

    public void clear() {
        damageTick = velocityTick = UNSET;
    }
}
