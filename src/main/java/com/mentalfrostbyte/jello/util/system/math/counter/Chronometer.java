package com.mentalfrostbyte.jello.util.system.math.counter;

/**
 * Millisecond stopwatch used for placement pacing (crystal delay, break delay, ...).
 * Thread-safe enough for the client thread; do not share across modules.
 */
public final class Chronometer {

    private long last = System.currentTimeMillis();

    public Chronometer() {
    }

    public Chronometer(long elapsed) {
        this.last = System.currentTimeMillis() - elapsed;
    }

    public void reset() {
        this.last = System.currentTimeMillis();
    }

    public long elapsed() {
        return System.currentTimeMillis() - this.last;
    }

    public boolean hasPassed(long milliseconds) {
        return this.elapsed() >= milliseconds;
    }

    /** Sets the stopwatch back by {@code milliseconds}, handy when a partial delay should be refunded. */
    public void rewind(long milliseconds) {
        this.last += milliseconds;
    }
}
