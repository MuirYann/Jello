package net.minecraft.client.renderer.chunk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/** Standalone production queue/budget regressions; no Minecraft, OpenGL, libraries or network. */
public final class ChunkRenderSchedulingCheck
{
    private static int checks;

    public static void main(String[] args) throws Exception
    {
        deadlines();
        boundedAdmissionAndPriority();
        replacementAndLifecycle();
        concurrentAdmission();
        uploadBudgetAndAtomicUnits();
        lateCancellationAndDrawStateOrder();
        completionAndShutdown();
        System.out.println("ChunkRenderSchedulingCheck: " + checks + " assertions passed");
    }

    private static void deadlines()
    {
        check(ChunkUpdateBudget.hasTime(101L, 100L), "one nanosecond left");
        check(!ChunkUpdateBudget.hasTime(100L, 100L), "deadline is exclusive");
        check(!ChunkUpdateBudget.hasTime(99L, 100L), "expired deadline");
        check(ChunkUpdateBudget.canStart(99L, 100L, false), "late frame makes one unit of progress");
        check(!ChunkUpdateBudget.canStart(99L, 100L, true), "late frame stops after progress");
        check(ChunkUpdateBudget.hasTime(Long.MIN_VALUE + 4L, Long.MAX_VALUE - 5L), "future across nanoTime wrap");
        check(!ChunkUpdateBudget.hasTime(Long.MAX_VALUE - 5L, Long.MIN_VALUE + 4L), "expired across nanoTime wrap");
    }

    private static void boundedAdmissionAndPriority()
    {
        ChunkRenderTaskQueue<Task> queue = queue(3);
        Task far = new Task(300);
        Task near = new Task(1);
        Task middle = new Task(20);
        check(queue.offer(far) && queue.offer(near) && queue.offer(middle), "admit bounded mailbox backlog");
        check(!queue.offer(new Task(0)), "reject before mailbox has run");
        check(queue.pendingCount() == 3 && !queue.isIdle(), "pending tracked synchronously");
        check(queue.poll() == near, "nearest task first");
        check(!queue.offer(new Task(0)), "running task retains its admission slot");
        queue.complete(near);
        Task newest = new Task(2);
        check(queue.offer(newest), "completion restores one admission slot");
        check(queue.poll() == newest && queue.poll() == middle && queue.poll() == far, "remaining priority order");
        check(queue.pendingCount() == 0 && !queue.isIdle(), "builders and uploads keep queue non-idle");
        queue.complete(newest);
        queue.complete(middle);
        queue.complete(far);
        check(queue.isIdle(), "all builders returned");
        queue.complete(far);
        check(queue.offer(new Task(5)), "duplicate completion does not corrupt capacity");
    }

    private static void replacementAndLifecycle()
    {
        ChunkRenderTaskQueue<Task> queue = queue(2);
        Task running = new Task(0);
        check(queue.offer(running) && queue.poll() == running, "start old section");
        Task previous = new Task(5);
        check(queue.offer(previous), "queue old section rebuild");
        for (int i = 0; i < 10000; i++)
        {
            previous.cancel();
            Task replacement = new Task(10 + i);
            check(queue.offer(replacement), "cancelled pending replacement frees slot " + i);
            previous = replacement;
        }
        check(queue.pendingCount() == 1, "rapid movement does not retain cancelled task tombstones");
        running.cancel();
        check(!queue.offer(new Task(1)), "cancelled running task waits for upload/builder completion");
        queue.clear();
        check(previous.cancelled.get() && queue.pendingCount() == 0, "world reset cancels pending work");
        check(!queue.isIdle(), "world reset still waits for active upload cleanup");
        queue.complete(running);
        check(queue.isIdle() && queue.offer(new Task(4)), "new world can resume after cancellation");
        Task finalTask = queue.poll();
        queue.close();
        check(finalTask.cancelled.get() && !queue.offer(new Task(1)), "shutdown cancels active tasks and closes admission");
        queue.complete(finalTask);
        check(queue.isIdle(), "shutdown completion releases running accounting");
    }

    private static void concurrentAdmission() throws Exception
    {
        ChunkRenderTaskQueue<Task> queue = queue(7);
        AtomicInteger accepted = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 24; i++)
        {
            final int priority = i;
            Thread thread = new Thread(() ->
            {
                try
                {
                    start.await();
                    if (queue.offer(new Task(priority)))
                    {
                        accepted.incrementAndGet();
                    }
                }
                catch (InterruptedException error)
                {
                    throw new AssertionError(error);
                }
            });
            threads.add(thread);
            thread.start();
        }
        start.countDown();
        for (Thread thread : threads)
        {
            thread.join(5000L);
            check(!thread.isAlive(), "concurrent producer completes");
        }
        check(accepted.get() == 7 && queue.pendingCount() == 7, "concurrent producers cannot oversubscribe capacity");
    }

    private static void uploadBudgetAndAtomicUnits()
    {
        ChunkRenderUploadQueue queue = new ChunkRenderUploadQueue();
        AtomicLong now = new AtomicLong(0L);
        List<Integer> layers = new ArrayList<>();
        for (int section = 0; section < 3; section++)
        {
            final int id = section;
            queue.submit(() -> true, () ->
            {
                // A multi-layer section remains indivisible even if its first layer reaches the deadline.
                layers.add(id * 2);
                now.addAndGet(3L);
                layers.add(id * 2 + 1);
                now.addAndGet(3L);
                return CompletableFuture.completedFuture(null);
            }, () -> fail("valid upload discarded"));
        }
        check(queue.drain(5L, now::get), "first frame uploads a section");
        check(layers.equals(Arrays.asList(0, 1)) && queue.size() == 2, "budget stops between complete sections");
        queue.drain(5L, now::get);
        check(layers.equals(Arrays.asList(0, 1, 2, 3)) && queue.size() == 1, "expired frame makes one complete upload unit of progress");
        queue.drainAll();
        check(layers.equals(Arrays.asList(0, 1, 2, 3, 4, 5)) && queue.isEmpty(), "OptiFine pause full drain remains available");
        check(!queue.drain(5L, now::get), "empty upload queue reports no progress");
    }

    private static void lateCancellationAndDrawStateOrder()
    {
        ChunkRenderUploadQueue queue = new ChunkRenderUploadQueue();
        Queue<Integer> fixedBuilder = new ArrayDeque<>(Arrays.asList(10, 20, 30));
        List<Integer> gpu = new ArrayList<>();
        AtomicBoolean oldPositionCurrent = new AtomicBoolean(true);
        CompletableFuture<Void> stale = draw(queue, oldPositionCurrent::get, fixedBuilder, gpu);
        CompletableFuture<Void> current = draw(queue, () -> true, fixedBuilder, gpu);
        CompletableFuture<Void> oldWorld = draw(queue, oldPositionCurrent::get, fixedBuilder, gpu);
        oldPositionCurrent.set(false); // Position/world changed after compile and enqueue, before the GPU drain.
        queue.drainAll();
        check(stale.isDone() && current.isDone() && oldWorld.isDone(), "stale uploads complete their futures");
        check(gpu.equals(Arrays.asList(20)), "late validity check skips stale GPU writes and preserves fixed-builder draw-state FIFO");
        check(fixedBuilder.isEmpty(), "all finished CPU draw states consumed exactly once");

        ChunkRenderTaskQueue<Task> tasks = queue(1);
        Task task = new Task(1);
        tasks.offer(task);
        tasks.poll();
        CompletableFuture<Void> upload = queue.submit(() -> !task.cancelled.get(), () -> CompletableFuture.completedFuture(null), () -> {});
        upload.whenComplete((unused, error) -> tasks.complete(task));
        task.cancel();
        check(!tasks.isIdle(), "active cancelled task held until upload discard");
        queue.drainAll();
        check(tasks.isIdle() && upload.isDone(), "discard unblocks builder release and idle wait");

        AtomicBoolean needsUpdate = new AtomicBoolean(true);
        CompletableFuture<Void> retry = queue.submit(() -> true, () ->
        {
            needsUpdate.set(true);
            return CompletableFuture.completedFuture(null);
        }, () -> {});
        needsUpdate.set(false); // The caller clears a successfully admitted update.
        check(!needsUpdate.get() && !retry.isDone(), "worker retry waits for the render-thread drain");
        queue.drainAll();
        check(needsUpdate.get() && retry.isDone(), "missing-neighbour retry survives accepted-update flag clearing");
    }

    private static void completionAndShutdown()
    {
        ChunkRenderUploadQueue queue = new ChunkRenderUploadQueue();
        CompletableFuture<Void> actualUpload = new CompletableFuture<>();
        CompletableFuture<Void> waiting = queue.submit(() -> true, () -> actualUpload, () -> {});
        queue.drainAll();
        check(!waiting.isDone(), "upload completion follows actual asynchronous GPU future");
        actualUpload.complete(null);
        check(waiting.isDone() && !waiting.isCompletedExceptionally(), "actual GPU completion propagates");

        CompletableFuture<Void> failed = queue.submit(() -> true, () -> { throw new IllegalStateException("upload failed"); }, () -> {});
        CompletableFuture<Void> failedDiscard = queue.submit(() -> false, () -> CompletableFuture.completedFuture(null), () -> { throw new IllegalStateException("discard failed"); });
        CompletableFuture<Void> failedValidity = queue.submit(() -> { throw new IllegalStateException("validity failed"); }, () -> CompletableFuture.completedFuture(null), () -> {});
        AtomicInteger later = new AtomicInteger();
        CompletableFuture<Void> healthy = queue.submit(() -> true, () -> { later.incrementAndGet(); return CompletableFuture.completedFuture(null); }, () -> {});
        queue.drainAll();
        check(failed.isCompletedExceptionally() && failedDiscard.isCompletedExceptionally() && failedValidity.isCompletedExceptionally(), "all exception paths finish futures");
        check(healthy.isDone() && later.get() == 1, "failed upload does not strand later queue items");

        AtomicInteger discarded = new AtomicInteger();
        CompletableFuture<Void> queued = queue.submit(() -> true, () -> { fail("closed queue uploads"); return null; }, discarded::incrementAndGet);
        queue.close();
        CompletableFuture<Void> afterClose = queue.submit(() -> true, () -> { fail("post-close queue uploads"); return null; }, discarded::incrementAndGet);
        check(queued.isDone() && afterClose.isDone() && discarded.get() == 2, "shutdown and late producer both discard and complete");
        check(queue.isEmpty(), "shutdown leaves no future waiting in the upload queue");
    }

    private static CompletableFuture<Void> draw(ChunkRenderUploadQueue queue, BooleanSupplier valid,
                                                 Queue<Integer> builder, List<Integer> gpu)
    {
        return queue.submit(valid, () ->
        {
            gpu.add(builder.remove());
            return CompletableFuture.completedFuture(null);
        }, builder::remove);
    }

    private static ChunkRenderTaskQueue<Task> queue(int capacity)
    {
        return new ChunkRenderTaskQueue<>(capacity, task -> task.cancelled.get(), Task::cancel);
    }

    private static void check(boolean value, String message)
    {
        checks++;
        if (!value)
        {
            throw new AssertionError(message);
        }
    }

    private static void fail(String message)
    {
        throw new AssertionError(message);
    }

    private static final class Task implements Comparable<Task>
    {
        private final int priority;
        private final AtomicBoolean cancelled = new AtomicBoolean();

        private Task(int priority)
        {
            this.priority = priority;
        }

        private void cancel()
        {
            this.cancelled.set(true);
        }

        @Override
        public int compareTo(Task other)
        {
            return Integer.compare(this.priority, other.priority);
        }
    }
}
