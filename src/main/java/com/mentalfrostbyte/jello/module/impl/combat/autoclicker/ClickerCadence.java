package com.mentalfrostbyte.jello.module.impl.combat.autoclicker;

import com.mentalfrostbyte.jello.module.impl.combat.killaura.AttackClock;

/** Tick-polled LB clicker semantics: held input, one attempt per tick, no stored clicks. */
public final class ClickerCadence {
    private final AttackClock clock = new AttackClock();
    private boolean held;
    private int lastClickTick = Integer.MIN_VALUE;

    public boolean poll(long now, int tick, boolean active, long intervalNanos) {
        if (!active) {
            reset();
            return false;
        }
        if (!held) {
            // The native input loop supplies the first click of a new press.
            held = true;
            lastClickTick = tick;
            clock.consume(now, intervalNanos);
            return false;
        }
        if (tick == lastClickTick || !clock.isReady(now)) {
            return false;
        }
        lastClickTick = tick;
        clock.consume(now, intervalNanos);
        return true;
    }

    public void recordNativeClick(long now, int tick, long intervalNanos) {
        held = true;
        lastClickTick = tick;
        clock.reset();
        clock.consume(now, intervalNanos);
    }

    public void reset() {
        held = false;
        lastClickTick = Integer.MIN_VALUE;
        clock.reset();
    }
}
