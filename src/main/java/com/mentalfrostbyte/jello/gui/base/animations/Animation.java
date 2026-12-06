package com.mentalfrostbyte.jello.gui.base.animations;

import java.util.Date;

/** A reversible, frame-clock-driven UI animation with legacy Date field compatibility. */
public class Animation {
    public int duration;
    public int reverseDuration;
    public Direction direction;

    /**
     * Legacy wall-clock mirrors of the forward/reverse start instants. They are retained for
     * source compatibility. Mutating the currently active Date is detected on the next query and
     * translated back into the monotonic animation timeline.
     */
    public Date startTime;
    public Date reverseStartTime;

    private long anchorFrameTimeNanos;
    private float anchorProgress;
    private Direction internalDirection;
    private Date publishedStartTime;
    private Date publishedReverseStartTime;
    private long publishedStartMillis;
    private long publishedReverseStartMillis;

    public Animation(int duration, int reverseDuration) {
        this(duration, reverseDuration, Direction.FORWARDS);
    }

    public Animation(int duration, int reverseDuration, Direction direction) {
        this.duration = duration;
        this.reverseDuration = reverseDuration;
        this.direction = normalize(direction);
        this.internalDirection = this.direction;
        // The legacy constructor initialized both dates at now, so reverse animations start at 0.
        this.anchorProgress = 0.0F;
        this.anchorFrameTimeNanos = FrameClock.frameTimeNanos();
        this.publishCompatibilityDates();
    }

    /** Legacy wall-clock helper retained for callers that explicitly pass Date values. */
    public static float calculateProgressWithReverse(final Date date, final Date date2, final float a, final float a2) {
        long now = System.currentTimeMillis();
        float forward = elapsedProgress(date, a, now);
        float reverse = elapsedProgress(date2, a2, now);
        return clamp01(forward * (1.0F - reverse));
    }

    /** Legacy wall-clock helper retained for callers that explicitly pass a Date value. */
    public static float calculateProgress(final Date date, final float duration) {
        return elapsedProgress(date, duration, System.currentTimeMillis());
    }

    public static float calculateProgressWithReverse(final Date date, final Date date2, final float max) {
        return calculateProgressWithReverse(date, date2, max, max);
    }

    public static boolean hasTimeElapsed(Date time, float elapsed) {
        return time != null && (float) (System.currentTimeMillis() - time.getTime()) > elapsed;
    }

    public int getDuration() {
        return this.duration;
    }

    /** Changes direction without a discontinuity, including when reversing mid-flight. */
    public void changeDirection(final Direction direction) {
        this.synchronizeLegacyWrites();
        Direction requested = normalize(direction);
        float progress = this.progressAt(FrameClock.frameTimeNanos());
        this.direction = requested;
        if (this.internalDirection == requested) {
            return;
        }
        this.internalDirection = requested;
        this.anchorProgress = progress;
        this.anchorFrameTimeNanos = FrameClock.frameTimeNanos();
        this.publishCompatibilityDates();
    }

    /** Sets the visible progress and reanchors the active direction at that point. */
    public void updateStartTime(final float progress) {
        this.synchronizeLegacyWrites();
        this.anchorProgress = clamp01(progress);
        this.anchorFrameTimeNanos = FrameClock.frameTimeNanos();
        this.direction = normalize(this.direction);
        this.internalDirection = this.direction;
        this.publishCompatibilityDates();
    }

    public Direction getDirection() {
        this.synchronizeLegacyWrites();
        return this.direction;
    }

    /** Returns the current progress in [0, 1], using the shared monotonic UI clock. */
    public float calcPercent() {
        this.synchronizeLegacyWrites();
        return this.progressAt(FrameClock.frameTimeNanos());
    }

    private float progressAt(long frameTimeNanos) {
        long elapsedNanos = frameTimeNanos >= this.anchorFrameTimeNanos
                ? frameTimeNanos - this.anchorFrameTimeNanos : 0L;
        double elapsedMillis = elapsedNanos / 1_000_000.0;
        if (this.internalDirection == Direction.BACKWARDS) {
            if (this.reverseDuration <= 0) {
                return 0.0F;
            }
            return clamp01((float) (this.anchorProgress - elapsedMillis / this.reverseDuration));
        }
        if (this.duration <= 0) {
            return 1.0F;
        }
        return clamp01((float) (this.anchorProgress + elapsedMillis / this.duration));
    }

    /** Honor direct writes to the legacy public fields, while keeping normal updates monotonic. */
    private void synchronizeLegacyWrites() {
        long frameTime = FrameClock.frameTimeNanos();
        float progress = this.progressAt(frameTime);

        boolean activeDateChanged;
        Date activeDate;
        if (this.internalDirection == Direction.BACKWARDS) {
            activeDate = this.reverseStartTime;
            activeDateChanged = activeDate != this.publishedReverseStartTime
                    || activeDate != null && activeDate.getTime() != this.publishedReverseStartMillis;
        } else {
            activeDate = this.startTime;
            activeDateChanged = activeDate != this.publishedStartTime
                    || activeDate != null && activeDate.getTime() != this.publishedStartMillis;
        }
        if (activeDateChanged && activeDate != null) {
            long elapsedMillis = System.currentTimeMillis() - activeDate.getTime();
            if (this.internalDirection == Direction.BACKWARDS) {
                progress = this.reverseDuration <= 0 ? 0.0F
                        : clamp01(1.0F - (float) elapsedMillis / this.reverseDuration);
            } else {
                progress = this.duration <= 0 ? 1.0F
                        : clamp01((float) elapsedMillis / this.duration);
            }
            this.anchorProgress = progress;
            this.anchorFrameTimeNanos = frameTime;
            this.publishCompatibilityDates();
        }

        Direction publicDirection = normalize(this.direction);
        if (publicDirection != this.internalDirection) {
            this.direction = publicDirection;
            this.internalDirection = publicDirection;
            this.anchorProgress = progress;
            this.anchorFrameTimeNanos = frameTime;
            this.publishCompatibilityDates();
        } else {
            this.direction = publicDirection;
        }
    }

    private void publishCompatibilityDates() {
        long wallNow = System.currentTimeMillis();
        long forwardElapsed = Math.round(clamp01(this.anchorProgress) * Math.max(0, this.duration));
        long reverseElapsed = Math.round((1.0F - clamp01(this.anchorProgress)) * Math.max(0, this.reverseDuration));
        this.startTime = new Date(wallNow - forwardElapsed);
        this.reverseStartTime = new Date(wallNow - reverseElapsed);
        this.publishedStartTime = this.startTime;
        this.publishedReverseStartTime = this.reverseStartTime;
        this.publishedStartMillis = this.startTime.getTime();
        this.publishedReverseStartMillis = this.reverseStartTime.getTime();
    }

    private static Direction normalize(Direction direction) {
        return direction == Direction.BACKWARDS ? Direction.BACKWARDS : Direction.FORWARDS;
    }

    private static float elapsedProgress(Date date, float duration, long nowMillis) {
        if (date == null) {
            return 0.0F;
        }
        if (!(duration > 0.0F) || !Float.isFinite(duration)) {
            return 1.0F;
        }
        return clamp01((float) (nowMillis - date.getTime()) / duration);
    }

    private static float clamp01(float value) {
        if (!Float.isFinite(value)) {
            return value > 0.0F ? 1.0F : 0.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    public enum Direction {
        FORWARDS,
        BACKWARDS
    }
}
