package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

/** Pure movement arithmetic shared only by the Rise Speed port. */
public final class RiseSpeedMath {
    private RiseSpeedMath() { }

    public static float direction(float yaw, float forward, float strafe) {
        if (forward < 0) yaw += 180;
        float factor = forward < 0 ? -0.5F : forward > 0 ? 0.5F : 1;
        if (strafe > 0) yaw -= 90 * factor;
        if (strafe < 0) yaw += 90 * factor;
        return yaw;
    }

    public static double predictedMotion(double motion, int ticks) {
        for (int i = 0; i < ticks; i++) motion = (motion - 0.08) * 0.98F;
        return motion;
    }

    public static double angleDifference(double first, double second) {
        double delta = (first - second) % 360;
        if (delta >= 180) delta -= 360;
        if (delta < -180) delta += 360;
        return Math.abs(delta);
    }

    public static double bunnySpeed(double previous, double allowed, int airTicks,
                                    double groundMultiplier, double slope) {
        return airTicks == 0 ? allowed * groundMultiplier
                : airTicks == 1 ? previous - slope * (previous - allowed)
                : previous - previous / 159.9F;
    }

    /** EntityTickComponent's crG reset predicate; native velocities use 1/8000 units. */
    public static boolean boostVelocity(int x, int y, int z) {
        return y / 8000.0 > 0.1 && Math.hypot(x / 8000.0, z / 8000.0) > 0.2;
    }

    public static double trim(double value) { return Math.abs(value) < 0.005 ? 0 : value; }
}
