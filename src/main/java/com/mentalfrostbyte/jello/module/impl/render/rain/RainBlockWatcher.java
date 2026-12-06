package com.mentalfrostbyte.jello.module.impl.render.rain;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * Zero-latency bridge between world block mutations and the rain surface cache.
 *
 * <p>{@code World#onBlockStateChange} runs in the same call stack as the block write, before the
 * next frame, so the wet surface cache can be invalidated and re-scanned inside the very frame
 * that shows the new block. Every change records the 3x3 column neighbourhood because surface
 * exposure and the one-column eave fringe are sampled from neighbouring heightmaps.</p>
 */
public final class RainBlockWatcher {
    private static final LongSet CHANGED_COLUMNS = new LongOpenHashSet();
    private static final long[] EMPTY = new long[0];
    private static volatile boolean tracking;
    private static int revision;

    private RainBlockWatcher() {
    }

    /** World edits are dropped unless the module actually owns a surface cache to invalidate. */
    public static void setTracking(boolean value) {
        tracking = value;
        if (!value) clear();
    }

    public static boolean isTracking() {
        return tracking;
    }

    public static void blockChanged(int x, int y, int z) {
        if (!tracking) return;
        synchronized (CHANGED_COLUMNS) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    CHANGED_COLUMNS.add(key(x + dx, z + dz));
                }
            }
            revision++;
        }
    }

    /** Cheaper than draining: lets hot paths skip work when nothing moved since the last poll. */
    public static int revision() {
        synchronized (CHANGED_COLUMNS) {
            return revision;
        }
    }

    /** Returns every invalidated column key and clears the queue; allocation only when dirty. */
    public static long[] drain() {
        synchronized (CHANGED_COLUMNS) {
            if (CHANGED_COLUMNS.isEmpty()) return EMPTY;
            long[] keys = CHANGED_COLUMNS.toLongArray();
            CHANGED_COLUMNS.clear();
            return keys;
        }
    }

    public static void clear() {
        synchronized (CHANGED_COLUMNS) {
            CHANGED_COLUMNS.clear();
            revision++;
        }
    }

    public static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }
}
