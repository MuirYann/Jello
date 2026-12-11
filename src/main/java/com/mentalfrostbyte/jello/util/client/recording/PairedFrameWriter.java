package com.mentalfrostbyte.jello.util.client.recording;

import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Writes both tracks concurrently, retaining the pair until both pipes consumed their arrays. */
final class PairedFrameWriter implements AutoCloseable {
    private final OutputStream clean, hud;
    private final Runnable abort;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                Thread thread = new Thread(task, "sigma-recording-hud-pipe");
                thread.setDaemon(true);
                return thread;
            });

    PairedFrameWriter(OutputStream clean, OutputStream hud, Runnable abort) {
        this.clean = clean; this.hud = hud; this.abort = abort;
    }

    void write(byte[] cleanPixels, byte[] hudPixels) throws IOException {
        Future<?> second = worker.submit(() -> { hud.write(hudPixels); return null; });
        try {
            clean.write(cleanPixels);
            second.get(16, TimeUnit.SECONDS);
        } catch (IOException | ExecutionException | TimeoutException failure) {
            abort.run();
            // Do not return either array to the pool while a pipe still holds it.
            awaitAborted(second);
            Throwable cause = failure instanceof ExecutionException ? failure.getCause() : failure;
            throw new IOException("Cannot write both recording tracks: " + cause.getMessage(), cause);
        } catch (InterruptedException interrupted) {
            abort.run();
            awaitAborted(second);
            Thread.currentThread().interrupt();
            throw new IOException("Recording track write was interrupted", interrupted);
        }
    }

    private void awaitAborted(Future<?> second) {
        try { second.get(2, TimeUnit.SECONDS); }
        catch (Exception ignored) { second.cancel(true); }
    }

    @Override public void close() { worker.shutdownNow(); }
}
