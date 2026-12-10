package com.mentalfrostbyte.jello.managers;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.command.impl.Config;
import com.mentalfrostbyte.jello.managers.util.chat.ChatChannel;
import com.mentalfrostbyte.jello.managers.util.chat.ChatService;
import com.mentalfrostbyte.jello.managers.util.command.ChatCommandArguments;
import com.mentalfrostbyte.jello.managers.util.command.CommandType;
import com.mentalfrostbyte.jello.managers.util.notifs.Notification;
import com.mentalfrostbyte.jello.managers.util.profile.ProfileStorage;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.gui.jello.Notifications;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import net.minecraft.client.Minecraft;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;

/** Production notification/settings/command checks without a game, OpenGL or user configuration. */
public final class NotificationOperationsCheck {
    private static int assertions;

    public static void main(String[] args) {
        int exit = 0;
        try {
            runChecks();
        } catch (Throwable failure) {
            failure.printStackTrace();
            exit = 1;
        } finally {
            // Minecraft's static executors outlive standalone checks.
            System.exit(exit);
        }
    }

    private static void runChecks() throws Exception {
        TestMinecraft minecraft = (TestMinecraft) unsafe().allocateInstance(TestMinecraft.class);
        minecraft.clientThread = Thread.currentThread();
        minecraft.pending = new ConcurrentLinkedQueue<>();
        set(Minecraft.class, null, "instance", minecraft);
        Module.mc = minecraft;
        Client client = Client.getInstance();
        client.clientMode = ClientMode.JELLO;
        client.config = null;
        client.moduleManager = new ModuleManager();
        TestNotifications manager = new TestNotifications();
        client.notificationManager = manager;

        int before = chatCount();
        Notifications settings = new Notifications();
        client.moduleManager.getModuleMap().put(Notifications.class, settings);
        check(chatCount() == before, "constructing notification settings is silent");
        settingsRoundTrip(settings);
        categoryGates(settings, manager);
        threadConfinement(settings, manager, minecraft);
        commandAndAutomaticSaves(settings, manager, client);
        System.out.println("NotificationOperationsCheck: " + assertions + " assertions passed");
    }

    private static void settingsRoundTrip(Notifications settings) {
        List<String> names = List.of("Download Config", "Save Config", "Delete Config", "Start Recording", "Stop Recording");
        int before = chatCount();
        for (String name : names) toggle(settings, name, false);
        JsonObject stored = settings.buildUpModuleData(new JsonObject());
        settings.resetModuleState();
        settings.initialize(stored);
        settings.initialize();
        for (String name : names) check(!settings.getBooleanValueFromSettingName(name), name + " survives profile serialization");
        check(!Notifications.areDownloadConfigToastsEnabled() && !Notifications.areSaveConfigToastsEnabled()
                && !Notifications.areDeleteConfigToastsEnabled() && !Notifications.areStartRecordingToastsEnabled()
                && !Notifications.areStopRecordingToastsEnabled(), "deserialization refreshes cached category flags");
        check(chatCount() == before, "profile reset/deserialization does not publish settings feedback");
        JsonObject legacy = stored.deepCopy();
        legacy.add("options", new JsonArray());
        settings.resetModuleState();
        settings.initialize(legacy);
        for (String name : names) check(settings.getBooleanValueFromSettingName(name), name + " defaults on in older profiles");
        check(chatCount() == before, "legacy profile initialization is silent");
    }

    private static void categoryGates(Notifications settings, TestNotifications manager) throws Exception {
        List<Category> categories = List.of(
                new Category("Download Config", () -> manager.notifyConfigDownloaded("Example"), () -> manager.notifyConfigDownloadFailed("Example", "network fixture")),
                new Category("Save Config", () -> manager.notifyConfigSaved("Example"), () -> manager.notifyConfigSaveFailed("Example", "disk fixture")),
                new Category("Delete Config", () -> manager.notifyConfigDeleted("Example"), () -> manager.notifyConfigDeleteFailed("Example", "protected fixture")),
                new Category("Start Recording", () -> manager.notifyRecordingStarted("Example"), () -> manager.notifyRecordingStartFailed("encoder fixture")),
                new Category("Stop Recording", () -> manager.notifyRecordingStopped("Example"), () -> manager.notifyRecordingStopFailed("writer fixture")));
        for (Category category : categories) {
            manager.clear();
            toggle(settings, category.name(), false);
            int before = chatCount();
            category.success().run();
            category.failure().run();
            check(queued(manager).isEmpty() && chatCount() == before, category.name() + " disables success and failure");
            toggle(settings, category.name(), true);
            category.success().run();
            check(queued(manager).size() == 1 && chatCount() == before + 1, category.name() + " succeeds through send and client chat once");
            if (category.name().equals("Stop Recording")) {
                check(queued(manager).get(0).desc.contains("Saving") && !queued(manager).get(0).desc.contains("saved"), "stop does not claim the writer has finished saving");
            }
            manager.clear();
            category.failure().run();
            check(queued(manager).size() == 1 && chatCount() == before + 2, category.name() + " failure reaches the existing notification path once");
        }
        manager.clear();
        toggle(settings, "Start Recording", false);
        manager.notifyRecordingStarted("Hidden");
        manager.notifyRecordingStopped("Visible");
        check(queued(manager).size() == 1 && queued(manager).get(0).title.equals("Stop Recording"), "recording start and stop settings are independent");
        toggle(settings, "Start Recording", true);
        manager.clear();
        settings.enabled = false;
        settings.onDisable();
        int before = chatCount();
        toggle(settings, "Show Notifications", false);
        toggle(settings, "Show Notifications", true);
        check(!Notifications.areToastsEnabled(), "changing Show Notifications cannot enable a disabled module");
        before = chatCount();
        for (Category category : categories) { category.success().run(); category.failure().run(); }
        check(queued(manager).isEmpty() && chatCount() == before, "module master switch gates every operation category");
        settings.enabled = true;
        settings.onEnable();
        toggle(settings, "Show Notifications", false);
        before = chatCount();
        manager.notifyConfigSaved("Hidden");
        check(queued(manager).isEmpty() && chatCount() == before, "Show Notifications gates operation notifications");
        toggle(settings, "Show Notifications", true);
    }

    private static void threadConfinement(Notifications settings, TestNotifications manager, TestMinecraft minecraft) throws Exception {
        manager.clear();
        int before = chatCount();
        onWorker(() -> {
            manager.notifyRecordingStarted("Deferred");
            manager.send(new Notification("Worker", "Direct background send", 4000, null));
        });
        check(queued(manager).isEmpty() && chatCount() == before && minecraft.pending.size() == 2,
                "worker API and raw send do not touch the list or chat before client execution");
        toggle(settings, "Start Recording", false);
        minecraft.flush();
        check(queued(manager).size() == 1 && queued(manager).get(0).title.equals("Worker") && chatCount() == before + 1,
                "category flags are checked on delivery and raw worker send is admitted on the client thread");
        toggle(settings, "Start Recording", true);
        manager.clear();
        before = chatCount();
        for (int producer = 0; producer < 4; producer++) {
            onWorker(() -> { for (int i = 0; i < 40; i++) manager.send(new Notification("Burst", "Queued " + i, 4000, null)); });
        }
        check(queued(manager).isEmpty(), "background burst leaves the render-owned list untouched");
        minecraft.flush();
        check(queued(manager).size() == 1 && queued(manager).get(0).field43610 == 159 && chatCount() == before + 1,
                "client dispatch preserves duplicate merging and publishes a burst only once");
        onWorker(manager::clear);
        check(queued(manager).size() == 1, "background clear is deferred");
        minecraft.flush();
        check(queued(manager).isEmpty(), "deferred clear executes on the client thread");
    }

    private static void commandAndAutomaticSaves(Notifications settings, TestNotifications notifications, Client client) throws Exception {
        check(new ChatCommandArguments("save").getCommandType() == CommandType.TEXT, "command actions are classified as text");
        check(new ChatCommandArguments("-1.5").getCommandType() == CommandType.NUMBER, "signed decimal arguments remain numeric");
        check(new ChatCommandArguments(null).getCommandType() == CommandType.TEXT, "missing arguments are not numeric");
        Path output = Path.of("target").toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path root = Files.createTempDirectory(output, "notification-config-check-");
        MemoryProfiles profiles = new MemoryProfiles(new ProfileStorage(root));
        set(ModuleManager.class, client.moduleManager, "profile", profiles);
        notifications.clear();
        int before = chatCount();
        profiles.loadProfile("Default");
        profiles.saveCurrent();
        profiles.saveAndReplaceConfigs();
        profiles.saveCurrentAs("Automatic fixture");
        profiles.loadConfig(profiles.getConfigByName("Automatic fixture"));
        check(queued(notifications).isEmpty() && chatCount() == before, "startup, automatic saves and configuration switches stay silent");
        Config command = new Config();
        List<String> fallback = new ArrayList<>();
        run(command, "save", "Explicit", fallback);
        check(Files.exists(root.resolve("Config/Explicit.json")) && queued(notifications).size() == 1
                && fallback.isEmpty() && chatCount() == before + 1, "explicit command save persists and reports once without a duplicate command echo");
        notifications.clear();
        run(command, "remove", "Explicit", fallback);
        check(!Files.exists(root.resolve("Config/Explicit.json")) && queued(notifications).get(0).title.equals("Delete Config")
                && fallback.isEmpty(), "explicit command deletion reports after disk deletion");
        notifications.clear();
        run(command, "remove", "Missing", fallback);
        check(queued(notifications).size() == 1 && queued(notifications).get(0).desc.contains("not found"), "missing command target produces a delete failure");
        notifications.clear();
        run(command, "save", "../Invalid", fallback);
        check(queued(notifications).size() == 1 && queued(notifications).get(0).title.equals("Save Config")
                && profiles.getConfigByName("../Invalid") == null, "invalid save is reported without creating a configuration");
        notifications.clear();
        toggle(settings, "Save Config", false);
        run(command, "save", "Fallback", fallback);
        check(queued(notifications).isEmpty() && fallback.size() == 1, "disabled save notifications retain one explicit command response");
        toggle(settings, "Save Config", true);
        System.out.println("Isolated configuration fixture: " + root);
    }

    private static void run(Config command, String action, String name, List<String> fallback) throws Exception {
        command.run("config", new ChatCommandArguments[]{new ChatCommandArguments(action), new ChatCommandArguments(name)}, fallback::add);
    }

    private static void toggle(Notifications settings, String name, boolean enabled) {
        ((BooleanSetting) settings.settingMap.get(name)).setCurrentValue(enabled);
    }

    @SuppressWarnings("unchecked")
    private static List<Notification> queued(NotificationManager manager) throws Exception {
        Field field = NotificationManager.class.getDeclaredField("notifications");
        field.setAccessible(true);
        return (List<Notification>) field.get(manager);
    }

    private static int chatCount() { return ChatService.getInstance().messages(ChatChannel.CLIENT, null).size(); }

    private static void onWorker(Runnable work) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> { try { work.run(); } catch (Throwable error) { failure.set(error); } }, "notification-check-worker");
        thread.start();
        thread.join();
        if (failure.get() != null) throw new AssertionError("worker failed", failure.get());
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static void set(Class<?> type, Object target, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private record Category(String name, Runnable success, Runnable failure) { }

    private static final class TestNotifications extends NotificationManager {
        @Override protected Notification createNotification(String title, String description) {
            return new Notification(title, description, Notification.DEFAULT_SHOW_TIME, null);
        }
    }

    private static final class MemoryProfiles extends ProfileManager {
        private JsonObject live = ProfileStorage.emptyModuleConfig();
        private MemoryProfiles(ProfileStorage storage) { super(storage); }
        @Override protected JsonObject captureCurrentModuleConfig() { return live.deepCopy(); }
        @Override protected void applyModuleConfig(JsonObject config) { live = config.deepCopy(); }
        @Override protected ClientMode runtimeMode() { return ClientMode.JELLO; }
        @Override protected void saveSelection(String name) { }
    }

    private static final class TestMinecraft extends Minecraft {
        private Thread clientThread;
        private Queue<Runnable> pending;
        private TestMinecraft() { super(null); }
        @Override public boolean isOnExecutionThread() { return Thread.currentThread() == clientThread; }
        @Override public void execute(Runnable task) { if (isOnExecutionThread()) task.run(); else pending.add(task); }
        private void flush() { Runnable task; while ((task = pending.poll()) != null) task.run(); }
    }
}
