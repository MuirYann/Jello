package com.mentalfrostbyte.jello.util.client.recording;

import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Real GPU capture checks in an isolated hidden window; no Minecraft, encoder, or user recording files. */
public final class GpuCaptureGlCheck {
    private static final Path OUTPUT = Path.of("target", "gpu-capture-check", "report.txt");
    private static final List<String> results = new ArrayList<>();
    private static final List<Throwable> failures = new ArrayList<>();
    private static int assertions;
    private static long window;

    public static void main(String[] args) throws Exception {
        section("capture options and raw buffer ownership", GpuCaptureGlCheck::optionsAndPool);
        if (!Arrays.asList(args).contains("--no-gl")) {
            GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
            errors.set();
            try {
                check(GLFW.glfwInit(), "GLFW initializes");
                GLFW.glfwDefaultWindowHints();
                GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
                GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
                GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
                GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
                window = GLFW.glfwCreateWindow(32, 32, "GPU recording capture regression", 0, 0);
                check(window != 0, "hidden OpenGL window");
                GLFW.glfwMakeContextCurrent(window);
                GL.createCapabilities();
                check(GL.getCapabilities().OpenGL32, "OpenGL 3.2 capture fixture support");
                results.add("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
                results.add("Renderer: " + GL11.glGetString(GL11.GL_RENDERER));
                section("GPU linear scaling, vertical flip, BGRA, and paired timestamps", GpuCaptureGlCheck::pixelsAndPairing);
                section("full PBO ring returns promptly and drains in order", () -> ringBackpressure(6, 4, 3));
                section("large-capture PBO ring remains bounded", () -> ringBackpressure(1922, 1080, 2));
                section("encoder backpressure and partial-pair buffer recycling", GpuCaptureGlCheck::poolBackpressure);
                section("consumer exceptions surface on the render thread", GpuCaptureGlCheck::consumerFailure);
                section("pending cancellation, invalid source sizes, and GPU resource cleanup", GpuCaptureGlCheck::pendingAndClose);
                section("sRGB attachment bytes with framebuffer-sRGB disabled", () -> srgbFramebuffer(false));
                section("sRGB attachment bytes with framebuffer-sRGB enabled", () -> srgbFramebuffer(true));
                section("default backbuffer capture and canonical read-buffer selection", GpuCaptureGlCheck::defaultFramebuffer);
                section("no remaining OpenGL errors", () -> noGlError("final capture fixture"));
            } finally {
                if (window != 0) {
                    GL.setCapabilities(null);
                    GLFW.glfwDestroyWindow(window);
                    window = 0;
                }
                GLFW.glfwTerminate();
                GLFW.glfwSetErrorCallback(null);
                errors.free();
            }
        }
        String report = "GpuCaptureGlCheck: " + assertions + " assertions, " + failures.size() + " failed sections\n"
                + String.join("\n", results) + "\n"
                + "The capture worker owns every blocking GPU wait; the render-thread path only issues GPU commands.\n";
        Files.createDirectories(OUTPUT.getParent());
        Files.writeString(OUTPUT, report);
        System.out.print(report);
        if (!failures.isEmpty()) {
            AssertionError error = new AssertionError("GPU capture regression failed in " + failures.size() + " section(s)");
            failures.forEach(error::addSuppressed);
            throw error;
        }
    }

    /** Collects pairs delivered by the capture worker and counts dropped pairs. */
    private static final class Drain {
        final LinkedBlockingQueue<GpuFrameCapture.Pair> pairs = new LinkedBlockingQueue<>();
        final AtomicInteger drops = new AtomicInteger();
        void start(GpuFrameCapture capture) { capture.start(pairs::add, drops::incrementAndGet); }
        GpuFrameCapture.Pair next() throws InterruptedException {
            GpuFrameCapture.Pair pair = pairs.poll(5, TimeUnit.SECONDS);
            check(pair != null, "capture worker delivers a completed pair within five seconds");
            return pair;
        }
        void expectNone() throws InterruptedException {
            GpuFrameCapture.Pair pair = pairs.poll(300, TimeUnit.MILLISECONDS);
            if (pair != null) release(pair);
            check(pair == null, "no unexpected pair is delivered");
        }
        void awaitDrops(int expected) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (drops.get() < expected && System.nanoTime() < deadline) Thread.sleep(10);
            check(drops.get() == expected, "capture worker reports exactly " + expected + " dropped pair(s)");
        }
        void releaseAll() { GpuFrameCapture.Pair pair; while ((pair = pairs.poll()) != null) release(pair); }
    }

    private static void optionsAndPool() throws Exception {
        check(CaptureOptions.DEFAULT.equals(new CaptureOptions(1920, 1080, 60)), "default capture settings");
        check(Arrays.equals(CaptureOptions.DEFAULT.fit(3840, 2160), new int[]{1920, 1080}), "4K is fitted to the default GPU target");
        check(Arrays.equals(CaptureOptions.DEFAULT.fit(1000, 777), new int[]{1000, 776}), "native smaller windows are only rounded to even dimensions");
        check(Arrays.equals(CaptureOptions.DEFAULT.fit(2, 2), new int[]{2, 2}), "small native source is not upscaled");
        CaptureOptions maximum = new CaptureOptions(3840, 2160, 200);
        check(Arrays.equals(maximum.fit(3840, 2160), new int[]{3840, 2160}), "maximum capture is 4K at 200 FPS");
        for (CaptureOptions options : List.of(CaptureOptions.DEFAULT, maximum, new CaptureOptions(320, 180, 1))) {
            for (int[] source : new int[][]{{1919, 1079}, {800, 600}, {1080, 1920}, {7680, 4320}, {19, 17}, {2, 3}, {Integer.MAX_VALUE, Integer.MAX_VALUE}}) {
                int[] size = options.fit(source[0], source[1]);
                check(size[0] >= 2 && size[1] >= 2 && (size[0] & 1) == 0 && (size[1] & 1) == 0,
                        "fitted dimensions are positive and even");
                check(size[0] <= source[0] && size[1] <= source[1] && size[0] <= options.width() && size[1] <= options.height(),
                        "fitted dimensions do not upscale or exceed the requested bounds");
                check(Math.abs((long) size[0] * source[1] - (long) size[1] * source[0]) <= 2L * Math.max(source[0], source[1]),
                        "even rounding preserves the source aspect ratio within two pixels");
            }
        }
        for (int[] invalid : new int[][]{{15, 16, 30}, {16, 15, 30}, {3841, 2160, 60}, {3840, 2161, 60}, {16, 16, 0}, {16, 16, 201}}) {
            expect(IllegalArgumentException.class, () -> new CaptureOptions(invalid[0], invalid[1], invalid[2]), "invalid capture limits are rejected");
        }
        expect(IllegalArgumentException.class, () -> CaptureOptions.DEFAULT.fit(0, 1080), "minimized source width is rejected");
        expect(IllegalArgumentException.class, () -> CaptureOptions.DEFAULT.fit(1920, 1), "minimized source height is rejected");
        expect(IllegalArgumentException.class, () -> new RawFrame(2, 2, new byte[15]), "raw byte length must match BGRA dimensions");
        expect(IllegalArgumentException.class, () -> new RawFrame(0, 1, new byte[0]), "raw frame dimensions must be positive");
        byte[] bytes = {(byte) 0x33, (byte) 0x22, (byte) 0x11, 7, (byte) 0xCC, (byte) 0xBB, (byte) 0xAA, 9};
        try (RawFrame frame = new RawFrame(1, 2, bytes)) {
            BufferedImage image = frame.image();
            check((image.getRGB(0, 0) & 0xFFFFFF) == 0x112233 && (image.getRGB(0, 1) & 0xFFFFFF) == 0xAABBCC,
                    "software compatibility image preserves top-down BGRA channel order");
        }
        RawFrame.Pool pool = new RawFrame.Pool(2, 2, 2);
        RawFrame first = pool.acquire(), second = pool.acquire();
        check(first != null && second != null && first.pixels != second.pixels && pool.acquire() == null, "pool obeys its strict allocation budget");
        first.close();
        first.close();
        RawFrame reused = pool.acquire();
        check(reused != null && reused != first && reused.pixels == first.pixels && pool.acquire() == null,
                "closing twice cannot recycle an owned byte array twice");
        pool.close();
        second.close();
        reused.close();
        check(pool.acquire() == null, "pool closure rejects acquisition and tolerates late frame releases");
    }

    private static void pixelsAndPairing() throws Exception {
        try (Fixture fixture = new Fixture(); GpuFrameCapture capture = new GpuFrameCapture(6, 4, window)) {
            fixture.install();
            Drain drain = new Drain();
            drain.start(capture);
            Snapshot before = new Snapshot();
            byte[] clean = pattern(fixture.source.width, fixture.source.height, 1);
            byte[] hud = pattern(fixture.source.width, fixture.source.height, 7);
            fixture.source.upload(clean);
            check(capture.begin(9_876_543_210_123L, fixture.source.id, fixture.source.width, fixture.source.height), "clean capture starts");
            before.verifyCapture("begin", fixture.source.id);
            fixture.source.upload(hud); // GPU command ordering must retain the earlier clean pixels.
            capture.end(fixture.source.id, fixture.source.width, fixture.source.height);
            before.verifyCapture("end", fixture.source.id);
            GL11.glFinish();
            GpuFrameCapture.Pair pair = drain.next();
            try {
                check(pair.timestamp() == 9_876_543_210_123L, "the complete pair retains the exact 64-bit clean timestamp");
                check(pair.clean() != pair.hud() && pair.clean().pixels != pair.hud().pixels, "clean and HUD frames have independent owned arrays");
                compare(pair.clean(), clean, fixture.source.width, fixture.source.height, "clean");
                compare(pair.hud(), hud, fixture.source.width, fixture.source.height, "HUD");
                drain.expectNone();
                fixture.verifyPackSentinel();
                noGlError("scaled clean/HUD readback");
            } finally { release(pair); }
        }
        try (Fixture fixture = new Fixture(); GpuFrameCapture capture = new GpuFrameCapture(14, 10, window)) {
            byte[] nativePixels = pattern(14, 10, 3);
            fixture.source.upload(nativePixels);
            fixture.install();
            Drain drain = new Drain();
            drain.start(capture);
            submit(capture, fixture, 77);
            GL11.glFinish();
            GpuFrameCapture.Pair pair = drain.next();
            try {
                compare(pair.clean(), nativePixels, 14, 10, "native clean");
                compare(pair.hud(), nativePixels, 14, 10, "native HUD");
            } finally { release(pair); }
            drain.expectNone();
            noGlError("native-size capture");
        }
    }

    private static void ringBackpressure(int width, int height, int capacity) throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.source.upload(pattern(14, 10, 2));
            fixture.install();
            Snapshot before = new Snapshot();
            try (GpuFrameCapture capture = new GpuFrameCapture(width, height, window)) {
                before.verify("capture allocation");
                // The worker is not started yet, so accepted pairs accumulate in the bounded ring.
                for (int i = 0; i < capacity; i++) submit(capture, fixture, 1000L + i * 37);
                long started = System.nanoTime();
                for (int i = 0; i < 128; i++) {
                    check(!capture.begin(-1, fixture.source.id, 14, 10), "a full PBO ring rejects new work immediately");
                    capture.end(fixture.source.id, 14, 10);
                }
                long elapsed = System.nanoTime() - started;
                check(elapsed < TimeUnit.SECONDS.toNanos(2), "128 full-ring submissions complete within two seconds");
                results.add("Full-ring " + width + "x" + height + ": 128 rejected submissions in " + TimeUnit.NANOSECONDS.toMicros(elapsed) + " us");
                before.verifyCapture("full ring", fixture.source.id);
                Drain drain = new Drain();
                drain.start(capture);
                GL11.glFinish();
                List<Long> timestamps = new ArrayList<>();
                for (int i = 0; i < capacity; i++) {
                    GpuFrameCapture.Pair pair = drain.next();
                    timestamps.add(pair.timestamp());
                    release(pair);
                }
                check(timestamps.size() == capacity, "ring capacity is bounded at " + capacity + " pairs");
                for (int i = 0; i < capacity; i++) check(timestamps.get(i) == 1000L + i * 37, "ring preserves accepted timestamp order");
                drain.expectNone();
                check(capture.begin(5000, fixture.source.id, 14, 10), "draining releases a PBO slot for reuse");
                capture.discardPending();
                before.verifyCapture("recycled ring", fixture.source.id);
                fixture.verifyPackSentinel();
            }
            before.verifyCapture("capture closure", fixture.source.id);
            noGlError("ring backpressure");
        }
    }

    private static void poolBackpressure() throws Exception {
        List<GpuFrameCapture.Pair> held = new ArrayList<>();
        try (Fixture fixture = new Fixture(); GpuFrameCapture capture = new GpuFrameCapture(6, 4, window)) {
            fixture.install();
            Drain drain = new Drain();
            drain.start(capture);
            Snapshot before = new Snapshot();
            for (int i = 0; i < 4; i++) {
                submit(capture, fixture, i);
                held.add(drain.next());
            }
            check(held.size() == 4, "encoder can hold the full eight-array budget");
            submit(capture, fixture, 5);
            GL11.glFinish();
            drain.awaitDrops(1);
            drain.expectNone();
            GpuFrameCapture.Pair returned = held.get(0);
            returned.clean().close();
            submit(capture, fixture, 6);
            GL11.glFinish();
            drain.awaitDrops(2);
            drain.expectNone();
            returned.hud().close();
            submit(capture, fixture, 7);
            GL11.glFinish();
            GpuFrameCapture.Pair pair = drain.next();
            try {
                check(pair.clean().pixels == returned.clean().pixels && pair.hud().pixels == returned.hud().pixels,
                        "both exact arrays are recycled, including the temporary single-array acquisition");
                check(pair.timestamp() == 7, "backpressure does not substitute stale clean/HUD timestamps");
            } finally { release(pair); }
            before.verifyCapture("pool backpressure and recovery", fixture.source.id);
            noGlError("pool recycling");
        } finally { held.forEach(GpuCaptureGlCheck::release); }
    }

    private static void consumerFailure() throws Exception {
        try (Fixture fixture = new Fixture(); GpuFrameCapture capture = new GpuFrameCapture(6, 4, window)) {
            fixture.install();
            Snapshot before = new Snapshot();
            capture.start(pair -> { release(pair); throw new RejectedPair(); }, () -> { });
            submit(capture, fixture, 200);
            GL11.glFinish();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            boolean surfaced = false;
            while (System.nanoTime() < deadline) {
                try {
                    if (capture.begin(300, fixture.source.id, 14, 10)) capture.discardPending();
                    Thread.sleep(20);
                } catch (IOException expected) {
                    surfaced = true;
                    break;
                }
            }
            check(surfaced, "a throwing consumer stops the worker and surfaces as an IOException on the render thread");
            before.verifyCapture("failed capture remains in the canonical state", fixture.source.id);
            noGlError("consumer failure reporting");
        }
    }

    private static void pendingAndClose() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.install();
            Snapshot before = new Snapshot();
            GpuFrameCapture capture = new GpuFrameCapture(6, 4, window);
            try {
                Drain drain = new Drain();
                drain.start(capture);
                capture.end(fixture.source.id, 14, 10);
                drain.expectNone();
                check(capture.begin(10, fixture.source.id, 14, 10), "pending clean frame begins");
                check(capture.begin(20, fixture.source.id, 14, 10), "a new begin discards an unmatched pending clean frame");
                capture.end(fixture.source.id, 14, 10);
                GL11.glFinish();
                GpuFrameCapture.Pair pair = drain.next();
                check(pair.timestamp() == 20, "only a complete matching pair is delivered");
                release(pair);
                drain.expectNone();
                check(capture.begin(30, fixture.source.id, 14, 10), "explicit pending cancellation starts");
                capture.discardPending();
                capture.end(fixture.source.id, 14, 10);
                drain.expectNone();
                check(!capture.begin(40, fixture.source.id, 0, 10), "minimized source rejects begin");
                check(capture.begin(50, fixture.source.id, 14, 10), "a valid source recovers after minimized begin");
                expect(IOException.class, () -> capture.end(fixture.source.id, 14, 0), "minimized HUD source is reported");
                capture.discardPending();
                before.verifyCapture("cancelled and invalid source dimensions", fixture.source.id);
                submit(capture, fixture, 60);
                GL11.glFinish();
                release(drain.next());
                capture.close();
                capture.close();
                check(!capture.begin(80, fixture.source.id, 14, 10), "closed capture rejects begin");
                capture.end(fixture.source.id, 14, 10);
                drain.expectNone();
                drain.releaseAll();
                before.verifyCapture("closed capture state", fixture.source.id);
                noGlError("pending cancellation and closure");
            } finally { capture.close(); }
        }
        // Resource cleanup with outstanding, undrained fences: no worker consumes these slots.
        try (Fixture fixture = new Fixture()) {
            fixture.install();
            GpuFrameCapture capture = new GpuFrameCapture(6, 4, window);
            try {
                submit(capture, fixture, 60);
                check(capture.begin(70, fixture.source.id, 14, 10), "close fixture contains both ready and pending slots");
                GL11.glFinish();
                int framebuffer = integer(capture, "framebuffer"), renderbuffer = integer(capture, "color");
                List<Integer> buffers = new ArrayList<>();
                List<Long> fences = new ArrayList<>();
                for (Object slot : (Object[]) value(capture, "slots")) {
                    buffers.add(integer(slot, "clean"));
                    buffers.add(integer(slot, "hud"));
                    long fence = (long) value(slot, "fence");
                    if (fence != 0) fences.add(fence);
                }
                check(GL30.glIsFramebuffer(framebuffer) && GL30.glIsRenderbuffer(renderbuffer) && !fences.isEmpty(),
                        "close fixture owns real GPU storage and a ready fence");
                capture.close();
                capture.close();
                check(!GL30.glIsFramebuffer(framebuffer) && !GL30.glIsRenderbuffer(renderbuffer), "close deletes the capture surface exactly once");
                for (int buffer : buffers) check(!GL15.glIsBuffer(buffer), "close deletes every PBO");
                for (long fence : fences) check(!GL32.glIsSync(fence), "close deletes every outstanding fence");
                noGlError("outstanding fence cleanup");
            } finally { capture.close(); }
        }
    }

    private static void srgbFramebuffer(boolean srgbEnabled) throws Exception {
        try (Fixture fixture = new Fixture(); Surface source = new Surface(14, 10, GL21.GL_SRGB8_ALPHA8)) {
            byte[] pixels = pattern(14, 10, 4);
            source.upload(pixels);
            fixture.install();
            if (srgbEnabled) GL11.glEnable(GL30.GL_FRAMEBUFFER_SRGB); else GL11.glDisable(GL30.GL_FRAMEBUFFER_SRGB);
            Snapshot before = new Snapshot();
            try (GpuFrameCapture capture = new GpuFrameCapture(14, 10, window)) {
                before.verify("sRGB capture allocation");
                Drain drain = new Drain();
                drain.start(capture);
                check(capture.begin(600, source.id, 14, 10), "sRGB attachment clean capture begins");
                capture.end(source.id, 14, 10);
                GL11.glFinish();
                GpuFrameCapture.Pair pair = drain.next();
                try {
                    before.verifyCapture("sRGB attachment readback", source.id);
                    check(readBuffer(source.id) == GL30.GL_COLOR_ATTACHMENT0, "sRGB source reads its canonical color attachment");
                    RawFrame frame = pair.clean();
                    int top = (source.height - 1) * source.width * 4;
                    results.add("Non-default sRGB source, FRAMEBUFFER_SRGB=" + srgbEnabled + ": first BGRA="
                            + Arrays.toString(new int[]{frame.pixels[0] & 255, frame.pixels[1] & 255, frame.pixels[2] & 255, frame.pixels[3] & 255})
                            + ", expected=" + Arrays.toString(new int[]{pixels[top + 2] & 255, pixels[top + 1] & 255, pixels[top] & 255, pixels[top + 3] & 255}));
                    compare(frame, pixels, 14, 10, "sRGB clean");
                    compare(pair.hud(), pixels, 14, 10, "sRGB HUD");
                    noGlError("sRGB framebuffer path");
                } finally { release(pair); }
            }
            before.verifyCapture("sRGB capture closure", source.id);
        }
    }

    private static void defaultFramebuffer() throws Exception {
        try (Fixture fixture = new Fixture(); GpuFrameCapture capture = new GpuFrameCapture(8, 8, window)) {
            readBuffer(0, GL11.GL_FRONT);
            int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
            results.add("Default framebuffer color encoding: 0x" + Integer.toHexString(GL30.glGetFramebufferAttachmentParameteri(
                    GL30.GL_READ_FRAMEBUFFER, GL11.GL_BACK_LEFT, GL30.GL_FRAMEBUFFER_ATTACHMENT_COLOR_ENCODING)));
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
            clearBackbuffer(.2F, .4F, .8F);
            fixture.install();
            Drain drain = new Drain();
            drain.start(capture);
            Snapshot before = new Snapshot();
            check(capture.begin(1234, 0, 32, 32), "default backbuffer clean capture begins");
            before.verifyCapture("default backbuffer begin", 0);
            check(readBuffer(0) == GL11.GL_BACK, "default backbuffer is read from its back buffer");
            clearBackbuffer(.8F, .2F, .4F);
            fixture.install();
            capture.end(0, 32, 32);
            before.verifyCapture("default backbuffer end", 0);
            check(readBuffer(0) == GL11.GL_BACK, "default backbuffer read buffer remains the back buffer");
            GL11.glFinish();
            GpuFrameCapture.Pair pair = drain.next();
            try {
                check(pair.timestamp() == 1234, "default backbuffer pair retains its timestamp");
                solid(pair.clean(), new int[]{204, 102, 51, 255});
                solid(pair.hud(), new int[]{102, 51, 204, 255});
                before.verifyCapture("default backbuffer drain", 0);
                noGlError("default framebuffer path");
            } finally { release(pair); }
        } finally { readBuffer(0, GL11.GL_BACK); }
    }

    private static void submit(GpuFrameCapture capture, Fixture fixture, long timestamp) throws IOException {
        check(capture.begin(timestamp, fixture.source.id, fixture.source.width, fixture.source.height), "available ring accepts pair " + timestamp);
        capture.end(fixture.source.id, fixture.source.width, fixture.source.height);
    }

    private static byte[] pattern(int width, int height, int seed) {
        byte[] rgba = new byte[width * height * 4];
        for (int y = 0, p = 0; y < height; y++) for (int x = 0; x < width; x++) {
            rgba[p++] = (byte) ((x * 23 + y * 13 + seed * 17) & 255);
            rgba[p++] = (byte) ((x * 7 + y * 31 + seed * 19) & 255);
            rgba[p++] = (byte) ((x * 37 + y * 3 + seed * 29) & 255);
            rgba[p++] = (byte) (40 + ((x * 11 + y * 9 + seed * 5) % 200));
        }
        return rgba;
    }

    private static void compare(RawFrame frame, byte[] rgba, int sourceWidth, int sourceHeight, String label) {
        int[] channels = {2, 1, 0, 3};
        for (int y = 0; y < frame.height; y++) for (int x = 0; x < frame.width; x++) {
            // Independent CPU reference for GL_LINEAR pixel centers, starting from bottom-up RGBA input.
            double sx = (x + .5) * sourceWidth / frame.width - .5;
            double sy = sourceHeight - (y + .5) * sourceHeight / frame.height - .5;
            for (int channel = 0; channel < 4; channel++) {
                int expected = sample(rgba, sourceWidth, sourceHeight, sx, sy, channels[channel]);
                int actual = frame.pixels[(y * frame.width + x) * 4 + channel] & 255;
                check(Math.abs(expected - actual) <= 2,
                        label + " scaled top-down BGRA pixel " + x + "," + y + " channel " + channel + ": expected " + expected + ", got " + actual);
            }
        }
    }

    private static int sample(byte[] rgba, int width, int height, double x, double y, int channel) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double fx = x - x0, fy = y - y0;
        double result = 0;
        for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 2; dx++) {
            int px = Math.max(0, Math.min(width - 1, x0 + dx));
            int py = Math.max(0, Math.min(height - 1, y0 + dy));
            result += (rgba[(py * width + px) * 4 + channel] & 255) * (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy);
        }
        return (int) Math.round(result);
    }

    private static void solid(RawFrame frame, int[] bgra) {
        for (int p = 0; p < frame.pixels.length; p++) {
            int actual = frame.pixels[p] & 255, expected = bgra[p % 4];
            check(Math.abs(actual - expected) <= 2, "default backbuffer BGRA pixel " + p + ": expected " + expected + ", got " + actual);
        }
    }

    private static void clearBackbuffer(float red, float green, float blue) {
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, 0);
        GL11.glDrawBuffer(GL11.GL_BACK);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL30.GL_FRAMEBUFFER_SRGB);
        GL11.glColorMask(true, true, true, true);
        GL11.glClearColor(red, green, blue, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
    }

    private static final class Fixture implements AutoCloseable {
        final Surface source = new Surface(14, 10), read = new Surface(20, 16), draw = new Surface(20, 16);
        final int pack = GL15.glGenBuffers(), unpack = GL15.glGenBuffers(), renderbuffer = GL30.glGenRenderbuffers();
        final byte[] sentinel = new byte[4096];

        Fixture() {
            Arrays.fill(sentinel, (byte) 0x6B);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pack);
            GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, BufferUtils.createByteBuffer(sentinel.length).put(sentinel).flip(), GL15.GL_STREAM_READ);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpack);
            GL15.glBufferData(GL21.GL_PIXEL_UNPACK_BUFFER, 128L, GL15.GL_STREAM_DRAW);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbuffer);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, 4, 4);
            source.upload(pattern(14, 10, 0));
            noGlError("fixture allocation");
        }

        void install() {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read.id);
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT1);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw.id);
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT1);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbuffer);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pack);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpack);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 8);
            GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 23);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 3);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 5);
            GL11.glPixelStorei(GL11.GL_PACK_SWAP_BYTES, GL11.GL_TRUE);
            GL11.glPixelStorei(GL11.GL_PACK_LSB_FIRST, GL11.GL_TRUE);
            GL11.glPixelStorei(GL12.GL_PACK_IMAGE_HEIGHT, 31);
            GL11.glPixelStorei(GL12.GL_PACK_SKIP_IMAGES, 2);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 8);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 29);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 2);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 3);
            GL13.glActiveTexture(GL13.GL_TEXTURE3);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, read.textures[1]);
            GL11.glViewport(2, 3, 17, 19);
            GL11.glScissor(2, 3, 1, 1);
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL30.GL_FRAMEBUFFER_SRGB);
            GL11.glColorMask(false, true, false, true);
            noGlError("non-default fixture state");
        }

        void verifyPackSentinel() {
            int previous = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
            try {
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pack);
                ByteBuffer data = BufferUtils.createByteBuffer(sentinel.length);
                GL15.glGetBufferSubData(GL21.GL_PIXEL_PACK_BUFFER, 0, data);
                for (int i = 0; i < sentinel.length; i++) check(data.get(i) == sentinel[i], "caller-owned pack PBO bytes are unchanged");
            } finally { GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, previous); }
        }

        @Override public void close() {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL30.GL_FRAMEBUFFER_SRGB);
            GL11.glColorMask(true, true, true, true);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            for (int pname : new int[]{GL11.GL_PACK_ROW_LENGTH, GL11.GL_PACK_SKIP_ROWS, GL11.GL_PACK_SKIP_PIXELS,
                    GL11.GL_PACK_SWAP_BYTES, GL11.GL_PACK_LSB_FIRST, GL12.GL_PACK_IMAGE_HEIGHT, GL12.GL_PACK_SKIP_IMAGES,
                    GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS}) GL11.glPixelStorei(pname, 0);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            source.close(); read.close(); draw.close();
            GL15.glDeleteBuffers(pack); GL15.glDeleteBuffers(unpack); GL30.glDeleteRenderbuffers(renderbuffer);
        }
    }

    private static final class Surface implements AutoCloseable {
        final int id = GL30.glGenFramebuffers();
        final int[] textures = {GL11.glGenTextures(), GL11.glGenTextures()};
        final int width, height;

        Surface(int width, int height) { this(width, height, GL11.GL_RGBA8); }

        Surface(int width, int height, int internalFormat) {
            this.width = width; this.height = height;
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, id);
            for (int i = 0; i < textures.length; i++) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, textures[i]);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0 + i, GL11.GL_TEXTURE_2D, textures[i], 0);
            }
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT1);
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);
            check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE, "complete dual-attachment source FBO");
        }

        void upload(byte[] rgba) {
            int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), pbo = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
            int[] names = {GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS};
            int[] previous = Arrays.stream(names).map(GL11::glGetInteger).toArray();
            try {
                GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
                for (int name : names) GL11.glPixelStorei(name, name == GL11.GL_UNPACK_ALIGNMENT ? 1 : 0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, textures[0]);
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE,
                        BufferUtils.createByteBuffer(rgba.length).put(rgba).flip());
            } finally {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
                GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, pbo);
                for (int i = 0; i < names.length; i++) GL11.glPixelStorei(names[i], previous[i]);
            }
        }

        @Override public void close() {
            GL30.glDeleteFramebuffers(id);
            for (int texture : textures) GL11.glDeleteTextures(texture);
        }
    }

    private static final class Snapshot {
        private static final int[] INTEGER_STATES = {GL30.GL_READ_FRAMEBUFFER_BINDING, GL30.GL_DRAW_FRAMEBUFFER_BINDING,
                GL30.GL_RENDERBUFFER_BINDING, GL21.GL_PIXEL_PACK_BUFFER_BINDING, GL21.GL_PIXEL_UNPACK_BUFFER_BINDING,
                GL11.GL_PACK_ALIGNMENT, GL11.GL_PACK_ROW_LENGTH, GL11.GL_PACK_SKIP_ROWS, GL11.GL_PACK_SKIP_PIXELS,
                GL11.GL_PACK_SWAP_BYTES, GL11.GL_PACK_LSB_FIRST, GL12.GL_PACK_IMAGE_HEIGHT, GL12.GL_PACK_SKIP_IMAGES,
                GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS,
                GL11.GL_READ_BUFFER, GL11.GL_DRAW_BUFFER, GL13.GL_ACTIVE_TEXTURE, GL11.GL_TEXTURE_BINDING_2D, GL20.GL_CURRENT_PROGRAM};
        /** States the per-frame capture path never touches. */
        private static final int[] UNTOUCHED = {GL30.GL_RENDERBUFFER_BINDING, GL21.GL_PIXEL_UNPACK_BUFFER_BINDING,
                GL11.GL_PACK_SWAP_BYTES, GL11.GL_PACK_LSB_FIRST, GL12.GL_PACK_IMAGE_HEIGHT, GL12.GL_PACK_SKIP_IMAGES,
                GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS,
                GL13.GL_ACTIVE_TEXTURE, GL11.GL_TEXTURE_BINDING_2D, GL20.GL_CURRENT_PROGRAM};
        private static final int[] FLAGS = {GL11.GL_SCISSOR_TEST, GL11.GL_BLEND, GL11.GL_DEPTH_TEST, GL30.GL_FRAMEBUFFER_SRGB};
        final Map<Integer, Integer> integers = new LinkedHashMap<>();
        final boolean[] flags = new boolean[FLAGS.length];
        final int[] viewport = vector(GL11.GL_VIEWPORT), scissor = vector(GL11.GL_SCISSOR_BOX);
        final byte[] mask = colorMask();

        Snapshot() {
            for (int name : INTEGER_STATES) integers.put(name, GL11.glGetInteger(name));
            for (int i = 0; i < FLAGS.length; i++) flags[i] = GL11.glIsEnabled(FLAGS[i]);
        }

        /** Allocation restores the exact driver state, including the caller's framebuffer bindings. */
        void verify(String operation) {
            for (Map.Entry<Integer, Integer> state : integers.entrySet()) check(GL11.glGetInteger(state.getKey()) == state.getValue(),
                    operation + " restores GL state 0x" + Integer.toHexString(state.getKey()));
            for (int i = 0; i < FLAGS.length; i++) check(GL11.glIsEnabled(FLAGS[i]) == flags[i], operation + " restores GL capability 0x" + Integer.toHexString(FLAGS[i]));
            check(Arrays.equals(viewport, vector(GL11.GL_VIEWPORT)), operation + " preserves viewport");
            check(Arrays.equals(scissor, vector(GL11.GL_SCISSOR_BOX)), operation + " preserves scissor bounds");
            check(Arrays.equals(mask, colorMask()), operation + " preserves color mask");
        }

        /**
         * The per-frame path normalizes the states Minecraft leaves at its capture hooks instead of
         * querying and restoring arbitrary caller state: both framebuffer bindings become the source,
         * the pack buffer unbinds, pack layout returns to defaults, scissor/sRGB are disabled. Every
         * other state, including unpack layout, textures, viewport and color mask, stays untouched.
         */
        void verifyCapture(String operation, int source) {
            for (int name : UNTOUCHED) check(GL11.glGetInteger(name) == integers.get(name),
                    operation + " leaves GL state 0x" + Integer.toHexString(name) + " untouched");
            check(GL11.glIsEnabled(GL11.GL_BLEND) == flags[1] && GL11.glIsEnabled(GL11.GL_DEPTH_TEST) == flags[2],
                    operation + " preserves blend and depth-test capabilities");
            check(Arrays.equals(viewport, vector(GL11.GL_VIEWPORT)), operation + " preserves viewport");
            check(Arrays.equals(scissor, vector(GL11.GL_SCISSOR_BOX)), operation + " preserves scissor bounds");
            check(Arrays.equals(mask, colorMask()), operation + " preserves color mask");
            check(GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING) == source, operation + " binds the source framebuffer for reads");
            check(GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) == source, operation + " binds the source framebuffer for draws");
            check(GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING) == 0, operation + " unbinds the pixel-pack buffer");
            check(GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT) == 4 && GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH) == 0
                    && GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS) == 0 && GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS) == 0,
                    operation + " restores default pixel-pack layout");
            check(!GL11.glIsEnabled(GL11.GL_SCISSOR_TEST) && !GL11.glIsEnabled(GL30.GL_FRAMEBUFFER_SRGB),
                    operation + " leaves scissor and framebuffer-sRGB disabled");
        }
    }

    private static int readBuffer(int framebuffer) {
        int previous = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        try { GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer); return GL11.glGetInteger(GL11.GL_READ_BUFFER); }
        finally { GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previous); }
    }

    private static void readBuffer(int framebuffer, int selection) {
        int previous = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        try { GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer); GL11.glReadBuffer(selection); }
        finally { GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previous); }
    }

    private static int[] vector(int name) {
        IntBuffer values = BufferUtils.createIntBuffer(4);
        GL11.glGetIntegerv(name, values);
        return new int[]{values.get(0), values.get(1), values.get(2), values.get(3)};
    }

    private static byte[] colorMask() {
        ByteBuffer values = BufferUtils.createByteBuffer(4);
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, values);
        return new byte[]{values.get(0), values.get(1), values.get(2), values.get(3)};
    }

    private static int integer(Object object, String name) throws Exception { return (int) value(object, name); }
    private static Object value(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }
    private static void release(GpuFrameCapture.Pair pair) { pair.clean().close(); pair.hud().close(); }
    private static void noGlError(String operation) { int error = GL11.glGetError(); check(error == GL11.GL_NO_ERROR, operation + " GL error 0x" + Integer.toHexString(error)); }
    private static void expect(Class<? extends Throwable> type, Checked action, String message) throws Exception {
        try { action.run(); } catch (Throwable failure) {
            if (type.isInstance(failure)) { check(true, message); return; }
            throw failure;
        }
        throw new AssertionError(message + ": expected " + type.getSimpleName());
    }
    private static void section(String label, Checked action) {
        int before = assertions;
        try { action.run(); results.add("PASS " + label + " (" + (assertions - before) + " assertions)"); }
        catch (Throwable failure) { failures.add(failure); results.add("FAIL " + label + ": " + failure); failure.printStackTrace(); }
    }
    private static void check(boolean condition, String message) { assertions++; if (!condition) throw new AssertionError(message); }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static final class RejectedPair extends RuntimeException { }
}
