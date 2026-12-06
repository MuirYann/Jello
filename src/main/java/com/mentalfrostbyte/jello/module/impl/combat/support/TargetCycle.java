/*
 * Target tracking adapted from LiquidBounce (CCBlueX, 2015-2026).
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.combat.support;

import java.util.List;

/** A bounded, tick-based target lock. No wall-clock expiry or stale entity indexes. */
public final class TargetCycle<T> {
    private T target;
    private int remaining;
    private boolean advance;
    private String previousMode;

    public T select(List<T> candidates, String mode, int switchTicks) {
        if (candidates.isEmpty()) {
            reset();
            return null;
        }
        if (!mode.equals(previousMode)) {
            reset();
            previousMode = mode;
        }
        int index = target == null ? -1 : candidates.indexOf(target);
        if (index < 0) {
            target = candidates.get(0);
            remaining = Math.max(1, switchTicks);
            advance = false;
        } else if (("Switch".equals(mode) && --remaining <= 0) || advance) {
            target = candidates.get((index + 1) % candidates.size());
            remaining = Math.max(1, switchTicks);
            advance = false;
        }
        return target;
    }

    public void attacked(String mode) {
        advance = "Multi".equals(mode) || "Multi2".equals(mode);
    }

    public void reset() {
        target = null;
        remaining = 0;
        advance = false;
        previousMode = null;
    }
}
