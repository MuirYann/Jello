package com.mentalfrostbyte.jello.util.client.recording;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The render thread only issues asynchronous GPU commands (blit, PBO readback, fence) and restores
 * the Minecraft framebuffer without a single glGet round-trip. A dedicated capture thread owning a
 * shared GL context waits on the fences, maps the finished PBOs and copies pixels. A busy GPU or a
 * slow encoder therefore drops recording frames instead of stalling the game.
 */
final class GpuFrameCapture implements AutoCloseable {
    record Pair(long timestamp, RawFrame clean, RawFrame hud) { }
    private static final class Slot {
        int clean, hud;
        long fence, timestamp;
    }
    private final int width, height, byteCount;
    private final Slot[] slots;
    private final ArrayBlockingQueue<Slot> free;
    private final ArrayBlockingQueue<Slot> ready;
    private final RawFrame.Pool pool;
    private int framebuffer, color;
    private long sharedWindow;
    private Slot pending;
    private volatile boolean closed;
    private volatile boolean stopRequested;
    private volatile Consumer<Pair> sink;
    private volatile Runnable dropCounter;
    private volatile String workerFailure;
    private Thread worker;
    private ByteBuffer readback;

    GpuFrameCapture(int width, int height, long mainWindow) throws IOException {
        if (!GL.getCapabilities().OpenGL30 || !(GL.getCapabilities().OpenGL32 || GL.getCapabilities().GL_ARB_sync)) {
            throw new IOException("Recording requires OpenGL 3.0 and GPU sync support");
        }
        this.width = width;
        this.height = height;
        byteCount = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        boolean large = (long) width * height > 1920L * 1080;
        slots = new Slot[large ? 2 : 3];
        free = new ArrayBlockingQueue<>(slots.length);
        ready = new ArrayBlockingQueue<>(slots.length);
        pool = new RawFrame.Pool(width, height, large ? 4 : 8);
        try (State ignored = new State()) {
            framebuffer = GL30.glGenFramebuffers();
            color = GL30.glGenRenderbuffers();
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, color);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, width, height);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
            GL30.glFramebufferRenderbuffer(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, color);
            if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
                throw new IOException("Cannot allocate the GPU recording surface");
            }
            for (int i = 0; i < slots.length; i++) {
                Slot slot = slots[i] = new Slot();
                slot.clean = buffer();
                slot.hud = buffer();
                free.offer(slot);
            }
        } catch (IOException | RuntimeException failure) {
            close();
            throw failure;
        }
        sharedWindow = createSharedContext(mainWindow);
        if (sharedWindow == 0) {
            close();
            throw new IOException("Cannot create a shared OpenGL context for recording");
        }
    }

    /** The worker owns every blocking GPU operation; the game thread never touches it. */
    void start(Consumer<Pair> sink, Runnable dropCounter) {
        this.sink = sink;
        this.dropCounter = dropCounter;
        worker = new Thread(this::captureLoop, "sigma-recording-capture");
        worker.setDaemon(true);
        worker.start();
    }

    private static long createSharedContext(long mainWindow) {
        // Version/profile hints are inherited from the caller, matching the game's own context so
        // framebuffer, PBO and fence objects are always shareable within the same share group.
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_FOCUS_ON_SHOW, GLFW.GLFW_FALSE);
        return GLFW.glfwCreateWindow(1, 1, "", 0L, mainWindow);
    }

    private int buffer() {
        int id = GL15.glGenBuffers();
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, id);
        GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, byteCount, GL15.GL_STREAM_READ);
        return id;
    }

    boolean begin(long timestamp, int source, int sourceWidth, int sourceHeight) throws IOException {
        discardPending();
        if (closed || sourceWidth < 1 || sourceHeight < 1) return false;
        if (workerFailure != null) throw new IOException("Recording capture failed: " + workerFailure);
        Slot slot = free.poll();
        if (slot == null) return false;
        slot.timestamp = timestamp;
        pending = slot;
        read(source, sourceWidth, sourceHeight, slot.clean);
        return true;
    }

    void end(int source, int sourceWidth, int sourceHeight) throws IOException {
        Slot slot = pending;
        if (slot == null || closed) return;
        if (workerFailure != null) throw new IOException("Recording capture failed: " + workerFailure);
        read(source, sourceWidth, sourceHeight, slot.hud);
        slot.fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        if (slot.fence == 0) throw new IOException("Cannot fence the GPU recording transfer");
        // Submits the transfer without waiting for completion; the worker waits on the fence.
        GL11.glFlush();
        ready.offer(slot);
        pending = null;
    }

    void discardPending() {
        if (pending != null) { free.offer(pending); pending = null; }
    }

    /**
     * Pure GPU command sequence. The game framebuffer is bound for reads and draws at both capture
     * hooks, and read-buffer selection is per-framebuffer state, so rebinding it restores Minecraft
     * exactly without querying the driver. Scissor/srgb stay disabled (their state at both hooks)
     * and the pixel-pack defaults only matter to screenshots, which set their own values.
     */
    private void read(int source, int sourceWidth, int sourceHeight, int buffer) throws IOException {
        if (sourceWidth < 1 || sourceHeight < 1) throw new IOException("The game window is minimized");
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL30.GL_FRAMEBUFFER_SRGB);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source);
        GL11.glReadBuffer(source == 0 ? GL11.GL_BACK : GL30.GL_COLOR_ATTACHMENT0);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        // Reversing source Y produces top-down BGRA directly, including downscaling on the GPU.
        GL30.glBlitFramebuffer(0, sourceHeight, sourceWidth, 0, 0, 0, width, height,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
        GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
        GL11.glReadPixels(0, 0, width, height, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, 0L);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, source);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
    }

    private void captureLoop() {
        try {
            GLFW.glfwMakeContextCurrent(sharedWindow);
            GL.createCapabilities();
            while (!stopRequested || !ready.isEmpty()) {
                Slot slot;
                try { slot = ready.poll(50, TimeUnit.MILLISECONDS); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
                if (slot == null) continue;
                process(slot);
            }
        } catch (Throwable failure) {
            workerFailure = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        } finally {
            GL.setCapabilities(null);
            GLFW.glfwMakeContextCurrent(0L);
        }
    }

    private void process(Slot slot) {
        RawFrame clean = null, hud = null;
        try {
            if (!awaitFence(slot)) return;
            clean = pool.acquire();
            hud = pool.acquire();
            if (clean == null || hud == null) { noteDropped(); return; }
            copy(slot.clean, clean);
            copy(slot.hud, hud);
            Consumer<Pair> target = sink;
            if (target == null) { noteDropped(); return; }
            Pair pair = new Pair(slot.timestamp, clean, hud);
            clean = null;
            hud = null;
            target.accept(pair);
        } catch (IOException failure) {
            workerFailure = failure.getMessage();
            noteDropped();
        } finally {
            if (clean != null) clean.close();
            if (hud != null) hud.close();
            if (slot.fence != 0) { GL32.glDeleteSync(slot.fence); slot.fence = 0; }
            free.offer(slot);
        }
    }

    /** Blocking waits belong to this worker only, so a stalled GPU cannot freeze the game. */
    private boolean awaitFence(Slot slot) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (true) {
            int status = GL32.glClientWaitSync(slot.fence, GL32.GL_SYNC_FLUSH_COMMANDS_BIT, TimeUnit.MILLISECONDS.toNanos(10));
            if (status == GL32.GL_ALREADY_SIGNALED || status == GL32.GL_CONDITION_SATISFIED) return true;
            if (status == GL32.GL_WAIT_FAILED) { workerFailure = "GPU recording transfer failed"; noteDropped(); return false; }
            if (stopRequested || System.nanoTime() >= deadline) { noteDropped(); return false; }
        }
    }

    private void copy(int buffer, RawFrame frame) throws IOException {
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffer);
        // glGetBufferSubData is used instead of glMapBufferRange: mapping a PBO that another shared
        // context just filled with glReadPixels fails with GL_INVALID_OPERATION on some drivers,
        // while a direct read is reliable. The fence already signalled, so this is a plain copy and
        // any residual driver wait happens on this worker, never on the game thread.
        if (readback == null) readback = org.lwjgl.BufferUtils.createByteBuffer(byteCount);
        readback.clear();
        GL15.glGetBufferSubData(GL21.GL_PIXEL_PACK_BUFFER, 0, readback);
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) throw new IOException("Cannot read completed recording pixels (GL error 0x" + Integer.toHexString(error) + ")");
        readback.get(frame.pixels);
    }

    private void noteDropped() {
        Runnable counter = dropCounter;
        if (counter != null) counter.run();
    }

    /** Render thread only; the worker is stopped before any shared object is deleted. */
    @Override public void close() {
        if (closed) return;
        closed = true;
        stopRequested = true;
        if (pending != null) { free.offer(pending); pending = null; }
        Thread current = worker;
        if (current != null) {
            try { current.join(5_000); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            worker = null;
        }
        ready.clear();
        free.clear();
        for (Slot slot : slots) {
            if (slot == null) continue;
            if (slot.fence != 0) { GL32.glDeleteSync(slot.fence); slot.fence = 0; }
            if (slot.clean != 0) GL15.glDeleteBuffers(slot.clean);
            if (slot.hud != 0) GL15.glDeleteBuffers(slot.hud);
        }
        if (framebuffer != 0) { GL30.glDeleteFramebuffers(framebuffer); framebuffer = 0; }
        if (color != 0) { GL30.glDeleteRenderbuffers(color); color = 0; }
        pool.close();
        if (sharedWindow != 0) { GLFW.glfwDestroyWindow(sharedWindow); sharedWindow = 0; }
    }

    /** One-shot state preservation for construction, never used on the per-frame capture path. */
    private static final class State implements AutoCloseable {
        final int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        final int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        final int renderbuffer = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        final int pack = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        @Override public void close() {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbuffer);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pack);
        }
    }
}
