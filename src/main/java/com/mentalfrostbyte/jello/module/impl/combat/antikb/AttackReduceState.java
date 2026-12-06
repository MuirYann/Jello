/*
 * Bounded attack burst adapted from LiquidBounce VelocityReduce.kt.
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

/** One target, a finite attack budget and at most one successful attack per game tick. */
public final class AttackReduceState {
    private int targetId = -1;
    private int remaining;
    private long expiresAt;
    private long lastAttackTick = Long.MIN_VALUE;

    public void arm(long tick, int targetId, int count, int windowTicks) {
        this.targetId = targetId;
        remaining = Math.max(0, Math.min(20, count));
        expiresAt = tick + Math.max(1, Math.min(20, windowTicks));
        // Keep lastAttackTick: a second damage event in the same tick cannot authorize a second attack.
    }

    public boolean canAttack(long tick, int currentTargetId) {
        if (remaining == 0 || tick >= expiresAt || currentTargetId != targetId) {
            clear();
            return false;
        }
        return tick != lastAttackTick;
    }

    public void attacked(long tick) {
        if (remaining > 0 && lastAttackTick != tick) {
            remaining--;
            lastAttackTick = tick;
        }
    }

    public int remaining() {
        return remaining;
    }

    public int remainingTicks(long tick) {
        return remaining > 0 ? (int) Math.max(0, expiresAt - tick) : 0;
    }

    public void clear() {
        targetId = -1;
        remaining = 0;
        expiresAt = 0;
    }

    public void reset() {
        clear();
        lastAttackTick = Long.MIN_VALUE;
    }
}
