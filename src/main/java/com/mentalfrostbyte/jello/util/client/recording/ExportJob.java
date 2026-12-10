package com.mentalfrostbyte.jello.util.client.recording;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/** Thread-safe progress for a single bounded, cancellable export. */
public final class ExportJob {
    public enum State { QUEUED, RUNNING, COMPLETED, CANCELLED, FAILED }
    private volatile State state = State.QUEUED;
    private volatile long framesDone;
    private final long totalFrames;
    private final long createdNanos = System.nanoTime();
    private volatile long finishedNanos;
    private volatile Path output;
    private volatile String error;
    private final AtomicBoolean cancellation = new AtomicBoolean();

    ExportJob(long totalFrames) { this.totalFrames = totalFrames; }
    public State state() { return state; }
    public double progress() { return totalFrames == 0 ? 0.0 : Math.min(1.0, framesDone / (double) totalFrames); }
    public long framesDone() { return framesDone; }
    public long totalFrames() { return totalFrames; }
    public long elapsedMillis() {
        long end = finishedNanos == 0 ? System.nanoTime() : finishedNanos;
        return Math.max(0, (end - createdNanos) / 1_000_000L);
    }
    /** Published only after the complete AVI and index have been atomically moved into place. */
    public Path output() { return output; }
    public String error() { return error; }
    public synchronized void cancel() { if (!isDone()) cancellation.set(true); }
    synchronized boolean publish(Path temporary, Path target) throws java.io.IOException {
        if (isCancellationRequested()) return false;
        AtomicFiles.publish(temporary, target);
        completed(target);
        return true;
    }
    public boolean isDone() { return state == State.COMPLETED || state == State.CANCELLED || state == State.FAILED; }
    public State getState() { return state(); }
    public double getProgress() { return progress(); }
    public long getFramesDone() { return framesDone(); }
    public long getTotalFrames() { return totalFrames(); }
    public long getElapsedMillis() { return elapsedMillis(); }
    public Path getOutput() { return output(); }
    public String getError() { return error(); }
    boolean isCancellationRequested() { return cancellation.get() || Thread.currentThread().isInterrupted(); }
    void running() { state = State.RUNNING; }
    void frameWritten() { framesDone++; }
    void completed(Path path) { output = path; finishedNanos = System.nanoTime(); state = State.COMPLETED; }
    void cancelled() { finishedNanos = System.nanoTime(); state = State.CANCELLED; }
    void failed(Throwable failure) {
        error = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        finishedNanos = System.nanoTime();
        state = State.FAILED;
    }
}
