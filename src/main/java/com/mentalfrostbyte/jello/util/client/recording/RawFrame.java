package com.mentalfrostbyte.jello.util.client.recording;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/** Top-down BGRA bytes. Ownership passes from the GPU reader to the bounded encoder queue. */
final class RawFrame implements AutoCloseable {
    final int width, height;
    final byte[] pixels;
    private final Runnable release;
    private final AtomicBoolean closed = new AtomicBoolean();

    RawFrame(int width, int height, byte[] pixels) { this(width, height, pixels, () -> { }); }
    RawFrame(int width, int height, byte[] pixels, Runnable release) {
        if (width < 1 || height < 1 || pixels.length != Math.multiplyExact(Math.multiplyExact(width, height), 4)) {
            throw new IllegalArgumentException("Invalid BGRA frame dimensions");
        }
        this.width = width;
        this.height = height;
        this.pixels = pixels;
        this.release = release;
    }

    /** Software compatibility path only; never called by the render-thread capture hook. */
    BufferedImage image() {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] rgb = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int i = 0, p = 0; i < rgb.length; i++, p += 4) {
            rgb[i] = (pixels[p + 2] & 255) << 16 | (pixels[p + 1] & 255) << 8 | pixels[p] & 255;
        }
        return image;
    }

    @Override public void close() { if (closed.compareAndSet(false, true)) release.run(); }

    /** Reuses large arrays, with a strict budget even when encoding cannot keep up. */
    static final class Pool implements AutoCloseable {
        private final int width, height, limit;
        private final ConcurrentLinkedQueue<byte[]> reusable = new ConcurrentLinkedQueue<>();
        private int allocated;
        private boolean closed;
        Pool(int width, int height, int limit) { this.width = width; this.height = height; this.limit = limit; }
        synchronized RawFrame acquire() {
            if (closed) return null;
            byte[] bytes = reusable.poll();
            if (bytes == null) {
                if (allocated >= limit) return null;
                bytes = new byte[Math.multiplyExact(Math.multiplyExact(width, height), 4)];
                allocated++;
            }
            byte[] owned = bytes;
            return new RawFrame(width, height, owned, () -> recycle(owned));
        }
        private synchronized void recycle(byte[] bytes) { if (!closed) reusable.offer(bytes); }
        @Override public synchronized void close() { closed = true; reusable.clear(); }
    }
}
