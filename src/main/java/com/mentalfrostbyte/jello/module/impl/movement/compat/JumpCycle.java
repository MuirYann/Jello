/*
 * Jump lifecycle adapted from LiquidBounce ModuleLongJump, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.compat;

/** A jump may still report grounded in its first move; only a later ground contact is a landing. */
public final class JumpCycle {
    private boolean jumped;
    private boolean airborne;
    private boolean pendingBoost;
    private boolean boosted;

    public void jump() {
        this.jumped = true;
        this.airborne = false;
        this.pendingBoost = true;
        this.boosted = false;
    }

    public boolean consumeBoost() {
        if (!this.pendingBoost) {
            return false;
        }
        this.pendingBoost = false;
        this.boosted = true;
        return true;
    }

    public boolean updateGround(boolean onGround) {
        if (!this.jumped) {
            return false;
        }
        if (!onGround) {
            this.airborne = true;
        } else if (this.airborne) {
            boolean finished = this.boosted;
            this.reset();
            return finished;
        }
        return false;
    }

    public boolean hasJumped() {
        return this.jumped;
    }

    public void reset() {
        this.jumped = false;
        this.airborne = false;
        this.pendingBoost = false;
        this.boosted = false;
    }
}
