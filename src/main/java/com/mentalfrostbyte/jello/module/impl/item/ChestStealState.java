package com.mentalfrostbyte.jello.module.impl.item;

/** Timing and per-tick click limits for one open chest, independent of rendering. */
final class ChestStealState {
    private Object container;
    private long openedAt;
    private long lastActionAt;
    private long nextDelay;
    private long idleAt;
    private boolean acted;
    private boolean idle;
    private int actionTick;
    private int actionsThisTick;

    boolean isFor(Object container) {
        return this.container == container;
    }

    void open(Object container, long now) {
        reset();
        this.container = container;
        this.openedAt = now;
        this.lastActionAt = now;
    }

    boolean ready(long now, long startDelay) {
        return this.container != null && now - this.openedAt >= Math.max(0L, startDelay)
                && (!this.acted || now - this.lastActionAt >= this.nextDelay);
    }

    int remainingBudget(int tick, int limit) {
        if (this.actionTick != tick) {
            this.actionTick = tick;
            this.actionsThisTick = 0;
        }
        return Math.max(0, Math.max(1, limit) - this.actionsThisTick);
    }

    void onAction(int tick, long now, long delay) {
        remainingBudget(tick, 1);
        this.actionsThisTick++;
        this.acted = true;
        this.lastActionAt = now;
        this.nextDelay = Math.max(0L, delay);
        this.idle = false;
    }

    void hasWork() {
        this.idle = false;
    }

    boolean mayClose(long now, long closeDelay) {
        if (!this.idle) {
            this.idle = true;
            this.idleAt = now;
        }
        return now - this.idleAt >= Math.max(0L, closeDelay);
    }

    void reset() {
        this.container = null;
        this.openedAt = this.lastActionAt = this.nextDelay = this.idleAt = 0L;
        this.acted = this.idle = false;
        this.actionTick = Integer.MIN_VALUE;
        this.actionsThisTick = 0;
    }
}
