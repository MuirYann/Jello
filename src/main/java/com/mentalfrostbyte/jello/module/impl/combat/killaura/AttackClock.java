package com.mentalfrostbyte.jello.module.impl.combat.killaura;

/** Monotonic click deadlines, preserving sub-tick remainder without catch-up bursts. */
public final class AttackClock {
    private static final long TICK_NANOS = 50_000_000L;
    private long nextAttackAt;
    private boolean scheduled;

    public void reset() {
        this.scheduled = false;
    }

    public boolean isReady(long now) {
        return !this.scheduled || now - this.nextAttackAt >= 0L;
    }

    public void consume(long now, long intervalNanos) {
        long interval = Math.max(TICK_NANOS, intervalNanos);
        // Ordinary 20 Hz quantization retains its remainder (8 CPS alternates 2/3 ticks).
        // An aim, defensive or lag stall starts a fresh interval instead of banking clicks.
        if (!this.scheduled || now - this.nextAttackAt >= TICK_NANOS) {
            this.nextAttackAt = now + interval;
        } else {
            this.nextAttackAt += interval;
            if (now - this.nextAttackAt >= 0L) {
                this.nextAttackAt = now + interval;
            }
        }
        this.scheduled = true;
    }
}
