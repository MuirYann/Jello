package com.mentalfrostbyte.jello.gui.base.animations;

import java.util.concurrent.atomic.AtomicLong;

/** Standalone CPU-only regression checks for the shared frame clock and UI animations. */
public final class AnimationClockCheck {
    private static int assertions;

    private AnimationClockCheck() {
    }

    public static void main(String[] args) {
        testFrameRateIndependentDuration();
        testContinuousDirectionChanges();
        testUpdateStartTimeForBothDirections();
        testPauseClampingAndRecovery();
        testMonotonicClockWraparoundAndBackwardsSamples();
        testZeroDurationsAndFiniteHelpers();
        testLegacyDateAndDirectionWrites();
        testApproachAndSmooth();
        testPerFrameDeltaConsumerMarker();
        FrameClock.resetTimeSource();
        System.out.println("PASSED: " + assertions + " animation/frame-clock assertions");
    }

    private static void testFrameRateIndependentDuration() {
        float[] rates = {30.0F, 60.0F, 144.0F, 240.0F};
        for (float rate : rates) {
            AtomicLong source = new AtomicLong(4_000_000_000L);
            FrameClock.setTimeSource(source::get);
            Animation animation = new Animation(2_000, 2_000);
            FrameClock.beginFrame(); // Establish the initial sample (zero delta).
            int frameCount = Math.round(rate);
            long step = Math.round(1_000_000_000.0 / rate);
            for (int i = 0; i < frameCount; i++) {
                source.addAndGet(step);
                FrameClock.beginFrame();
            }
            checkNear(0.5F, animation.calcPercent(), 0.0005F,
                    "one second of a two-second animation at " + rate + " FPS");
        }
    }

    private static void testContinuousDirectionChanges() {
        AtomicLong source = new AtomicLong(1_000_000_000L);
        FrameClock.setTimeSource(source::get);
        Animation animation = new Animation(1_000, 500);
        FrameClock.beginFrame();
        advance(source, 300_000_000L);
        float beforeReverse = animation.calcPercent();
        animation.changeDirection(Animation.Direction.BACKWARDS);
        checkNear(beforeReverse, animation.calcPercent(), 0.0001F, "reverse preserves current progress");
        advance(source, 100_000_000L);
        checkNear(0.1F, animation.calcPercent(), 0.0001F, "reverse uses reverse duration from current progress");
        float beforeForward = animation.calcPercent();
        animation.changeDirection(Animation.Direction.FORWARDS);
        checkNear(beforeForward, animation.calcPercent(), 0.0001F, "forward reversal is continuous");
        advance(source, 200_000_000L);
        checkNear(0.3F, animation.calcPercent(), 0.0001F, "forward continues from the reversed position");
    }

    private static void testUpdateStartTimeForBothDirections() {
        AtomicLong source = new AtomicLong(0L);
        FrameClock.setTimeSource(source::get);
        Animation animation = new Animation(1_000, 1_000);
        FrameClock.beginFrame();
        animation.updateStartTime(0.6F);
        checkNear(0.6F, animation.calcPercent(), 0.0001F, "forward updateStartTime sets progress");
        advance(source, 100_000_000L);
        checkNear(0.7F, animation.calcPercent(), 0.0001F, "forward updateStartTime reanchors time");
        animation.changeDirection(Animation.Direction.BACKWARDS);
        animation.updateStartTime(0.8F);
        checkNear(0.8F, animation.calcPercent(), 0.0001F, "backward updateStartTime sets progress");
        advance(source, 200_000_000L);
        checkNear(0.6F, animation.calcPercent(), 0.0001F, "backward updateStartTime reanchors time");
    }

    private static void testPauseClampingAndRecovery() {
        AtomicLong source = new AtomicLong(10L);
        FrameClock.setTimeSource(source::get);
        Animation animation = new Animation(1_000, 1_000);
        FrameClock.beginFrame();
        source.addAndGet(10_000_000_000L); // A long pause is capped to 100 ms.
        FrameClock.beginFrame();
        check(FrameClock.deltaNanos() == 100_000_000L, "long frame delta capped at 100 ms");
        checkNear(0.1F, animation.calcPercent(), 0.0001F, "long pause cannot jump the animation");
        source.addAndGet(50_000_000L);
        FrameClock.beginFrame();
        checkNear(0.15F, animation.calcPercent(), 0.0001F, "normal animation resumes after pause");
    }

    private static void testMonotonicClockWraparoundAndBackwardsSamples() {
        AtomicLong source = new AtomicLong(Long.MAX_VALUE - 10_000_000L);
        FrameClock.setTimeSource(source::get);
        Animation animation = new Animation(100, 100);
        FrameClock.beginFrame();
        source.set(Long.MIN_VALUE + 9_999_999L); // 20 ms elapsed across signed wraparound.
        FrameClock.beginFrame();
        check(FrameClock.deltaNanos() == 20_000_000L, "nanoTime signed wraparound retains positive elapsed time");
        checkNear(0.2F, animation.calcPercent(), 0.0001F, "animation progresses over source wraparound");
        source.addAndGet(-5_000_000L);
        FrameClock.beginFrame();
        check(FrameClock.deltaNanos() == 0L, "backwards sample contributes zero time");
        checkNear(0.2F, animation.calcPercent(), 0.0001F, "backwards source sample does not rewind animation");
        source.addAndGet(10_000_000L);
        FrameClock.beginFrame();
        checkNear(0.3F, animation.calcPercent(), 0.0001F, "clock recovers after backwards sample");
    }

    private static void testZeroDurationsAndFiniteHelpers() {
        AtomicLong source = new AtomicLong(0L);
        FrameClock.setTimeSource(source::get);
        Animation forwards = new Animation(0, 0);
        FrameClock.beginFrame();
        checkNear(1.0F, forwards.calcPercent(), 0.0F, "zero-duration forward animation completes immediately");
        Animation backwards = new Animation(0, 0, Animation.Direction.BACKWARDS);
        checkNear(0.0F, backwards.calcPercent(), 0.0F, "zero-duration reverse animation completes immediately");
        Animation initiallyReversed = new Animation(500, 500, Animation.Direction.BACKWARDS);
        checkNear(0.0F, initiallyReversed.calcPercent(), 0.0F, "reverse-direction constructor retains its legacy zero-progress start");
        check(Float.isFinite(Animation.calculateProgress(null, 0.0F)), "legacy helper remains finite for null/zero duration");
        check(Float.isFinite(Animation.calculateProgressWithReverse(null, null, 0.0F)),
                "legacy reverse helper remains finite for zero durations");
        forwards.updateStartTime(Float.NaN);
        check(Float.isFinite(forwards.calcPercent()), "non-finite requested progress is normalized");
    }

    private static void testLegacyDateAndDirectionWrites() {
        AtomicLong source = new AtomicLong(0L);
        FrameClock.setTimeSource(source::get);
        Animation animation = new Animation(1_000, 1_000);
        FrameClock.beginFrame();
        animation.startTime = new java.util.Date(System.currentTimeMillis() - 250L);
        checkNear(0.25F, animation.calcPercent(), 0.02F, "legacy active Date assignment is imported");
        animation.direction = Animation.Direction.BACKWARDS;
        float before = animation.calcPercent();
        check(animation.getDirection() == Animation.Direction.BACKWARDS, "legacy direction assignment remains visible");
        checkNear(before, animation.calcPercent(), 0.0001F, "legacy direction assignment preserves progress");
        advance(source, 100_000_000L);
        checkNear(before - 0.1F, animation.calcPercent(), 0.0001F, "legacy direction assignment uses monotonic time thereafter");
    }

    private static void testApproachAndSmooth() {
        AtomicLong source = new AtomicLong(0L);
        FrameClock.setTimeSource(source::get);
        FrameClock.beginFrame();
        checkNear(0.0F, FrameClock.approach(0.0F, 1.0F, 6.0F), 0.0F, "approach has no step before a frame delta");
        source.addAndGet(16_666_667L);
        FrameClock.beginFrame();
        checkNear(0.1F, FrameClock.approach(0.0F, 1.0F, 6.0F), 0.00001F, "approach matches legacy 0.1 step at 60 FPS");
        float smoothed = FrameClock.smooth(0.0F, 1.0F, 6.0F);
        check(smoothed > 0.0F && smoothed < 1.0F, "exponential smooth makes a bounded step");
        checkNear(1.0F, FrameClock.approach(0.95F, 1.0F, 6.0F), 0.0F, "approach snaps to target without overshoot");
    }

    private static void testPerFrameDeltaConsumerMarker() {
        AtomicLong source = new AtomicLong(0L);
        FrameClock.setTimeSource(source::get);
        FrameClock.beginFrame();
        long lastConsumed = FrameClock.frameIndex();
        source.addAndGet(25_000_000L);
        FrameClock.beginFrame();
        checkNear(0.025F, (float) FrameClock.deltaSecondsSince(lastConsumed), 0.000001F,
                "a new frame exposes its delta to a component");
        long currentFrame = FrameClock.frameIndex();
        checkNear(0.0F, (float) FrameClock.deltaSecondsSince(currentFrame), 0.0F,
                "component marker prevents consuming the current frame twice");
    }

    private static void advance(AtomicLong source, long nanos) {
        while (nanos > 0L) {
            long step = Math.min(nanos, 50_000_000L);
            source.addAndGet(step);
            FrameClock.beginFrame();
            nanos -= step;
        }
    }

    private static void checkNear(float expected, float actual, float tolerance, String message) {
        check(Float.isFinite(actual) && Math.abs(expected - actual) <= tolerance,
                message + " (expected=" + expected + ", actual=" + actual + ")");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        assertions++;
    }
}
