/*
 * Jump policy adapted from LiquidBounce VelocityJumpReset.kt for MC 1.16.4.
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

/** The hit cooldown counts confirmed previous hits, as in LB; the tick cooldown counts input ticks. */
public final class JumpResetState {
    private int limit;
    private long lastInputTick = Long.MIN_VALUE;

    public boolean input(long tick, boolean confirmedHit, int hurtTime, boolean onGround,
                         boolean sprinting, boolean alreadyJumping, boolean safe,
                         boolean byHits, int hitsUntilJump, boolean byDelay, int ticksUntilJump,
                         boolean passesChance) {
        if (lastInputTick == tick) {
            return false;
        }
        lastInputTick = tick;
        boolean cooldown = byHits ? limit >= Math.max(0, hitsUntilJump)
                : !byDelay || limit >= Math.max(0, ticksUntilJump);
        if (confirmedHit && hurtTime == 9 && onGround && sprinting && !alreadyJumping
                && safe && cooldown && passesChance) {
            limit = 0;
            return true;
        }
        if (!byHits || confirmedHit && hurtTime == 9) {
            limit = Math.min(1_000_000, limit + 1);
        }
        return false;
    }

    public void reset() {
        limit = 0;
        lastInputTick = Long.MIN_VALUE;
    }
}
