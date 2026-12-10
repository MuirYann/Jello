package com.mentalfrostbyte.jello.managers.util.profile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mentalfrostbyte.jello.managers.ProfileManager;
import com.mentalfrostbyte.jello.util.client.ClientMode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Standalone synthetic fixtures only. Runtime boundary overrides avoid Minecraft, OpenGL, and user configs. */
public final class ProfileVisualsCheck {
    private static final Set<String> VISUALS = Set.of("HUD", "ESP");
    private static int assertions;

    public static void main(String[] args) throws Exception {
        Path target = Path.of("target").toAbsolutePath().normalize();
        Files.createDirectories(target);
        Path root = Files.createTempDirectory(target, "profile-visuals-check-");
        pureMerge();
        selectiveJello(root.resolve("selective"));
        completeCompatibility(root.resolve("complete"));
        sameProfile(root.resolve("same"));
        runtimeFailure(root.resolve("runtime-failure"));
        outgoingSaveFailure(root.resolve("outgoing-failure"));
        classicImport(root.resolve("classic"));
        classicImportFailure(root.resolve("classic-failure"));
        System.out.println("PASSED: " + assertions + " profile visual-loading assertions");
        System.out.println("Isolated synthetic fixtures: " + root);
    }

    private static void pureMerge() throws Exception {
        JsonObject current = currentModules();
        JsonObject selected = selectedModules();
        // Extra duplicate must never re-apply selected visual settings after the retained snapshot.
        selected.getAsJsonArray("mods").add(module("HUD", false, 900));
        selected.addProperty("JelloScreen", "untrusted layout outside the mods tree");
        JsonObject sourceBefore = selected.deepCopy();
        JsonObject currentBefore = current.deepCopy();
        JsonObject merged = VisualConfigMerge.keepCurrentVisuals(selected, current, VISUALS);
        check(merged.size() == 1 && merged.has("mods"), "only the actual mods serialization crosses the merge boundary");
        check(named(merged, "HUD").equals(named(current, "HUD")), "GUI complete entry retained including options/sub-options and flags");
        check(named(merged, "ESP").equals(named(current, "ESP")), "RENDER entry absent from selected is restored");
        check(named(merged, "Fly").equals(named(selected, "Fly")), "ordinary module receives selected config");
        check(named(merged, "Unknown future module").equals(named(selected, "Unknown future module")), "unknown ordinary entries keep existing loader semantics");
        check(count(merged, "HUD") == 1, "duplicate selected visual entries cannot override runtime settings");
        check(selected.equals(sourceBefore) && current.equals(currentBefore), "merge does not mutate either input");
        named(merged, "HUD").getAsJsonArray("options").get(0).getAsJsonObject().addProperty("value", -1);
        named(merged, "Fly").getAsJsonArray("options").get(0).getAsJsonObject().addProperty("value", -2);
        named(merged, "HUD").getAsJsonObject("sub-options").getAsJsonArray("Compact")
                .get(0).getAsJsonObject().addProperty("value", -3);
        check(selected.equals(sourceBefore) && current.equals(currentBefore), "merged nested values share no input references");
        check(VisualConfigMerge.keepCurrentVisuals(selected, current, Set.of()).equals(ProfileStorage.copyModuleConfig(selected)), "empty protected set retains selected semantics");
        expect(IllegalArgumentException.class, () -> VisualConfigMerge.keepCurrentVisuals(selected, current, Set.of("Missing visual")));
    }

    private static void selectiveJello(Path root) throws Exception {
        ProfileStorage storage = seed(root, "Alpha");
        TestManager manager = new TestManager(storage, ClientMode.JELLO);
        manager.loadProfile("Alpha");
        Profile outgoing = manager.getCurrentConfig();
        Profile selected = manager.getConfigByName("Selected");
        JsonObject before = selected.moduleConfig.deepCopy();
        byte[] sourceFile = Files.readAllBytes(root.resolve("Config/Selected.json"));
        manager.runtime = currentModules();
        JsonObject liveBefore = manager.runtime.deepCopy();
        manager.loadConfig(selected, false);
        check(manager.getCurrentConfig() == selected && manager.selection.equals("Selected"), "Jello selection changes to the selected managed profile");
        assertSelective(manager.runtime, liveBefore, before);
        check(read(root, "Alpha").equals(liveBefore), "outgoing live snapshot persists before a selective switch");
        check(outgoing.moduleConfig.equals(liveBefore), "outgoing model updates only to its successfully saved snapshot");
        check(selected.moduleConfig.equals(before), "selective apply never rewrites source Profile.moduleConfig");
        check(Arrays.equals(sourceFile, Files.readAllBytes(root.resolve("Config/Selected.json"))), "selective apply leaves source file bytes intact");
    }

    private static void completeCompatibility(Path root) throws Exception {
        ProfileStorage storage = seed(root, "Alpha");
        TestManager manager = new TestManager(storage, ClientMode.JELLO);
        manager.loadProfile("Alpha");
        Profile selected = manager.getConfigByName("Selected");
        JsonObject before = selected.moduleConfig.deepCopy();
        manager.runtime = currentModules();
        manager.loadConfig(selected);
        check(manager.runtime.equals(before), "original loadConfig(Profile) still applies the entire config");
        check(selected.moduleConfig.equals(before), "full apply does not mutate the source profile");
        // Explicit true follows the same path when switching back to a different profile.
        Profile alpha = manager.getConfigByName("Alpha");
        manager.runtime = selectedModules();
        JsonObject target = alpha.moduleConfig.deepCopy();
        manager.loadConfig(alpha, true);
        check(manager.runtime.equals(target), "explicit true retains full-load behavior");
    }

    private static void sameProfile(Path root) throws Exception {
        ProfileStorage storage = seed(root, "Alpha");
        TestManager manager = new TestManager(storage, ClientMode.JELLO);
        manager.loadProfile("Alpha");
        manager.runtime = currentModules();
        int calls = manager.applyCalls;
        manager.loadConfig(manager.getCurrentConfig(), false);
        check(manager.applyCalls == calls, "same-profile selective call preserves existing save-only behavior");
        check(read(root, "Alpha").equals(currentModules()), "same-profile call atomically saves live state");
    }

    private static void runtimeFailure(Path root) throws Exception {
        ProfileStorage storage = seed(root, "Alpha");
        TestManager manager = new TestManager(storage, ClientMode.JELLO);
        manager.loadProfile("Alpha");
        Profile previous = manager.getCurrentConfig();
        Profile selected = manager.getConfigByName("Selected");
        JsonObject source = selected.moduleConfig.deepCopy();
        manager.runtime = currentModules();
        manager.failNextApply = true;
        expect(IllegalStateException.class, () -> manager.loadConfig(selected, false));
        check(manager.runtime.equals(currentModules()), "failed selective apply restores the complete previous runtime snapshot");
        check(manager.getCurrentConfig() == previous && manager.selection == null, "failed apply preserves active profile and selection");
        check(selected.moduleConfig.equals(source), "failed apply cannot contaminate source profile");
        check(read(root, "Alpha").equals(currentModules()), "failed apply retains outgoing atomic save");
    }

    private static void outgoingSaveFailure(Path root) throws Exception {
        AtomicBoolean fail = new AtomicBoolean();
        ProfileStorage storage = new ProfileStorage(root, ignored -> { }, (source, target, replace) -> {
            if (fail.get() && target.getFileName().toString().equals("Alpha.json")) {
                throw new IOException("injected outgoing save failure");
            }
            move(source, target, replace);
        });
        seed(storage, "Alpha");
        TestManager manager = new TestManager(storage, ClientMode.JELLO);
        manager.loadProfile("Alpha");
        Profile previous = manager.getCurrentConfig();
        JsonObject oldModel = previous.moduleConfig.deepCopy();
        byte[] oldFile = Files.readAllBytes(root.resolve("Config/Alpha.json"));
        manager.runtime = currentModules();
        int calls = manager.applyCalls;
        fail.set(true);
        expect(UncheckedIOException.class, () -> manager.loadConfig(manager.getConfigByName("Selected"), false));
        check(manager.applyCalls == calls && manager.runtime.equals(currentModules()), "outgoing save failure prevents any runtime apply");
        check(manager.getCurrentConfig() == previous && previous.moduleConfig.equals(oldModel), "outgoing save failure preserves profile ownership and model");
        check(Arrays.equals(oldFile, Files.readAllBytes(root.resolve("Config/Alpha.json"))), "outgoing atomic save failure preserves original disk bytes");
    }

    private static void classicImport(Path root) throws Exception {
        ProfileStorage storage = seed(root, "Classic");
        TestManager manager = new TestManager(storage, ClientMode.CLASSIC);
        manager.loadProfile("Selected");
        Profile classic = manager.getCurrentConfig();
        Profile selected = manager.getConfigByName("Selected");
        JsonObject source = selected.moduleConfig.deepCopy();
        byte[] bytes = Files.readAllBytes(root.resolve("Config/Selected.json"));
        manager.runtime = currentModules();
        // The owner mode is captured by loadProfile; a switch screen changing runtime mode cannot steal ownership.
        manager.mode = ClientMode.JELLO;
        manager.loadConfig(selected, false);
        check(manager.getCurrentConfig() == classic && manager.selection.equals("Classic"), "Classic keeps its active profile even if runtime mode changes");
        assertSelective(manager.runtime, currentModules(), source);
        check(classic.moduleConfig.equals(manager.runtime) && read(root, "Classic").equals(manager.runtime), "Classic atomically stores the merged import in its own file");
        check(selected.moduleConfig.equals(source) && Arrays.equals(bytes, Files.readAllBytes(root.resolve("Config/Selected.json"))), "Classic selective import leaves source model and bytes unchanged");
    }

    private static void classicImportFailure(Path root) throws Exception {
        AtomicBoolean fail = new AtomicBoolean();
        AtomicInteger writes = new AtomicInteger();
        ProfileStorage storage = new ProfileStorage(root, ignored -> { }, (source, target, replace) -> {
            if (fail.get() && target.getFileName().toString().equals("Classic.json") && writes.incrementAndGet() == 2) {
                throw new IOException("injected Classic import save failure");
            }
            move(source, target, replace);
        });
        seed(storage, "Classic");
        TestManager manager = new TestManager(storage, ClientMode.CLASSIC);
        manager.loadProfile("Classic");
        Profile classic = manager.getCurrentConfig();
        Profile selected = manager.getConfigByName("Selected");
        JsonObject source = selected.moduleConfig.deepCopy();
        byte[] sourceBytes = Files.readAllBytes(root.resolve("Config/Selected.json"));
        manager.runtime = currentModules();
        fail.set(true);
        expect(UncheckedIOException.class, () -> manager.loadConfig(selected, false));
        check(writes.get() == 2, "failure injected after outgoing save, at Classic import commit");
        check(manager.runtime.equals(currentModules()), "Classic commit failure restores all previous live modules");
        check(manager.getCurrentConfig() == classic && classic.moduleConfig.equals(currentModules()), "Classic commit failure preserves current ownership and successfully saved model");
        check(read(root, "Classic").equals(currentModules()), "failed Classic import retains complete outgoing disk snapshot");
        check(selected.moduleConfig.equals(source) && Arrays.equals(sourceBytes, Files.readAllBytes(root.resolve("Config/Selected.json"))), "failed Classic import leaves source untouched");
        check(manager.selection == null, "failed Classic import does not persist a new selection");
    }

    private static void assertSelective(JsonObject actual, JsonObject current, JsonObject selected) {
        check(named(actual, "HUD").equals(named(current, "HUD")), "selective load retains live GUI state");
        check(named(actual, "ESP").equals(named(current, "ESP")), "selective load retains live RENDER state even when absent in selected");
        check(named(actual, "Fly").equals(named(selected, "Fly")), "selective load applies selected nonvisual state");
    }

    private static ProfileStorage seed(Path root, String currentName) throws Exception {
        ProfileStorage storage = new ProfileStorage(root);
        seed(storage, currentName);
        return storage;
    }

    private static void seed(ProfileStorage storage, String currentName) throws Exception {
        storage.create(currentName, config(module("HUD", false, 1), module("ESP", false, 2), module("Fly", false, 3)));
        storage.create("Selected", selectedModules());
    }

    private static JsonObject currentModules() {
        JsonObject hud = module("HUD", true, 42);
        hud.addProperty("allowed", false);
        JsonObject sub = new JsonObject();
        JsonArray options = new JsonArray();
        JsonObject option = new JsonObject();
        option.addProperty("name", "Scale");
        option.addProperty("value", 1.25);
        options.add(option);
        sub.add("Compact", options);
        hud.add("sub-options", sub);
        return config(hud, module("ESP", true, 84), module("Fly", false, 126));
    }

    private static JsonObject selectedModules() {
        return config(module("Fly", true, 500), module("HUD", false, 600), module("Unknown future module", false, 700));
    }

    private static JsonObject module(String name, boolean enabled, int value) {
        JsonObject module = new JsonObject();
        module.addProperty("name", name);
        module.addProperty("enabled", enabled);
        module.addProperty("allowed", true);
        JsonObject option = new JsonObject();
        option.addProperty("name", "Value");
        option.addProperty("value", value);
        JsonArray options = new JsonArray();
        options.add(option);
        module.add("options", options);
        return module;
    }

    private static JsonObject config(JsonObject... modules) {
        JsonObject config = new JsonObject();
        JsonArray array = new JsonArray();
        for (JsonObject module : modules) {
            array.add(module);
        }
        config.add("mods", array);
        return config;
    }

    private static JsonObject named(JsonObject config, String name) {
        for (JsonElement entry : config.getAsJsonArray("mods")) {
            JsonObject module = entry.getAsJsonObject();
            if (module.get("name").getAsString().equals(name)) {
                return module;
            }
        }
        throw new AssertionError("Module not found: " + name);
    }

    private static int count(JsonObject config, String name) {
        int count = 0;
        for (JsonElement entry : config.getAsJsonArray("mods")) {
            if (entry.getAsJsonObject().get("name").getAsString().equals(name)) {
                count++;
            }
        }
        return count;
    }

    private static JsonObject read(Path root, String name) throws IOException {
        return JsonParser.parseString(Files.readString(root.resolve("Config/" + name + ".json")))
                .getAsJsonObject().getAsJsonObject("modConfig");
    }

    private static void move(Path source, Path target, boolean replace) throws IOException {
        if (replace) {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } else {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        }
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void expect(Class<? extends Throwable> type, Checked action) throws Exception {
        assertions++;
        try {
            action.run();
        } catch (Throwable failure) {
            if (type.isInstance(failure)) {
                return;
            }
            throw new AssertionError("Expected " + type.getSimpleName() + " but got " + failure, failure);
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private interface Checked {
        void run() throws Exception;
    }

    private static final class TestManager extends ProfileManager {
        private JsonObject runtime = ProfileStorage.emptyModuleConfig();
        private ClientMode mode;
        private boolean failNextApply;
        private int applyCalls;
        private String selection;

        private TestManager(ProfileStorage storage, ClientMode mode) {
            super(storage);
            this.mode = mode;
        }

        @Override
        protected JsonObject captureCurrentModuleConfig() {
            return this.runtime.deepCopy();
        }

        @Override
        protected Set<String> currentVisualModuleNames() {
            return VISUALS;
        }

        @Override
        protected void applyModuleConfig(JsonObject modules) {
            this.applyCalls++;
            this.runtime = modules.deepCopy();
            // Model a loader that consumes/mutates its input; production must pass an isolated copy.
            modules.getAsJsonArray("mods").add(module("Loader scratch", false, -1));
            if (this.failNextApply) {
                this.failNextApply = false;
                throw new IllegalStateException("injected runtime apply failure");
            }
        }

        @Override
        protected ClientMode runtimeMode() {
            return this.mode;
        }

        @Override
        protected void saveSelection(String name) {
            this.selection = name;
        }
    }
}
