package com.mentalfrostbyte.jello.util.client.recording;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.util.math.BlockPos;
import sun.misc.Unsafe;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Exercises recorder settings transactions and real hotkey dispatch without a game or OpenGL. */
public final class RecordingServiceSettingsCheck {
    private static int assertions;
    private static final List<RecordingService> services = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "recording-service-settings-");
        Unsafe unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        Object previousMc = field(Minecraft.class, "instance").get(null);
        Object previousClient = field(Client.class, "instance").get(null);
        try {
            Minecraft mc = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            field(Minecraft.class, "instance").set(null, mc);
            field(Minecraft.class, "isWindowFocused").setBoolean(mc, true);
            Client client = (Client) unsafe.allocateInstance(Client.class);
            client.file = root.toFile();
            field(Client.class, "instance").set(null, client);
            directories(root);
            settingsLock(root);
            shortcut(root, mc, unsafe);
            System.out.println("PASSED: " + assertions + " recording service settings assertions");
            System.out.println("Isolated fixtures: " + root);
        } finally {
            for (RecordingService service : services) service.shutdown();
            field(Client.class, "instance").set(null, previousClient);
            field(Minecraft.class, "instance").set(null, previousMc);
        }
    }

    private static void directories(Path root) throws Exception {
        Path original = root.resolve("original");
        RecordingEntry old = footage(original);
        RecordingService service = service(original);
        check(service.list().size() == 1, "original library loads real footage");
        check(service.preferences().equals(RecordingPreferences.DEFAULT), "missing preferences use defaults");
        CaptureOptions capture = new CaptureOptions(1280, 720, 120, 32000);
        service.captureOptions(capture);
        RecordingPreferences bound = new RecordingPreferences(capture, 299, "");
        service.savePreferences(bound);
        RecordingService reloaded = service(original);
        check(reloaded.preferences().equals(bound), "capture and shortcut survive a new service");
        Path custom = root.resolve("自定义 recording folder");
        RecordingEntry newer = footage(custom);
        RecordingPreferences selected = new RecordingPreferences(capture, 299, custom.toString());
        service.savePreferences(selected);
        check(service.directory().equals(custom), "custom directory is the active library");
        check(service.list().size() == 1 && service.list().get(0).id().equals(newer.id()), "switching reloads the selected library");
        check(Files.isDirectory(original.resolve(old.id())), "switching preserves original footage");
        check(service(original).directory().equals(custom), "custom directory survives restart");
        check(service.readFrame(newer, 0, true).getWidth() == 16, "preview reads the custom library");
        expect(IOException.class, () -> service.readFrame(old, 0, true));
        Path invalid = root.resolve("a-file");
        Files.writeString(invalid, "not a directory");
        expect(IOException.class, () -> service.savePreferences(new RecordingPreferences(capture, 299, invalid.toString())));
        check(service.preferences().equals(selected) && service.directory().equals(custom), "invalid directory preserves the active settings");
        check(RecordingPreferences.load(original.resolve("recording.properties")).equals(selected), "invalid directory preserves persisted settings");
        service.savePreferences(bound);
        check(service.directory().equals(original) && service.list().get(0).id().equals(old.id()), "Use default reopens the original library");
        check(Files.isDirectory(custom.resolve(newer.id())), "Use default preserves custom footage");

        // A path collision proves that a failed preferences publication cannot mutate live settings.
        Path blocked = root.resolve("blocked-preferences");
        RecordingService blockedService = service(blocked);
        Files.createDirectories(blocked.resolve("recording.properties"));
        expect(IOException.class, () -> blockedService.savePreferences(bound));
        check(blockedService.preferences().equals(RecordingPreferences.DEFAULT), "failed preferences write leaves defaults active");
    }

    private static void settingsLock(Path root) throws Exception {
        Path library = root.resolve("busy");
        RecordingService service = service(library);
        RecordingStore store = new RecordingStore(library, ignored -> { });
        RecordingEntry entry = store.create("Fixture", System.currentTimeMillis(), 16, 16, 30);
        RecordingSession session = new RecordingSession(store, entry, ignored -> { });
        field(RecordingService.class, "session").set(service, session);
        try {
            check(!service.canChangePreferences(), "recording locks capture and directory settings");
            expect(IllegalStateException.class, () -> service.savePreferences(new RecordingPreferences(CaptureOptions.DEFAULT, 299, "")));
            check(service.preferences().equals(RecordingPreferences.DEFAULT), "busy rejection preserves settings");
        } finally { session.requestStop(0); check(session.awaitFinished(5000), "fixture writer stops"); }
        ExportEngine engine = new ExportEngine(store, ignored -> { });
        field(RecordingService.class, "exports").set(service, engine);
        @SuppressWarnings("unchecked") Set<ExportJob> jobs = (Set<ExportJob>) field(ExportEngine.class, "jobs").get(engine);
        ExportJob job = new ExportJob(1);
        jobs.add(job);
        try {
            check(!service.canChangePreferences(), "queued/running export locks the library");
            expect(IllegalStateException.class, () -> service.savePreferences(new RecordingPreferences(CaptureOptions.DEFAULT, 299, "")));
        } finally { jobs.remove(job); }
        check(service.canChangePreferences(), "settings unlock after recording and export finish");
    }

    private static void shortcut(Path root, Minecraft mc, Unsafe unsafe) throws Exception {
        Path library = root.resolve("shortcut");
        RecordingService service = service(library);
        TestRecordingNotifications notifications = new TestRecordingNotifications();
        Client.getInstance().notificationManager = notifications;
        service.savePreferences(new RecordingPreferences(CaptureOptions.DEFAULT, 299, ""));
        EventKeyPress repeated = new EventKeyPress(299, true, null);
        service.onKeyPressed(repeated);
        check(!repeated.cancelled && service.lastError() == null, "key repeat never toggles recording");
        EventKeyPress mining = new EventKeyPress(299, false, new BlockPos(0, 0, 0));
        service.onKeyPressed(mining);
        check(!mining.cancelled && service.lastError() == null, "block action events never trigger a shortcut");
        mc.currentScreen = (ChatScreen) unsafe.allocateInstance(ChatScreen.class);
        EventKeyPress typing = new EventKeyPress(299, false, null);
        service.onKeyPressed(typing);
        check(!typing.cancelled && service.lastError() == null, "typing in a screen cannot start recording");
        mc.currentScreen = null;
        field(Minecraft.class, "isWindowFocused").setBoolean(mc, false);
        EventKeyPress unfocused = new EventKeyPress(299, false, null);
        service.onKeyPressed(unfocused);
        check(!unfocused.cancelled, "unfocused game ignores the shortcut");
        field(Minecraft.class, "isWindowFocused").setBoolean(mc, true);
        EventKeyPress other = new EventKeyPress(298, false, null);
        service.onKeyPressed(other);
        check(!other.cancelled && service.lastError() == null, "unrelated keys are untouched");
        EventKeyPress start = new EventKeyPress(299, false, null);
        service.onKeyPressed(start);
        check(start.cancelled && service.lastError().contains("Join a world"), "fresh bound key dispatches through production start validation");
        RecordingStore store = new RecordingStore(library, ignored -> { });
        RecordingEntry entry = store.create("Fixture", System.currentTimeMillis(), 16, 16, 30);
        RecordingSession session = new RecordingSession(store, entry, ignored -> { });
        field(RecordingService.class, "session").set(service, session);
        field(RecordingService.class, "startedNanos").setLong(service, System.nanoTime());
        EventKeyPress stop = new EventKeyPress(299, false, null);
        service.onKeyPressed(stop);
        check(stop.cancelled && !session.isAccepting(), "bound key stops an actual writer session");
        check(session.awaitFinished(5000), "hotkey stop drains and commits the writer");
        service.beforeFrame();service.beforeFrame();service.stop();
        check(notifications.stops==1&&notifications.startFailures==1,"hotkey stop and idle frames notify once per state change");
        // A completed writer can fail between beforeFrame and the next fresh shortcut press.
        field(RecordingService.class,"sessionError").set(service,"Previous writer fixture failed");
        field(RecordingService.class,"stopNotified").setBoolean(service,false);
        field(RecordingService.class,"failureNotified").setBoolean(service,false);
        service.start();
        check(notifications.stops==2&&notifications.stopFailures==1,"starting again flushes previous session stop/failure before resetting state");
        service.beforeFrame();
        check(notifications.stops==2&&notifications.stopFailures==1,"flushed previous failure cannot repeat on the next frame");
        service.savePreferences(new RecordingPreferences(CaptureOptions.DEFAULT, -1, ""));
        EventKeyPress cleared = new EventKeyPress(299, false, null);
        service.onKeyPressed(cleared);
        check(!cleared.cancelled && !service.isRecording(), "clearing the binding disables shortcut dispatch");
    }

    private static RecordingEntry footage(Path directory) throws Exception {
        RecordingStore store = new RecordingStore(directory, ignored -> { });
        RecordingEntry entry = store.create("Fixture", System.currentTimeMillis(), 16, 16, 30);
        RecordingSession writer = new RecordingSession(store, entry, ignored -> { });
        BufferedImage frame = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        writer.submit(0, frame, frame);
        writer.requestStop(34);
        check(writer.awaitFinished(5000), "synthetic footage committed");
        return store.list().get(0);
    }

    private static RecordingService service(Path path) throws Exception {
        Constructor<RecordingService> constructor = RecordingService.class.getDeclaredConstructor(Path.class);
        constructor.setAccessible(true);
        RecordingService service = constructor.newInstance(path);
        services.add(service);
        return service;
    }
    private static final class TestRecordingNotifications extends com.mentalfrostbyte.jello.managers.NotificationManager {
        int stops,startFailures,stopFailures;
        @Override public void notifyRecordingStopped(String name){stops++;}
        @Override public void notifyRecordingStartFailed(String reason){startFailures++;}
        @Override public void notifyRecordingStopFailed(String reason){stopFailures++;}
    }
    private static Field field(Class<?> type, String name) throws Exception { Field field = type.getDeclaredField(name); field.setAccessible(true); return field; }
    private interface Work { void run() throws Exception; }
    private static void expect(Class<? extends Throwable> type, Work work) throws Exception {
        try { work.run(); } catch (Throwable failure) { check(type.isInstance(failure), "expected " + type.getSimpleName() + ", got " + failure); return; }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
    private static void check(boolean condition, String message) { assertions++; if (!condition) throw new AssertionError(message); }
}
