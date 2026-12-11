package com.mentalfrostbyte.jello.util.client.recording;

/** Phase-preserving pacing, tolerant of small render jitter when source FPS equals capture FPS. */
final class CaptureClock {
    private final long interval;
    private long next;

    CaptureClock(int fps, long startedNanos) {
        if (fps < 1 || fps > CaptureOptions.MAX_FPS) throw new IllegalArgumentException("Invalid capture frame rate");
        interval = 1_000_000_000L / fps;
        next = startedNanos;
    }

    boolean due(long now) {
        // Select the nearby rendered sample instead of skipping a complete interval for a frame
        // arriving a fraction early. Keep the original phase; never accumulate timing drift.
        if (now - next < -interval / 4) return false;
        next += Math.max(1, (now - next) / interval + 1) * interval;
        return true;
    }
}
