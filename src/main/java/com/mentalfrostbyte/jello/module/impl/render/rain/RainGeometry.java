package com.mentalfrostbyte.jello.module.impl.render.rain;

/** Small world-independent rules shared by the rain scan and render paths. */
public final class RainGeometry {
    public static final int MIN_DISTANCE = 8;
    public static final int DEFAULT_DISTANCE = 32;
    public static final int MAX_DISTANCE = 96;
    public static final int REFRESH_TICKS = 20;
    public static final int MAX_STRIP_LENGTH = 8;

    private RainGeometry() { }

    public static int distance(float configured) {
        return Float.isFinite(configured)
                ? Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, Math.round(configured))) : DEFAULT_DISTANCE;
    }

    /** Bilinear exposure at shared world-space vertices, including the sheltered side of an eave. */
    public static float exposure(double fractionX, double fractionZ, int ceiling,
                                 int h00, int h10, int h01, int h11) {
        double x = Math.max(0.0D, Math.min(1.0D, fractionX));
        double z = Math.max(0.0D, Math.min(1.0D, fractionZ));
        double a = (h00 <= ceiling ? 1.0D : 0.0D) * (1.0D - x)
                + (h10 <= ceiling ? 1.0D : 0.0D) * x;
        double b = (h01 <= ceiling ? 1.0D : 0.0D) * (1.0D - x)
                + (h11 <= ceiling ? 1.0D : 0.0D) * x;
        return (float) (a * (1.0D - z) + b * z);
    }

    /** Portion of a falling streak above the local rain-blocking height; zero under a roof. */
    public static double visibleStreak(double top, double length, int rainHeight) {
        if (!Double.isFinite(top) || !Double.isFinite(length) || length <= 0.0D) return 0.0D;
        return Math.max(0.0D, Math.min(1.0D, (top - rainHeight) / length));
    }

    public static float distanceFade(double x, double z, double cameraX, double cameraZ, float range) {
        double dx = x - cameraX, dz = z - cameraZ;
        return (float) Math.max(0.0D, Math.min(1.0D,
                (range * range - dx * dx - dz * dz) / Math.max(1.0F, range * 6.0F)));
    }

    public static boolean intersectsRange(double x0, double z0, double x1, double z1,
                                          double cameraX, double cameraZ, float range) {
        double dx = Math.max(x0, Math.min(x1, cameraX)) - cameraX;
        double dz = Math.max(z0, Math.min(z1, cameraZ)) - cameraZ;
        return dx * dx + dz * dz <= range * range;
    }
}
