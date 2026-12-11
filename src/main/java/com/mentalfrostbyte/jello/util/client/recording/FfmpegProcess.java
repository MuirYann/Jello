package com.mentalfrostbyte.jello.util.client.recording;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Bounded process lifetime and diagnostics. No shell, sockets, or native Java bindings are used. */
final class FfmpegProcess implements AutoCloseable {
    static final int MAX_DIAGNOSTIC_BYTES = 32 * 1024;
    private static final ScheduledExecutorService GUARD = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "sigma-ffmpeg-timeouts"); thread.setDaemon(true); return thread;
    });
    private final Process process;
    private final Thread diagnostics;
    private final ByteArrayOutputStream errors = new ByteArrayOutputStream();
    private final ScheduledFuture<?> guard;
    private final OutputStream input;
    private final InputStream output;
    private volatile long ioDeadline;
    private volatile long lifetimeDeadline;
    private volatile long ioTimeoutMillis = 15_000;
    private volatile boolean closed;
    private volatile java.util.function.BooleanSupplier cancellation = () -> false;

    FfmpegProcess(List<String> command, boolean outputFrames) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(new ArrayList<>(command));
        if (!outputFrames) builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        process = builder.start();
        input = new FilterOutputStream(process.getOutputStream()) {
            @Override public void write(int value) throws IOException { beginIo(); try { out.write(value); } finally { endIo(); } }
            @Override public void write(byte[] bytes, int offset, int length) throws IOException { beginIo(); try { out.write(bytes, offset, length); } finally { endIo(); } }
            @Override public void flush() throws IOException { beginIo(); try { out.flush(); } finally { endIo(); } }
            @Override public void close() throws IOException { beginIo(); try { out.close(); } finally { endIo(); } }
        };
        output = new FilterInputStream(process.getInputStream()) {
            @Override public int read() throws IOException { beginIo(); try { return in.read(); } finally { endIo(); } }
            @Override public int read(byte[] bytes, int offset, int length) throws IOException { beginIo(); try { return in.read(bytes, offset, length); } finally { endIo(); } }
        };
        guard = GUARD.scheduleAtFixedRate(() -> {
            long now = System.nanoTime(), deadline = ioDeadline, lifetime = lifetimeDeadline;
            if ((cancellation.getAsBoolean() || deadline != 0 && now >= deadline || lifetime != 0 && now >= lifetime) && process.isAlive()) process.destroyForcibly();
        }, 250, 250, TimeUnit.MILLISECONDS);
        diagnostics = new Thread(() -> drain(process.getErrorStream()), "sigma-ffmpeg-diagnostics");
        diagnostics.setDaemon(true);
        diagnostics.start();
    }

    private void beginIo() { ioDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ioTimeoutMillis); }
    private void endIo() { ioDeadline = 0; }
    void ioTimeout(Duration timeout) { ioTimeoutMillis = Math.max(1, timeout.toMillis()); }
    void deadline(Duration timeout) { lifetimeDeadline = System.nanoTime() + timeout.toNanos(); }
    void abortWhen(java.util.function.BooleanSupplier cancellation) { this.cancellation = cancellation; }
    OutputStream input() { return input; }
    InputStream output() { return output; }
    boolean isAlive() { return process.isAlive(); }
    String diagnostics() {
        synchronized (errors) { return errors.toString(StandardCharsets.UTF_8).strip(); }
    }
    private void drain(InputStream input) {
        try (input) {
            byte[] bytes = new byte[4096];
            int count;
            while ((count = input.read(bytes)) >= 0) {
                synchronized (errors) {
                    int keep = Math.min(count, MAX_DIAGNOSTIC_BYTES - errors.size());
                    if (keep > 0) errors.write(bytes, 0, keep);
                }
            }
        } catch (IOException ignored) { /* Closing a cancelled process closes its diagnostics too. */ }
    }
    void finish(Duration timeout) throws IOException {
        try {
            ioTimeout(timeout);
            input().close();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new IOException("FFmpeg did not finish within " + timeout.toSeconds() + " seconds");
            }
            diagnostics.join(1000);
            if (process.exitValue() != 0) throw failure("FFmpeg exited with code " + process.exitValue());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("FFmpeg was interrupted", interrupted);
        } finally { close(); }
    }
    IOException failure(String message) {
        String detail = diagnostics();
        return new IOException(detail.isBlank() ? message : message + ": " + detail);
    }
    static String capture(List<String> command, Duration timeout) throws IOException {
        try (FfmpegProcess process = new FfmpegProcess(command, true)) {
            process.ioTimeout(timeout);
            process.deadline(timeout);
            process.input().close();
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            byte[] bytes = new byte[4096];
            int count;
            while ((count = process.output().read(bytes)) >= 0) {
                if (result.size() + count > MAX_DIAGNOSTIC_BYTES) throw new IOException("FFmpeg command output exceeds its bounded limit");
                result.write(bytes, 0, count);
            }
            process.finish(timeout);
            return result.toString(StandardCharsets.UTF_8);
        }
    }
    static boolean probe(List<String> command, Duration timeout) {
        try (FfmpegProcess process = new FfmpegProcess(command, false)) {
            process.finish(timeout);
            return true;
        } catch (IOException | RuntimeException failure) { return false; }
    }
    @Override public void close() {
        if (closed) return;
        closed = true;
        guard.cancel(false);
        // Destroy first: a pipe close/flush must never wait forever for a stalled native encoder.
        process.destroy();
        if (process.isAlive()) process.destroyForcibly();
        try { process.getOutputStream().close(); } catch (IOException ignored) { }
        try { process.getInputStream().close(); } catch (IOException ignored) { }
        try { process.getErrorStream().close(); } catch (IOException ignored) { }
    }
}
