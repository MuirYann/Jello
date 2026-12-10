package net.minecraft.client.renderer.chunk;

import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Render-thread uploads with late validity checks and completion on every discard path. */
final class ChunkRenderUploadQueue
{
    private final Queue<Upload> uploads = new ConcurrentLinkedQueue<>();
    private boolean closed;

    synchronized CompletableFuture<Void> submit(BooleanSupplier valid, Supplier<CompletableFuture<Void>> action, Runnable discard)
    {
        Upload upload = new Upload(valid, action, discard);
        if (this.closed)
        {
            upload.discard();
        }
        else
        {
            this.uploads.add(upload);
        }
        return upload.completion;
    }

    boolean drain(long deadline, LongSupplier clock)
    {
        boolean ran = false;
        while (ChunkUpdateBudget.canStart(deadline, clock.getAsLong(), ran))
        {
            Upload upload = this.uploads.poll();
            if (upload == null)
            {
                break;
            }
            upload.run();
            ran = true;
        }
        return ran;
    }

    boolean drainAll()
    {
        boolean ran = false;
        Upload upload;
        while ((upload = this.uploads.poll()) != null)
        {
            upload.run();
            ran = true;
        }
        return ran;
    }

    int size()
    {
        return this.uploads.size();
    }

    boolean isEmpty()
    {
        return this.uploads.isEmpty();
    }

    synchronized void close()
    {
        this.closed = true;
        Upload upload;
        while ((upload = this.uploads.poll()) != null)
        {
            upload.discard();
        }
    }

    private static final class Upload
    {
        private final BooleanSupplier valid;
        private final Supplier<CompletableFuture<Void>> action;
        private final Runnable discard;
        private final CompletableFuture<Void> completion = new CompletableFuture<>();

        private Upload(BooleanSupplier valid, Supplier<CompletableFuture<Void>> action, Runnable discard)
        {
            this.valid = valid;
            this.action = action;
            this.discard = discard;
        }

        private void run()
        {
            try
            {
                if (!this.valid.getAsBoolean())
                {
                    this.discard();
                    return;
                }
                this.action.get().whenComplete((unused, error) ->
                {
                    if (error == null)
                    {
                        this.completion.complete(null);
                    }
                    else
                    {
                        this.completion.completeExceptionally(error);
                    }
                });
            }
            catch (Throwable error)
            {
                this.completion.completeExceptionally(error);
            }
        }

        private void discard()
        {
            try
            {
                // Consume the finished draw state even when a shared fixed builder is reused.
                this.discard.run();
                this.completion.complete(null);
            }
            catch (Throwable error)
            {
                this.completion.completeExceptionally(error);
            }
        }
    }
}
