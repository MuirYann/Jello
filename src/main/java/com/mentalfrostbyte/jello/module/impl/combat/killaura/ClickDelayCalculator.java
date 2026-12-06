package com.mentalfrostbyte.jello.module.impl.combat.killaura;

import java.util.concurrent.ThreadLocalRandom;

/** Samples once per click; querying a deadline must never change it. */
public class ClickDelayCalculator {
    private double minCPS;
    private double maxCPS;
    private long clickDelayNanos;

    public ClickDelayCalculator(double minCPS, double maxCPS) {
        this.setMinMax(minCPS, maxCPS);
    }

    public void setMinMax(double minCPS, double maxCPS) {
        double first = sanitizeCps(minCPS);
        double second = sanitizeCps(maxCPS);
        double min = Math.min(first, second);
        double max = Math.max(first, second);
        if (this.clickDelayNanos == 0L || this.minCPS != min || this.maxCPS != max) {
            this.minCPS = min;
            this.maxCPS = max;
            this.nextClickDelay();
        }
    }

    private static double sanitizeCps(double cps) {
        return Double.isFinite(cps) ? Math.max(1.0D, Math.min(20.0D, cps)) : 8.0D;
    }

    public long getClickDelay() {
        return Math.round(this.clickDelayNanos / 1_000_000.0D);
    }

    public long getClickDelayNanos() {
        return this.clickDelayNanos;
    }

    /** Advance only after a click was consumed, including a configured intentional miss. */
    public long nextClickDelay() {
        double cps = this.minCPS == this.maxCPS ? this.minCPS
                : ThreadLocalRandom.current().nextDouble(this.minCPS, this.maxCPS);
        this.clickDelayNanos = Math.round(1_000_000_000.0D / cps);
        return this.clickDelayNanos;
    }
}
