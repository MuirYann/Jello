/*
 * Delay scheduling adapted from LiquidBounce ModuleVelocity.kt.
 * https://github.com/CCBlueX/LiquidBounce/tree/7be2a92c2c79b4ce33b9d1dc87e9049940bdf335
 * Copyright (c) 2015 - 2026 CCBlueX
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the GNU General Public License, version 3 or any later version, WITHOUT ANY
 * WARRANTY; without even MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See https://www.gnu.org/licenses/ for the GNU General Public License.
 */
package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

/** Client-thread FIFO with a deadline for every impulse, including explosion-only traffic. */
public final class KnockbackDelayQueue<T> {
    private final Deque<Entry<T>> pending = new ArrayDeque<>();
    private final int capacity;

    public KnockbackDelayQueue(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    /** Returns false on overflow so the caller can flush safely before accepting more. */
    public boolean offer(long tick, int delayTicks, T value) {
        if (pending.size() >= capacity) {
            return false;
        }
        long due = tick + Math.max(0, delayTicks);
        // A setting change must not reorder absolute velocity and additive explosion impulses.
        if (!pending.isEmpty()) {
            due = Math.max(due, pending.getLast().dueTick);
        }
        pending.addLast(new Entry<>(due, value));
        return true;
    }

    public void drainDue(long tick, Consumer<T> consumer) {
        while (!pending.isEmpty() && pending.getFirst().dueTick <= tick) {
            consumer.accept(pending.removeFirst().value);
        }
    }

    public void drainAll(Consumer<T> consumer) {
        while (!pending.isEmpty()) {
            consumer.accept(pending.removeFirst().value);
        }
    }

    public void clear() {
        pending.clear();
    }

    public int size() {
        return pending.size();
    }

    private static final class Entry<T> {
        private final long dueTick;
        private final T value;

        private Entry(long dueTick, T value) {
            this.dueTick = dueTick;
            this.value = value;
        }
    }
}
