package com.mentalfrostbyte.jello.util.client.recording;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.network.play.server.SCombatPacket;
import net.minecraft.network.play.server.SEntityStatusPacket;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;

/**
 * Recorder facade. GPU capture hooks only enqueue transfers on the render thread; H.264/JPEG encoding
 * and disk IO belong to the bounded writer. Clean and HUD tracks retain the original capture clock.
 * Ordinary screens are in the HUD/GUI track; the recorder editor is captured before it draws.
 */
public final class RecordingService {
    public static final int CAPTURE_FPS = CaptureOptions.DEFAULT.fps();
    private static final String RECORDING_SCREEN = "com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording.RecordingScreen";
    private static final class Holder { private static final RecordingService INSTANCE = new RecordingService(); }
    public static RecordingService get() { return Holder.INSTANCE; }

    private volatile RecordingStore store;
    private ExportEngine exports;
    private volatile RecordingSession session;
    private volatile String lastError;
    private volatile boolean closed;
    private volatile boolean deletingLibrary;
    private final Path directoryOverride;
    private volatile Object recordingWorld;
    private volatile long startedNanos;
    private long lastElapsedMillis;
    private CaptureClock captureClock;
    private GpuFrameCapture capture;
    private boolean pendingCapture;
    private volatile RecordingPreferences preferences;
    private volatile String sessionError;
    private boolean stopNotified, failureNotified;
    private volatile CompletableFuture<EncoderCapabilities> encoder;
    private CaptureOptions encoderOptions;
    private int encoderWidth, encoderHeight;
    private String gpuVendor = "";
    private final ArrayBlockingQueue<Signal> signals = new ArrayBlockingQueue<>(256);
    private KillTracker killTracker = new KillTracker();

    private RecordingService() { this(null); }
    /** Private fixture constructor; an explicit library never installs global listeners or JVM hooks. */
    private RecordingService(Path directory) {
        directoryOverride = directory == null ? null : directory.toAbsolutePath().normalize();
        if (directory == null) {
            EventBus.register(this);
            Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown, "sigma-recording-shutdown"));
        }
    }
    private synchronized RecordingStore store() throws IOException {
        if (store == null) {
            store = new RecordingStore(directory(), this::setError);
            exports = new ExportEngine(store, this::setError);
        }
        return store;
    }
    private Path defaultDirectory() {
        return directoryOverride != null ? directoryOverride
                : Client.getInstance().file.toPath().resolve("recordings").toAbsolutePath().normalize();
    }
    private Path preferencesFile() {
        return directoryOverride != null ? directoryOverride.resolve("recording.properties")
                : Client.getInstance().file.toPath().resolve("recording.properties");
    }
    public synchronized RecordingPreferences preferences() {
        if (preferences == null) {
            preferences = RecordingPreferences.load(preferencesFile());
        }
        return preferences;
    }
    public Path directory() { return preferences().resolveDirectory(defaultDirectory()); }
    public synchronized boolean canChangePreferences() {
        return !closed && !deletingLibrary && !isBusy() && (exports == null || !exports.isBusy());
    }
    /** Prepare a new library off the render thread, then publish settings only after a successful save. */
    public void savePreferences(RecordingPreferences next) throws IOException {
        if (next == null) throw new IllegalArgumentException("Choose recording settings");
        RecordingPreferences before;
        Path target;
        boolean changingDirectory;
        synchronized (this) {
            if (!canChangePreferences()) throw new IllegalStateException("Stop recording and wait for exports before changing settings");
            before = preferences();
            target = next.resolveDirectory(defaultDirectory());
            changingDirectory = !target.equals(directory());
        }
        RecordingStore prepared = changingDirectory ? new RecordingStore(target, this::setError) : null;
        boolean applied = false;
        try {
            if (changingDirectory) {
                Path probe = Files.createTempFile(target, ".sigma-recording-write-", ".tmp");
                Files.delete(probe);
            }
            synchronized (this) {
                if (preferences != before || !canChangePreferences()) throw new IllegalStateException("Recording settings changed; please retry");
                next.save(preferencesFile());
                if (changingDirectory) {
                    if (exports != null) exports.shutdown();
                    if (store != null) store.closeReaders();
                    store = prepared;
                    exports = new ExportEngine(prepared, this::setError);
                    encoder = null;
                }
                if (!next.capture().equals(before.capture())) encoder = null;
                preferences = next;
                applied = true;
            }
        } finally {
            if (!applied && prepared != null) prepared.closeReaders();
        }
    }
    public List<RecordingEntry> list() {
        try { return store().list(); }
        catch (IOException failure) { setError("Cannot load recordings: " + message(failure)); return List.of(); }
    }

    /** Prepares the actual fitted dual-track format off the game thread, including bounded setup. */
    public synchronized void prepareEncoder() {
        CaptureOptions options = captureOptions();
        int width = options.width(), height = options.height();
        if (RenderSystem.isOnRenderThread()) {
            String vendor = GL11.glGetString(GL11.GL_VENDOR);
            if (vendor != null) gpuVendor = vendor;
            Minecraft mc = Minecraft.getInstance();
            if (mc.getMainWindow() != null && mc.getMainWindow().getFramebufferWidth() >= 2
                    && mc.getMainWindow().getFramebufferHeight() >= 2) {
                int[] fit = options.fit(mc.getMainWindow().getFramebufferWidth(), mc.getMainWindow().getFramebufferHeight());
                width = fit[0]; height = fit[1];
            }
        }
        prepareEncoder(options, width, height);
    }
    private void prepareEncoder(CaptureOptions options, int width, int height) {
        if (encoder != null && (encoderOptions == null || encoderOptions.equals(options)
                && encoderWidth == width && encoderHeight == height)) return;
        encoderOptions = options; encoderWidth = width; encoderHeight = height;
        encoder = EncoderCapabilities.prepareAsync(directory(), gpuVendor, width, height, options.fps(), options.bitrateKbps());
    }
    public boolean encoderPreparing() {
        CompletableFuture<EncoderCapabilities> preparation = encoder;
        return preparation == null || !preparation.isDone();
    }
    /** Installer/probe status remains visible even when an older session uses a fallback encoder. */
    public String encoderStatus() { return EncoderCapabilities.status(directory()); }
    public CaptureOptions captureOptions() { return preferences().capture(); }
    public synchronized void captureOptions(CaptureOptions options) {
        if (options == null) throw new IllegalArgumentException("Choose capture settings");
        RecordingPreferences before = preferences();
        try { savePreferences(new RecordingPreferences(options, before.toggleKey(), before.saveDirectory())); }
        catch (IOException failure) { throw new UncheckedIOException("Cannot save recording settings", failure); }
    }
    public String encoderDescription() {
        RecordingSession current = session;
        if (current != null && !current.isFinished()) return current.encoderDescription();
        CompletableFuture<EncoderCapabilities> detection = encoder;
        if (detection == null || !detection.isDone()) return encoderStatus();
        try { return detection.join().description(); }
        catch (RuntimeException failure) { return "Software JPEG compatibility encoder"; }
    }

    public synchronized boolean start() {
        if (closed) return startFailed("Recorder is shutting down");
        if (deletingLibrary) return startFailed("Wait for recording deletion to finish before starting another capture");
        if (isBusy()) return startFailed(isRecording() ? "Recording is already active" : "Wait for the previous recording to finish saving");
        if (session != null) { notifyStopped(session); notifyCaptureFailure(); }
        Minecraft mc = Minecraft.getInstance();
        if (mc.world == null || mc.player == null) return startFailed("Join a world before starting a recording");
        GpuFrameCapture prepared = null;
        try {
            RenderSystem.assertThread(RenderSystem::isOnRenderThread);
            CaptureOptions options = captureOptions();
            prepareEncoder();
            int[] size = options.fit(mc.getMainWindow().getFramebufferWidth(), mc.getMainWindow().getFramebufferHeight());
            int width = size[0], height = size[1];
            prepareEncoder(options, width, height);
            if (!encoder.isDone()) return startFailed("Recording encoder is preparing: " + encoderStatus() + "; start again when ready");
            prepared = new GpuFrameCapture(width, height, mc.getMainWindow().getHandle());
            String server = mc.getCurrentServerData() == null ? "Singleplayer" : mc.getCurrentServerData().serverIP;
            if (server == null || server.isBlank()) server = "Unknown server";
            if (server.length() > 512) server = server.substring(0, 512);
            RecordingEntry entry = store().create(server, System.currentTimeMillis(), width, height, options.fps());
            lastError = null;
            signals.clear();
            killTracker = new KillTracker();
            recordingWorld = mc.world;
            startedNanos = System.nanoTime();
            lastElapsedMillis = 0;
            captureClock = new CaptureClock(options.fps(), startedNanos);
            pendingCapture = false;
            capture = prepared;
            sessionError = null;
            stopNotified = false;
            failureNotified = false;
            session = new RecordingSession(store, entry, error -> { sessionError = error; setError(error); }, encoder, options);
            RecordingSession active = session;
            prepared.start(pair -> active.submit(pair.timestamp(), pair.clean(), pair.hud()), active::noteDroppedFrame);
            prepared = null;
            if (Client.getInstance().notificationManager != null) Client.getInstance().notificationManager.notifyRecordingStarted(entry.name());
            return true;
        } catch (IOException | RuntimeException failure) {
            if (prepared != null) prepared.close();
            capture = null;
            recordingWorld = null;
            return startFailed("Cannot start recording: " + message(failure));
        }
    }
    private boolean startFailed(String reason) {
        setError(reason);
        if (Client.getInstance().notificationManager != null) Client.getInstance().notificationManager.notifyRecordingStartFailed(reason);
        return false;
    }
    private void notifyStopped(RecordingSession current) {
        if (stopNotified || current == null) return;
        stopNotified = true;
        if (!closed && Client.getInstance().notificationManager != null) Client.getInstance().notificationManager.notifyRecordingStopped(current.original().name());
    }
    private void captureError(String reason) { sessionError = reason; setError(reason); }
    private void notifyCaptureFailure() {
        String error = sessionError;
        if (failureNotified || error == null) return;
        failureNotified = true;
        if (!closed && Client.getInstance().notificationManager != null) Client.getInstance().notificationManager.notifyRecordingStopFailed(error);
    }

    /** Returns immediately; isBusy stays true until the bounded writer has drained and committed. */
    public synchronized void stop() {
        RecordingSession current = session;
        if (current != null && current.isAccepting()) {
            lastElapsedMillis = elapsedMillis();
            current.requestStop(lastElapsedMillis);
            notifyStopped(current);
            notifyCaptureFailure();
        }
        closeCapture();
        signals.clear();
        recordingWorld = null;
    }
    private void closeCapture() {
        GpuFrameCapture previous = capture;
        capture = null;
        pendingCapture = false;
        if (previous == null) return;
        if (RenderSystem.isOnRenderThread()) previous.close();
        else RenderSystem.recordRenderCall(previous::close);
    }
    public boolean isRecording() { RecordingSession current = session; return current != null && current.isAccepting(); }
    public boolean isBusy() { RecordingSession current = session; return current != null && !current.isFinished(); }
    public long elapsedMillis() {
        return isRecording() ? Math.min(RecordingStore.MAX_DURATION_MILLIS, Math.max(0, (System.nanoTime() - startedNanos) / 1_000_000L)) : lastElapsedMillis;
    }
    public String lastError() { return lastError; }
    public long droppedFrames() { RecordingSession current = session; return current == null ? 0 : current.droppedFrames(); }
    public RecordingEntry rename(RecordingEntry entry, String name) throws IOException {
        try { return store().rename(entry, name); }
        catch (IOException | IllegalArgumentException failure) { setError(message(failure)); throw failure; }
    }
    public synchronized ExportJob export(RecordingEntry entry, ClipTimeline timeline, ExportOptions options) {
        try {
            if (deletingLibrary) throw new IOException("Wait for recording deletion to finish before exporting");
            store();
            if (closed) throw new IOException("Recorder is shutting down");
            lastError = null;
            return exports.export(entry, timeline, options);
        } catch (IOException | IllegalArgumentException failure) {
            setError(message(failure));
            ExportJob job = new ExportJob(0);
            job.failed(failure);
            return job;
        }
    }
    public boolean canDeleteRecordings() {
        return !closed && !deletingLibrary && !isBusy() && (exports == null || !exports.isBusy());
    }
    public void delete(RecordingEntry entry) throws IOException {
        RecordingStore current;
        synchronized(this){
            if (!canDeleteRecordings()) throw new IOException("Stop recording and wait for exports before deleting a recording");
            current=store();deletingLibrary=true;
        }
        try{current.delete(entry);}finally{deletingLibrary=false;}
    }
    /** Called by preview workers when their UI closes or returns to the library. */
    public void closePreviewReader() {RecordingStore current=store;if(current!=null)current.closeReaders();}

    /** Safe on a preview worker. Decodes just one bounded frame; never touches OpenGL. */
    public BufferedImage readFrame(RecordingEntry entry, long timeMs, boolean includeHud) throws IOException {
        return store().readFrame(entry, timeMs, includeHud);
    }
    /** Preview-only decode; source footage is never enlarged beyond its captured resolution. */
    public BufferedImage readPreviewFrame(RecordingEntry entry, long timeMs, boolean includeHud, int maxWidth, int maxHeight) throws IOException {
        return store().readPreviewFrame(entry, timeMs, includeHud, maxWidth, maxHeight);
    }

    /** Called once at the start of every renderer frame, including unloaded/minimized frames. */
    public synchronized void beforeFrame() {
        pendingCapture = false;
        if (capture != null) capture.discardPending();
        if (!isRecording()) {
            RecordingSession current = session;
            if (current != null) { notifyStopped(current); notifyCaptureFailure(); }
            closeCapture();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.world != recordingWorld || mc.player == null) { stop(); return; }
        lastElapsedMillis = elapsedMillis();
        drainSignals(mc);
        if (elapsedMillis() >= RecordingStore.MAX_DURATION_MILLIS) {
            setError("Recording reached the one-hour capture limit");
            stop();
        }
    }

    /** World + hands + world effects, after postprocessing and before all 2D HUD/menu drawing. */
    public synchronized void captureClean() {
        if (!isRecording() || capture == null || Minecraft.getInstance().world != recordingWorld) return;
        RecordingSession current = session;
        long now = System.nanoTime();
        if (captureClock == null || !captureClock.due(now)) return;
        if (!current.hasQueueCapacity()) { current.noteDroppedFrame(); return; }
        try {
            Framebuffer source = Minecraft.getInstance().getFramebuffer();
            long timestamp = Math.min(RecordingStore.MAX_DURATION_MILLIS, Math.max(0, (now - startedNanos) / 1_000_000L));
            pendingCapture = capture.begin(timestamp, source.framebufferObject, source.framebufferTextureWidth, source.framebufferTextureHeight);
            if (!pendingCapture) current.noteDroppedFrame();
        } catch (Exception failure) {
            captureError("Framebuffer capture failed: " + message(failure));
            stop();
        }
    }

    /** Optional earlier endpoint for the recorder editor, so its own preview never records itself. */
    public void beforeCurrentScreen(Object screen) {
        if (screen == null) return;
        for (Class<?> type = screen.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().equals(RECORDING_SCREEN)) { captureHud(); return; }
        }
    }

    /** End of complete GUI composition; idempotent if the recorder app already captured the HUD. */
    public synchronized void captureHud() {
        if (!pendingCapture || capture == null) return;
        pendingCapture = false;
        if (!isRecording() || Minecraft.getInstance().world != recordingWorld) return;
        try {
            Framebuffer source = Minecraft.getInstance().getFramebuffer();
            capture.end(source.framebufferObject, source.framebufferTextureWidth, source.framebufferTextureHeight);
        } catch (Exception failure) {
            captureError("HUD/GUI capture failed: " + message(failure));
            stop();
        }
    }

    @EventTarget @LowestPriority
    public void onKeyPressed(EventKeyPress event) {
        // EventKeyPress.isPressed denotes GLFW_REPEAT in the existing keyboard bridge.
        if (event.cancelled || event.isPressed() || event.getBlockPos() != null
                || event.getKey() < 32 || event.getKey() != preferences().toggleKey()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.currentScreen != null || mc.loadingGui != null || !mc.isGameFocused()
                || Client.getInstance().guiManager != null && Client.getInstance().guiManager.getScreen() != null) return;
        event.cancelled = true;
        if (isRecording()) stop();
        else start();
    }

    @EventTarget @LowestPriority
    public void onSendPacket(EventSendPacket event) {
        if (!isRecording() || event.cancelled || !(event.packet instanceof CUseEntityPacket packet)
                || packet.getAction() != CUseEntityPacket.Action.ATTACK) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.world != recordingWorld || mc.player == null || mc.getConnection() == null
                || !mc.getConnection().getNetworkManager().isChannelOpen()) return;
        Entity target = packet.getEntityFromWorld(mc.world);
        if (!(target instanceof PlayerEntity) || target == mc.player || !target.isAlive()) return;
        signals.offer(new Signal(true, event, null, event.packet, target.getUniqueID(), target.getName().getString(),
                elapsedMillis(), recordingWorld));
    }

    @EventTarget @LowestPriority
    public void onReceivePacket(EventReceivePacket event) {
        if (!isRecording() || event.cancelled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.world != recordingWorld || mc.player == null) return;
        Entity target = null;
        if (event.packet instanceof SEntityStatusPacket status && status.getOpCode() == 3) target = status.getEntity(mc.world);
        else if (event.packet instanceof SCombatPacket combat && combat.eventType == SCombatPacket.Event.ENTITY_DIED
                && combat.entityId == mc.player.getEntityId()) target = mc.world.getEntityByID(combat.playerId);
        if (!(target instanceof PlayerEntity) || target == mc.player) return;
        signals.offer(new Signal(false, null, event, event.packet, target.getUniqueID(), target.getName().getString(),
                elapsedMillis(), recordingWorld));
    }
    private void drainSignals(Minecraft mc) {
        Signal signal;
        while ((signal = signals.poll()) != null) {
            if (signal.world != mc.world) continue;
            if (signal.send != null && signal.send.cancelled) continue;
            if (signal.receive != null && (signal.receive.cancelled || signal.receive.packet != signal.packet)) continue;
            if (signal.attack) killTracker.attack(signal.player, signal.name, signal.timeMillis);
            else {
                KillTracker.Marker marker = killTracker.confirmedDeath(signal.player, signal.timeMillis);
                if (marker != null) session.addKill(marker);
            }
        }
    }
    @EventTarget
    public void onWorldLoaded(EventLoadWorld event) { if (isRecording() && Minecraft.getInstance().world != recordingWorld) stop(); }

    /** Called by renderer close and the JVM hook. Only a short bounded queue may remain to drain. */
    public void shutdown() {
        RecordingSession current;
        ExportEngine exportEngine;
        synchronized (this) {
            if (!closed) { stop(); closed = true; }
            current = session;
            exportEngine = exports;
        }
        if (exportEngine != null) exportEngine.shutdown();
        RecordingStore library = store;
        if (library != null) library.closeReaders();
        try {
            if (current != null) current.awaitFinished(15_000);
            if (exportEngine != null) exportEngine.awaitFinished(2_000);
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
    }
    private void setError(String error) { lastError = error; }
    private static String message(Throwable failure) { return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage(); }
    private record Signal(boolean attack, EventSendPacket send, EventReceivePacket receive, Object packet,
                          UUID player, String name, long timeMillis, Object world) { }
}
