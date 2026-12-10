package com.mentalfrostbyte.jello.managers.util.profile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mentalfrostbyte.jello.managers.ProfileManager;
import com.mentalfrostbyte.jello.util.client.ClientMode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.mentalfrostbyte.jello.managers.util.profile.ProfileStorageCheck.*;

/** Uses the manager's runtime boundary; it never initializes Client, Minecraft, or OpenGL. */
public final class ProfileManagerStorageCheck {
    public static void main(String[] args) throws Exception {
        Path output = Path.of("target").toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path root = Files.createTempDirectory(output, "profile-manager-check-");
        managerLifecycle(root.resolve("lifecycle"));
        managerFailures(root.resolve("failure"));
        classicIsolation(root.resolve("classic"));
        corruptRecovery(root.resolve("recovery"));
        System.out.println("PASSED: profile manager lifecycle, failure-ordering, deep-copy, Classic and recovery checks");
        System.out.println("Isolated fixtures: " + root);
    }

    private static void managerLifecycle(Path root) throws Exception {
        MemoryManager manager = new MemoryManager(new ProfileStorage(root), ClientMode.JELLO);
        manager.loadProfile("Default");
        Profile initial = manager.getCurrentConfig();
        check(Files.exists(root.resolve("Config/Default.json")), "initial configuration is persisted immediately");
        check(!manager.checkConfig(initial), "cannot delete final configuration");
        manager.live = modules("Live", true);
        Profile saved = manager.saveCurrentAs("Snapshot");
        check(manager.getCurrentConfig() == initial, "save-as does not automatically apply");
        check(name(saved.moduleConfig).equals("Live"), "save-as captures runtime state");
        expect(FileAlreadyExistsException.class, () -> manager.saveCurrentAs("sNaPsHoT"));
        int applications = manager.applications;
        Profile imported = manager.importConfig("Downloaded.json", document("Other name", modules("Imported", false)));
        check(imported.profileName.equals("Downloaded") && manager.applications == applications, "import is stored without application");
        expect(JsonParseException.class, () -> manager.importConfig("Bad.json", "{\"modConfig\":{\"mods\":[{\"name\":\"X\"}]}}"));
        Profile blank = new Profile("Blank", new JsonObject());
        manager.saveConfig(blank);
        check(blank.moduleConfig.getAsJsonArray("mods").isEmpty(), "legacy blank-profile create remains supported");
        manager.overwriteWithCurrent(imported);
        check(name(imported.moduleConfig).equals("Live") && manager.getCurrentConfig() == initial, "explicit overwrite preserves active identity");
        manager.renameConfig(imported, "Renamed");
        check(imported.profileName.equals("Renamed") && !Files.exists(root.resolve("Config/Downloaded.json")), "rename updates disk and object together");
        manager.loadConfig(saved);
        check(manager.getCurrentConfig() == saved, "load switches active object after outgoing save");
        check(name(readModules(root.resolve("Config/Default.json"))).equals("Live"), "outgoing configuration is saved before switch");
        check(manager.checkConfig(saved), "current configuration can be deleted when alternatives exist");
        check(!Files.exists(root.resolve("Config/Snapshot.json")), "current deletion removes owned file");
        manager.saveCurrent();
        check(!Files.exists(root.resolve("Config/Snapshot.json")), "subsequent save cannot recreate deleted current file");
        MemoryManager restored = new MemoryManager(new ProfileStorage(root), ClientMode.JELLO);
        restored.loadProfile("Snapshot");
        check(restored.getConfigByName("Snapshot") == null, "stale selected name never recreates deleted file");
        expect(UnsupportedOperationException.class, () -> manager.getAllConfigs().clear());
        Profile classic = new Profile("Classic", modules("Reserved", false));
        manager.saveConfig(classic);
        check(!manager.checkConfig(classic), "Classic is protected in Jello mode too");
        expect(IllegalArgumentException.class, () -> manager.renameConfig(classic, "Other"));
        Profile original = new Profile("Original", modules("Nested", true));
        Profile cloned = original.cloneWithName("Clone");
        cloned.moduleConfig.getAsJsonArray("mods").get(0).getAsJsonObject().addProperty("enabled", false);
        check(original.moduleConfig.getAsJsonArray("mods").get(0).getAsJsonObject().get("enabled").getAsBoolean(), "cloneWithName is a deep copy");
        Profile constructed = new Profile("Copy", original);
        constructed.moduleConfig.getAsJsonArray("mods").remove(0);
        check(!original.moduleConfig.getAsJsonArray("mods").isEmpty(), "Profile copy constructor is a deep copy");
    }

    private static void managerFailures(Path root) throws Exception {
        AtomicBoolean fail = new AtomicBoolean(false);
        ProfileStorage storage = new ProfileStorage(root, ignored -> { }, (source, target, replace) -> {
            if (fail.get()) {
                throw new IOException("injected manager storage failure");
            }
            move(source, target, replace);
        });
        MemoryManager manager = new MemoryManager(storage, ClientMode.JELLO);
        manager.loadProfile("Default");
        manager.live = modules("Before", true);
        manager.saveCurrent();
        Profile initial = manager.getCurrentConfig();
        Profile target = manager.saveCurrentAs("Target");
        String before = initial.moduleConfig.toString();
        byte[] diskBefore = Files.readAllBytes(root.resolve("Config/Default.json"));
        manager.live = modules("After", false);
        fail.set(true);
        expect(IOException.class, manager::saveCurrent);
        check(initial.moduleConfig.toString().equals(before), "failed save leaves manager model unchanged");
        check(java.util.Arrays.equals(diskBefore, Files.readAllBytes(root.resolve("Config/Default.json"))), "failed save leaves disk unchanged");
        int count = manager.getAllConfigs().size();
        expect(IOException.class, () -> manager.saveCurrentAs("NotAdded"));
        check(manager.getAllConfigs().size() == count && manager.getConfigByName("NotAdded") == null, "failed create never updates list");
        expect(IOException.class, () -> manager.importConfig("NotImported.json", document("N", modules("N", false))));
        check(manager.getAllConfigs().size() == count, "failed import never updates list");
        expect(IOException.class, () -> manager.renameConfig(target, "NotRenamed"));
        check(target.profileName.equals("Target") && Files.exists(root.resolve("Config/Target.json")), "failed rename retains old identity and file");
        int applications = manager.applications;
        expect(UncheckedIOException.class, () -> manager.loadConfig(target));
        check(manager.getCurrentConfig() == initial && manager.applications == applications, "failed outgoing save cannot apply target");
        fail.set(false);
        Path held = root.resolve("Config/Target-held.json");
        Files.move(root.resolve("Config/Target.json"), held);
        Files.createDirectory(root.resolve("Config/Target.json"));
        expect(UncheckedIOException.class, () -> manager.checkConfig(target));
        check(manager.getAllConfigs().contains(target), "failed delete leaves list membership unchanged");
        Path heldInitial = root.resolve("Config/Default-held.json");
        Files.move(root.resolve("Config/Default.json"), heldInitial);
        Files.createDirectory(root.resolve("Config/Default.json"));
        JsonObject runtimeBefore = manager.live.deepCopy();
        expect(UncheckedIOException.class, () -> manager.checkConfig(initial));
        check(manager.getCurrentConfig() == initial && manager.live.equals(runtimeBefore), "failed current delete restores runtime and active identity");
    }

    private static void classicIsolation(Path root) throws Exception {
        ProfileStorage storage = new ProfileStorage(root);
        storage.create("Source", modules("SourceModule", true));
        byte[] sourceBefore = Files.readAllBytes(root.resolve("Config/Source.json"));
        MemoryManager classic = new MemoryManager(storage, ClientMode.CLASSIC);
        classic.loadProfile("Source");
        Profile current = classic.getCurrentConfig();
        Profile source = classic.getConfigByName("Source");
        classic.loadConfig(source);
        check(classic.getCurrentConfig() == current && current.profileName.equals("Classic"), "Classic import retains Classic identity");
        check(name(current.moduleConfig).equals("SourceModule"), "Classic import applies source modules");
        check(java.util.Arrays.equals(sourceBefore, Files.readAllBytes(root.resolve("Config/Source.json"))), "Classic import never writes Jello source");
        current.moduleConfig.getAsJsonArray("mods").get(0).getAsJsonObject().addProperty("name", "Changed");
        check(name(source.moduleConfig).equals("SourceModule"), "Classic import never shares source JSON");
        check(!classic.checkConfig(current), "active Classic configuration cannot be deleted");
    }

    private static void corruptRecovery(Path root) throws Exception {
        Files.createDirectories(root.resolve("Config"));
        Files.writeString(root.resolve("Config/Default.json"), "corrupt original");
        MemoryManager manager = new MemoryManager(new ProfileStorage(root, ignored -> { }), ClientMode.JELLO);
        manager.loadProfile("Default");
        check(manager.getCurrentConfig().profileName.equals("Recovered Config"), "damaged current file uses separate recovery configuration");
        check(Files.readString(root.resolve("Config/Default.json")).equals("corrupt original"), "recovery never overwrites damaged file");
    }

    private static final class MemoryManager extends ProfileManager {
        private JsonObject live = ProfileStorage.emptyModuleConfig();
        private final ClientMode mode;
        private int applications;

        private MemoryManager(ProfileStorage storage, ClientMode mode) {
            super(storage);
            this.mode = mode;
        }

        @Override
        protected JsonObject captureCurrentModuleConfig() {
            return this.live.deepCopy();
        }

        @Override
        protected void applyModuleConfig(JsonObject config) {
            this.live = config.deepCopy();
            ++this.applications;
        }

        @Override
        protected ClientMode runtimeMode() {
            return this.mode;
        }

        @Override
        protected void saveSelection(String name) {
            // Global UI/keybind config is deliberately outside this standalone test.
        }
    }
}
