package com.mentalfrostbyte.jello.module.impl.combat.wtap;

/** Bounded LB WTap wait/block/wait sequence. Each call consumes one real movement input tick. */
public final class WTapSequence {
    private int delay;
    private int block;

    public boolean begin(int delayTicks, int blockTicks) {
        if (isActive()) return false;
        delay = Math.max(0, Math.min(10, delayTicks));
        block = Math.max(1, Math.min(10, blockTicks));
        return true;
    }

    public boolean blockNextInput() {
        if (delay > 0) {
            delay--;
            return false;
        }
        if (block > 0) {
            block--;
            return true;
        }
        return false;
    }

    public boolean isActive() {
        return delay > 0 || block > 0;
    }

    public void reset() {
        delay = 0;
        block = 0;
    }
}
