package com.mentalfrostbyte.jello.module.impl.combat.killaura;

import java.util.concurrent.ThreadLocalRandom;

public class ClickDelayCalculator {
    private double currentCPS = 10.0;
    private double targetCPS = 10.0;
    private long lastCpsUpdateTime = System.currentTimeMillis();
    
    private double minCPS;
    private double maxCPS;
    private double lastDelay = 0.0;
    private double lastDelay2 = 0.0;
    private double fatigueLevel = 0.0;
    private double rhythmState = 0.0;
    private int burstCounter = 0;
    private boolean inBurst = false;

    public void setMinMax(double minCPS, double maxCPS) {
        this.minCPS = minCPS;
        this.maxCPS = maxCPS;
    }

    public ClickDelayCalculator(double minCPS, double maxCPS) {
        this.minCPS = minCPS;
        this.maxCPS = maxCPS;
    }

    private double skewedRandom(double min, double max, double skew) {
        double range = max - min;
        double uniform = ThreadLocalRandom.current().nextDouble();
        double skewed = Math.pow(uniform, skew);
        return min + skewed * range;
    }

    private double fatTailNoise(double scale) {
        double u1 = ThreadLocalRandom.current().nextDouble();
        double u2 = ThreadLocalRandom.current().nextDouble();
        double normal = Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2.0 * Math.PI * u2);
        
        if (ThreadLocalRandom.current().nextDouble() < 0.1) {
            normal *= 3.0;
        }
        
        return normal * scale;
    }

    public long getClickDelay() {
        long now = System.currentTimeMillis();
        
        fatigueLevel = Math.min(1.0, fatigueLevel + 0.005);
        if (ThreadLocalRandom.current().nextDouble() < 0.02) {
            fatigueLevel = Math.max(0.0, fatigueLevel - 0.1);
        }

        long changeInterval = (long) (300 + skewedRandom(0, 1200, 0.7 + fatigueLevel * 0.3));
        if (now - lastCpsUpdateTime > changeInterval) {
            lastCpsUpdateTime = now;
            double fatigueFactor = 1.0 - fatigueLevel * 0.3;
            targetCPS = (minCPS + ThreadLocalRandom.current().nextDouble() * (maxCPS - minCPS)) * fatigueFactor;
        }

        double smoothingFactor = skewedRandom(0.05, 0.3, 0.8 + fatigueLevel * 0.4);
        currentCPS += (targetCPS - currentCPS) * smoothingFactor;

        double baseDelay = 1000.0 / currentCPS;

        if (!inBurst && ThreadLocalRandom.current().nextDouble() < 0.08) {
            inBurst = true;
            burstCounter = 3 + ThreadLocalRandom.current().nextInt(5);
        } else if (inBurst) {
            burstCounter--;
            if (burstCounter <= 0) {
                inBurst = false;
            }
        }

        if (inBurst) {
            baseDelay *= (0.85 + ThreadLocalRandom.current().nextDouble() * 0.1);
        }

        rhythmState = (rhythmState * 0.7) + (ThreadLocalRandom.current().nextDouble() * 0.3);
        double rhythmVariation = (rhythmState - 0.5) * 20.0;
        baseDelay += rhythmVariation;

        double correlationFactor = skewedRandom(0.1, 0.5, 1.2);
        if (lastDelay > 0 && lastDelay2 > 0) {
            double momentum = (lastDelay - lastDelay2) * correlationFactor;
            baseDelay += momentum * ThreadLocalRandom.current().nextGaussian();
        }

        double noise = fatTailNoise(12.0 + fatigueLevel * 8.0);
        baseDelay += noise;

        if (ThreadLocalRandom.current().nextDouble() < 0.05) {
            baseDelay += skewedRandom(-30, 30, 0.6);
        }

        baseDelay = Math.max(50.0, Math.min(baseDelay, 400.0));

        lastDelay2 = lastDelay;
        lastDelay = baseDelay;
        
        return (long) baseDelay;
    }
}