/*
 * Adapted from LiquidBounce's TargetTracker and aiming utilities.
 * Copyright (c) 2015-2026 CCBlueX. Licensed under GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat.support;

/** Math shared by combat adapters; does not initialize Minecraft or OpenGL. */
public final class CombatMath {
    private CombatMath() { }

    public static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public static float wrap(float degrees) {
        float wrapped = degrees % 360.0F;
        if (wrapped >= 180.0F) wrapped -= 360.0F;
        if (wrapped < -180.0F) wrapped += 360.0F;
        return wrapped;
    }

    public static float approach(float current, float desired, float maxChange) {
        return current + (float) clamp(wrap(desired - current), -maxChange, maxChange);
    }

    public static double boxedDistanceSquared(double x, double y, double z,
                                              double minX, double minY, double minZ,
                                              double maxX, double maxY, double maxZ) {
        double dx = x - clamp(x, minX, maxX);
        double dy = y - clamp(y, minY, maxY);
        double dz = z - clamp(z, minZ, maxZ);
        return dx * dx + dy * dy + dz * dz;
    }

    /** 1.16 bow pull curve, in blocks per game tick. */
    public static double bowSpeed(int useTicks) {
        double pull = Math.max(0, useTicks) / 20.0;
        return Math.min(1.0, (pull * pull + 2.0 * pull) / 3.0) * 3.0;
    }

    /**
     * Low trajectory solution including discrete arrow drag and gravity. The
     * inherited velocity follows the 1.16 projectile launch path. Returns
     * {yaw, pitch, flightTicks}, or null if the shot cannot reach the target.
     * Movement extrapolation is intentionally capped to avoid runaway leads.
     */
    public static double[] bowIntercept(double dx, double dy, double dz,
                                        double targetVX, double targetVY, double targetVZ,
                                        double inheritedVX, double inheritedVY, double inheritedVZ,
                                        double speed, boolean predict) {
        if (!Double.isFinite(speed) || speed < 0.1) return null;
        double previousTime = 0.0;
        double previous = Double.POSITIVE_INFINITY;
        for (double time = 0.25; time <= 160.0; time += 0.25) {
            double required = requiredSpeed(time, dx, dy, dz, targetVX, targetVY, targetVZ,
                    inheritedVX, inheritedVY, inheritedVZ, predict);
            if (required <= speed && previous > 0.0) {
                double lo = previousTime;
                double hi = time;
                for (int iteration = 0; iteration < 28; iteration++) {
                    double mid = (lo + hi) * 0.5;
                    if (requiredSpeed(mid, dx, dy, dz, targetVX, targetVY, targetVZ,
                            inheritedVX, inheritedVY, inheritedVZ, predict) > speed) lo = mid;
                    else hi = mid;
                }
                double flight = (lo + hi) * 0.5;
                double[] velocity = requiredVelocity(flight, dx, dy, dz, targetVX, targetVY, targetVZ,
                        inheritedVX, inheritedVY, inheritedVZ, predict);
                double horizontal = Math.hypot(velocity[0], velocity[2]);
                return new double[]{Math.toDegrees(Math.atan2(velocity[2], velocity[0])) - 90.0,
                        -Math.toDegrees(Math.atan2(velocity[1], horizontal)), flight};
            }
            previous = required - speed;
            previousTime = time;
        }
        return null;
    }

    private static double requiredSpeed(double time, double dx, double dy, double dz,
                                         double vx, double vy, double vz,
                                         double ivx, double ivy, double ivz, boolean predict) {
        double[] velocity = requiredVelocity(time, dx, dy, dz, vx, vy, vz, ivx, ivy, ivz, predict);
        return Math.sqrt(velocity[0] * velocity[0] + velocity[1] * velocity[1] + velocity[2] * velocity[2]);
    }

    private static double[] requiredVelocity(double time, double dx, double dy, double dz,
                                             double vx, double vy, double vz,
                                             double ivx, double ivy, double ivz, boolean predict) {
        // Partial final tick, matching move -> drag -> gravity in AbstractArrowEntity.tick.
        int ticks = (int) time;
        double fraction = time - ticks;
        double dragPower = Math.pow(0.99, ticks);
        double sum = (1.0 - dragPower) / 0.01 + fraction * dragPower;
        double gravityDisplacement = 0.05 / 0.01 * (time - sum);
        double lead = predict ? Math.min(time, 20.0) : 0.0;
        return new double[]{(dx + clamp(vx, -1.5, 1.5) * lead) / sum - ivx,
                (dy + clamp(vy, -1.5, 1.5) * lead + gravityDisplacement) / sum - ivy,
                (dz + clamp(vz, -1.5, 1.5) * lead) / sum - ivz};
    }
}
