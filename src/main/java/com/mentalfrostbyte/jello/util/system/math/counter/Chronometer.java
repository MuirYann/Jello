package com.mentalfrostbyte.jello.util.system.math.counter;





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


    public void rewind(long milliseconds) {
        this.last += milliseconds;
    }
}
