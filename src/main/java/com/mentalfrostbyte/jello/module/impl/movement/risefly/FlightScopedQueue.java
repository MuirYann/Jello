package com.mentalfrostbyte.jello.module.impl.movement.risefly;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Bounded FIFO: changing either owner invalidates old work, overflow is observable. */
final class FlightScopedQueue<T> {
    private final int capacity;
    private final ArrayDeque<Entry<T>> entries = new ArrayDeque<>();
    private Object connection, world;
    FlightScopedQueue(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity");
        this.capacity = capacity;
    }
    synchronized void scope(Object connection, Object world) {
        if (this.connection != connection || this.world != world) {
            entries.clear(); this.connection = connection; this.world = world;
        }
    }
    synchronized boolean offer(T value, long now) {
        if (entries.size() >= capacity) return false;
        entries.addLast(new Entry<>(value, now)); return true;
    }
    synchronized int size() { return entries.size(); }
    synchronized long oldestTime() { return entries.isEmpty() ? Long.MAX_VALUE : entries.peekFirst().time; }
    synchronized List<T> drain() {
        List<T> result = new ArrayList<>(entries.size());
        while (!entries.isEmpty()) result.add(entries.removeFirst().value);
        return result;
    }
    synchronized void clear() { entries.clear(); }
    private record Entry<T>(T value, long time) { }
}
