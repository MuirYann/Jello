package com.mentalfrostbyte.jello.module.impl.render.rain;

/** Deterministic exposure/roof clipping checks without Minecraft or OpenGL initialization. */
public final class RainGeometryCheck {
    private static int assertions;

    public static void main(String[] args) {
        check(RainGeometry.distance(999) == 96, "extended distance clamps to 96");
        check(RainGeometry.distance(-1) == 8, "minimum distance");
        check(RainGeometry.distance(Float.NaN) == 32, "invalid setting uses default");
        check(RainGeometry.distance(64) == 64, "long distance is retained");
        close(RainGeometry.exposure(0.5, 0.5, 64, 64, 64, 64, 64), 1, "open ground remains wet");
        close(RainGeometry.exposure(0.5, 0.5, 64, 70, 70, 70, 70), 0, "deep shelter remains dry");
        close(RainGeometry.exposure(0.5, 0.5, 64, 64, 70, 64, 70), 0.5, "eave edge is half wet");
        close(RainGeometry.exposure(0.5, 0.5, 64, 64, 70, 70, 70), 0.25, "corner receives feathered wetness");
        float previous = 1;
        for (int i = 0; i <= 100; i++) {
            float exposure = RainGeometry.exposure(i / 100.0, 0.5, 64, 64, 70, 64, 70);
            check(exposure <= previous && exposure >= 0 && exposure <= 1, "continuous monotonic dry/wet boundary");
            previous = exposure;
        }
        close(RainGeometry.visibleStreak(65, 1, 64), 1, "open rain streak");
        close(RainGeometry.visibleStreak(64.25, 1, 64), 0.25, "streak clips exactly at roof");
        close(RainGeometry.visibleStreak(63, 1, 64), 0, "rain cannot fall through roof");
        close(RainGeometry.visibleStreak(65, 1, Integer.MAX_VALUE), 0, "unloaded columns do not render");
        close(RainGeometry.visibleStreak(Double.NaN, 1, 64), 0, "invalid streak rejected");
        close(RainGeometry.distanceFade(0, 0, 0, 0, 96), 1, "near wetness retained");
        close(RainGeometry.distanceFade(96, 0, 0, 0, 96), 0, "outer edge fades away");
        check(RainGeometry.intersectsRange(-8, -1, 8, 1, 0, 0, 8), "strip straddling camera survives culling");
        check(!RainGeometry.intersectsRange(9, 0, 17, 1, 0, 0, 8), "off-range strip culled");
        check(RainGeometry.intersectsRange(-17, -1, -9, 1, -10, 0, 8), "negative world coordinates");
        System.out.println("PASSED: " + assertions + " rain geometry assertions");
    }

    private static void close(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < 0.00001, message + ": " + actual);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
