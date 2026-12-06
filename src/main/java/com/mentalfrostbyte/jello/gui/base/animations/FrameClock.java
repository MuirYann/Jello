package com.mentalfrostbyte.jello.gui.base.animations;

import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Shared, render-thread frame clock for UI animation.
 *
 * <p>The host must call {@link #beginFrame()} exactly once before UI updates/drawing for each
 * rendered frame. Consumers only read the published snapshot; they must not sample the source
 * themselves. Frame time advances by a capped delta, so a stalled/paused window does not cause UI
 * animations to jump when rendering resumes.</p>
 */
public final class FrameClock {
    private static final long MAX_DELTA_NANOS = 100_000_000L;
    private static LongSupplier timeSource = System::nanoTime;
    private static boolean hasSample;
    private static long lastSampleNanos;
    private static long frameTimeNanos;
    private static long deltaNanos;
    private static long frameIndex;

    private FrameClock() {
    }

    /** Samples the monotonic source once and publishes the clock snapshot for this frame. */
    public static synchronized void beginFrame() {
        long sample = timeSource.getAsLong();
        if (!hasSample) {
            hasSample = true;
            lastSampleNanos = sample;
            deltaNanos = 0L;
        } else {
            // Subtraction intentionally uses two's-complement wraparound, as System.nanoTime does.
            long elapsed = sample - lastSampleNanos;
            lastSampleNanos = sample;
            if (elapsed <= 0L) {
                // A backwards/duplicate injected sample contributes no time, but becomes the new
                // baseline so a subsequently recovered source resumes normally.
                deltaNanos = 0L;
            } else {
                deltaNanos = Math.min(elapsed, MAX_DELTA_NANOS);
            }
        }
        frameTimeNanos = saturatingAdd(frameTimeNanos, deltaNanos);
        frameIndex++;
    }

    /** Monotonic UI time accumulated from frame deltas, in nanoseconds. */
    public static synchronized long frameTimeNanos() {
        return frameTimeNanos;
    }

    /** The most recently published, pause-clamped frame delta, in nanoseconds. */
    public static synchronized long deltaNanos() {
        return deltaNanos;
    }

    public static synchronized double deltaSeconds() {
        return deltaNanos / 1_000_000_000.0;
    }

    public static synchronized double deltaMillis() {
        return deltaNanos / 1_000_000.0;
    }

    /**
     * Returns the current frame's delta once per caller-owned last-frame marker. A component can
     * safely re-enter its update method during the same frame without applying the same time twice.
     */
    public static synchronized double deltaSecondsSince(long lastConsumedFrameIndex) {
        return frameIndex == lastConsumedFrameIndex ? 0.0 : deltaNanos / 1_000_000_000.0;
    }

    /** Monotonically increasing count of published frames. */
    public static synchronized long frameIndex() {
        return frameIndex;
    }

    /** Moves a scalar toward its target at a fixed number of units per second. */
    public static float approach(float current, float target, float unitsPerSecond) {
        return approach(current, target, unitsPerSecond, deltaSeconds());
    }

    /** Moves a scalar toward its target using an explicit frame delta in seconds. */
    public static float approach(float current, float target, float unitsPerSecond, double elapsedSeconds) {
        if (!Float.isFinite(current) || !Float.isFinite(target)) {
            return target;
        }
        float speed = Float.isFinite(unitsPerSecond) ? Math.max(0.0F, unitsPerSecond) : 0.0F;
        double delta = Double.isFinite(elapsedSeconds) ? Math.max(0.0, elapsedSeconds) : 0.0;
        float maxStep = (float) (speed * delta);
        float difference = target - current;
        if (Math.abs(difference) <= maxStep) {
            return target;
        }
        return current + Math.copySign(maxStep, difference);
    }

    /**
     * Frame-rate-independent exponential smoothing. {@code lambdaPerSecond} is the decay rate;
     * larger values approach the target more quickly.
     */
    public static float smooth(float current, float target, float lambdaPerSecond) {
        return smooth(current, target, lambdaPerSecond, deltaSeconds());
    }

    public static float smooth(float current, float target, float lambdaPerSecond, double elapsedSeconds) {
        if (!Float.isFinite(current) || !Float.isFinite(target)) {
            return target;
        }
        float lambda = Float.isFinite(lambdaPerSecond) ? Math.max(0.0F, lambdaPerSecond) : 0.0F;
        double delta = Double.isFinite(elapsedSeconds) ? Math.max(0.0, elapsedSeconds) : 0.0;
        double amount = 1.0 - Math.exp(-lambda * delta);
        return (float) (current + (target - current) * amount);
    }

    /** Installs a deterministic monotonic source for CPU-only tests. */
    public static synchronized void setTimeSource(LongSupplier source) {
        timeSource = Objects.requireNonNull(source, "source");
        resetState();
    }

    /** Restores {@link System#nanoTime()} and clears the published snapshot. */
    public static synchronized void resetTimeSource() {
        timeSource = System::nanoTime;
        resetState();
    }

    private static void resetState() {
        hasSample = false;
        lastSampleNanos = 0L;
        frameTimeNanos = 0L;
        deltaNanos = 0L;
        frameIndex = 0L;
    }

    private static long saturatingAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }
}
