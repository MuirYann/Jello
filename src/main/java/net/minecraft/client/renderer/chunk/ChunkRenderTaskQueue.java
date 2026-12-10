package net.minecraft.client.renderer.chunk;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Bounded admission includes work waiting in the mailbox and work holding a builder/upload. */
final class ChunkRenderTaskQueue<T extends Comparable<? super T>>
{
    private final PriorityQueue<T> pending = new PriorityQueue<>();
    private final Set<T> running = new HashSet<>();
    private final int capacity;
    private final Predicate<T> cancelled;
    private final Consumer<T> cancel;
    private boolean closed;

    ChunkRenderTaskQueue(int capacity, Predicate<T> cancelled, Consumer<T> cancel)
    {
        this.capacity = Math.max(1, capacity);
        this.cancelled = cancelled;
        this.cancel = cancel;
    }

    synchronized boolean offer(T task)
    {
        this.removeCancelled();
        if (this.closed || this.cancelled.test(task) || this.pending.size() + this.running.size() >= this.capacity)
        {
            return false;
        }

        this.pending.add(task);
        return true;
    }

    synchronized T poll()
    {
        this.removeCancelled();
        T task = this.pending.poll();
        if (task != null)
        {
            this.running.add(task);
        }
        return task;
    }

    synchronized void complete(T task)
    {
        this.running.remove(task);
    }

    synchronized int pendingCount()
    {
        this.removeCancelled();
        return this.pending.size();
    }

    synchronized boolean isIdle()
    {
        this.removeCancelled();
        return this.pending.isEmpty() && this.running.isEmpty();
    }

    void clear()
    {
        this.cancelTasks(false);
    }

    void close()
    {
        this.cancelTasks(true);
    }

    private synchronized void removeCancelled()
    {
        this.pending.removeIf(this.cancelled);
    }

    private void cancelTasks(boolean close)
    {
        List<T> tasks;
        synchronized (this)
        {
            this.closed |= close;
            tasks = new ArrayList<>(this.pending);
            tasks.addAll(this.running);
            this.pending.clear();
        }

        // Running tasks retain their slots until their upload futures release the builders.
        tasks.forEach(this.cancel);
    }
}
