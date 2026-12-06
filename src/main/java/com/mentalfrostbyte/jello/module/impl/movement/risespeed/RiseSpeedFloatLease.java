package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

/** Restores a shared float only while this owner still holds its last write. */
public final class RiseSpeedFloatLease {
    private boolean owned;
    private float previous, written;
    public float apply(float current, float requested) {
        if (!owned || Float.compare(current, written) != 0) previous = current;
        owned = true;
        return written = requested;
    }
    public float release(float current) {
        float restored = owned && Float.compare(current, written) == 0 ? previous : current;
        owned = false;
        return restored;
    }
}
