package com.mentalfrostbyte.jello.managers.util.profile;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/** Run with only Gson on the classpath: no Minecraft, native libraries, or user files. */
public final class ProfileStorageCheck {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        Path output = Path.of("target").toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path root = Files.createTempDirectory(output, "profile-storage-check-");
        basicStorage(root.resolve("basic"));
        importValidation(root.resolve("imports"));
        legacyMigration(root.resolve("migration"));
        failedMigration(root.resolve("migration-failure"));
        atomicFailures(root.resolve("atomic"));
        System.out.println("PASSED: " + assertions + " profile storage assertions (Gson + JDK only)");
        System.out.println("Isolated fixtures: " + root);
    }

    private static void basicStorage(Path root) throws Exception {
        List<String> warnings = new ArrayList<>();
        ProfileStorage storage = new ProfileStorage(root, warnings::add);
        check(storage.load().isEmpty(), "empty storage loads");
        check(Files.isDirectory(root.resolve("Config")), "Config directory created");
        check(Files.isDirectory(root.resolve("Scripts")), "Scripts directory created");
        Files.writeString(root.resolve("Scripts/do-not-execute.js"), "throw new Error('must not execute');");
        JsonObject source = modules("First", true);
        source.addProperty("ui", "do not persist");
        source.add("keybinds", new JsonArray());
        ProfileStorage.StoredConfig stored = storage.create("Alpha", source);
        source.getAsJsonArray("mods").get(0).getAsJsonObject().addProperty("name", "mutated");
        JsonObject disk = JsonParser.parseString(Files.readString(root.resolve("Config/Alpha.json"))).getAsJsonObject();
        check(disk.size() == 2 && disk.has("name") && disk.has("modConfig"), "only profile envelope is stored");
        check(disk.getAsJsonObject("modConfig").size() == 1, "global keys are excluded from module tree");
        check(name(stored.getModuleConfig()).equals("First"), "input model is deeply copied");
        JsonObject copy = stored.getModuleConfig();
        copy.getAsJsonArray("mods").remove(0);
        check(stored.getModuleConfig().getAsJsonArray("mods").size() == 1, "returned model is deeply copied");
        expect(FileAlreadyExistsException.class, () -> storage.create("aLPHa", modules("Other", false)));
        check(storage.load().size() == 1, "case-insensitive duplicate never enters load results");
        storage.rename("Alpha", "ALPHA", modules("First", false));
        check(storage.load().get(0).getName().equals("ALPHA"), "case-only rename updates actual file name");
        check(root.resolve("Config/ALPHA.json").toFile().exists(), "renamed file exists");
        check(name(storage.load().get(0).getModuleConfig()).equals("First"), "case-only rename keeps modules");
        Files.writeString(root.resolve("Config/Broken.json"), "{broken", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("Config/notes.txt"), "keep unrelated data");
        byte[] broken = Files.readAllBytes(root.resolve("Config/Broken.json"));
        check(storage.load().size() == 1 && !warnings.isEmpty(), "corrupt file skipped with warning");
        expect(FileAlreadyExistsException.class, () -> storage.create("broken", modules("Other", false)));
        check(java.util.Arrays.equals(broken, Files.readAllBytes(root.resolve("Config/Broken.json"))), "corrupt file is preserved");
        storage.replace("alpha", modules("Updated", true));
        check(Files.readString(root.resolve("Config/notes.txt")).equals("keep unrelated data"), "single-file save preserves unrelated data");
        check(Files.exists(root.resolve("Scripts/do-not-execute.js")), "scripts remain untouched");
    }

    private static void importValidation(Path root) throws Exception {
        ProfileStorage storage = new ProfileStorage(root);
        for (String invalid : new String[]{"", "[]", "null", "{}", "{\"mods\":[]}",
                "{\"modConfig\":{}}", "{\"modConfig\":[]}", "{\"modConfig\":{\"mods\":{}}}",
                "{\"modConfig\":{\"mods\":[5]}}", "{\"modConfig\":{\"mods\":[{}]}}",
                "{\"modConfig\":{\"mods\":[{\"name\":5}]}}", "{\"modConfig\":{\"mods\":[{\"name\":\"\"}]}}",
                "{\"modConfig\":{\"mods\":[{\"name\":\"X\",\"options\":{}}]}}",
                "{\"modConfig\":{\"mods\":[{\"name\":\"X\",\"options\":[1]}]}}",
                "{\"modConfig\":{\"mods\":[{\"name\":\"X\",\"enabled\":12}]}}",
                "{\"modConfig\":{\"mods\":[{\"name\":\"X\",\"enabled\":true}]}}",
                "{\"modConfig\":{\"mods\":[{\"name\":\"X\",\"enabled\":true,\"allowed\":true,\"options\":[{\"name\":\"Y\"}]}]}}",
                "{\"modConfig\":{\"mods\":[{\"name\":\"X\",\"enabled\":true,\"allowed\":true,\"sub-options\":{\"Child\":{}}}]}}",
                "{\"modConfig\":{\"mods\":[{\"name\":\"X\",\"enabled\":true,\"allowed\":true,\"sub-options\":{\"Child\":[{\"name\":\"Y\"}]}}]}}",
                "{\"modConfig\":{\"mods\":[]}} {}", "{'modConfig':{'mods':[]}}", "{modConfig:{mods:[]}}",
                "/* comment */ {\"modConfig\":{\"mods\":[]}}", "{\"modConfig\":{\"mods\":[],}}"}) {
            expect(JsonParseException.class, () -> storage.parseImport("Invalid.json", invalid));
        }
        for (String invalid : new String[]{"", " ", ".", "..", "../escape", "x/y", "x\\y", "C:evil", "CON", "con.foo",
                "prn", "AUX", "NUL", "COM1", "LPT9", "COM¹", "trailing.", "trailing ", " leading", "bad?", "bad*",
                "bad|", "bad<", "bad>", "bad\"", "bad\n", "x".repeat(65), "\uD800"}) {
            expect(IllegalArgumentException.class, () -> ProfileStorage.validateName(invalid));
        }
        check(ProfileStorage.validateName("战斗 配置_01").equals("战斗 配置_01"), "ordinary Unicode and internal spaces are supported");
        check(ProfileStorage.validateName("a".repeat(64)).length() == 64, "64-character limit is inclusive");
        String valid = "{\"name\":\"untrusted display name\",\"keybinds\":[1],\"ui\":{},\"modConfig\":{\"mods\":[],\"keybinds\":[2]}}";
        ProfileStorage.StoredConfig imported = storage.parseImport("Downloaded.JsOn", valid);
        check(imported.getName().equals("Downloaded"), "import uses sanitized file name and strips JSON extension");
        check(imported.getModuleConfig().size() == 1, "import excludes global state");
        check(storage.parseImport("Legacy.PROFILE", valid).getName().equals("Legacy"), "legacy import extension is supported");
        expect(IllegalArgumentException.class, () -> storage.parseImport(".json", valid));
        expect(IllegalArgumentException.class, () -> storage.parseImport("../Bad.json", valid));
        check(!Files.exists(root.resolve("Config/Downloaded.json")), "validation alone performs no writes");
        JsonObject moduleTree = modules("ProductionShape", false);
        JsonObject module = moduleTree.getAsJsonArray("mods").get(0).getAsJsonObject();
        JsonObject setting = new JsonObject();
        setting.addProperty("name", "Mode");
        setting.addProperty("value", "Vanilla");
        module.getAsJsonArray("options").add(setting);
        JsonObject nested = new JsonObject();
        JsonArray nestedSettings = new JsonArray();
        nestedSettings.add(setting.deepCopy());
        nested.add("Vanilla", nestedSettings);
        module.add("sub-options", nested);
        check(storage.parseImport("Production.json", document("Production", moduleTree)).getModuleConfig().equals(moduleTree),
                "production Module and ModuleWithModuleSettings shapes round trip");
        JsonObject legacyFlags = moduleTree.deepCopy();
        legacyFlags.getAsJsonArray("mods").get(0).getAsJsonObject().addProperty("enabled", "false");
        check(storage.parseImport("LegacyFlags.profile", document("LegacyFlags", legacyFlags)) != null,
                "legacy boolean-string flags remain compatible with Module.initialize");
        for (String field : new String[]{"enabled", "allowed"}) {
            JsonObject incomplete = moduleTree.deepCopy();
            incomplete.getAsJsonArray("mods").get(0).getAsJsonObject().remove(field);
            expect(JsonParseException.class, () -> storage.parseImport("Invalid.json", document("Invalid", incomplete)));
            JsonObject wrongType = moduleTree.deepCopy();
            wrongType.getAsJsonArray("mods").get(0).getAsJsonObject().addProperty(field, "truthy");
            expect(JsonParseException.class, () -> storage.parseImport("Invalid.json", document("Invalid", wrongType)));
        }
        for (String field : new String[]{"name", "value"}) {
            JsonObject incomplete = moduleTree.deepCopy();
            incomplete.getAsJsonArray("mods").get(0).getAsJsonObject().getAsJsonArray("options").get(0).getAsJsonObject().remove(field);
            expect(JsonParseException.class, () -> storage.parseImport("Invalid.json", document("Invalid", incomplete)));
        }
    }

    private static void legacyMigration(Path root) throws Exception {
        Files.createDirectories(root.resolve("profiles"));
        String legacy = document("wrong embedded name", modules("Migrated", true));
        Files.writeString(root.resolve("profiles/Legacy.profile"), legacy);
        Files.writeString(root.resolve("profiles/Empty.PROFILE"), "{\"name\":\"Empty\",\"modConfig\":{}}");
        Files.writeString(root.resolve("profiles/Damaged.profile"), "not json");
        Files.createDirectories(root.resolve("Config"));
        Files.writeString(root.resolve("Config/Existing.json"), document("Existing", modules("Modern", false)));
        Files.writeString(root.resolve("profiles/Existing.profile"), document("Existing", modules("Old", true)));
        List<String> warnings = new ArrayList<>();
        ProfileStorage storage = new ProfileStorage(root, warnings::add);
        check(storage.load().size() == 3, "legacy and modern configurations load together");
        check(Files.readString(root.resolve("profiles/Legacy.profile")).equals(legacy), "legacy original remains byte-for-byte intact");
        check(Files.exists(root.resolve("profiles/Damaged.profile")), "damaged legacy original remains intact");
        check(Files.exists(root.resolve("Config/.legacy-profiles-migrated")), "successful migration writes marker");
        check(name(readModules(root.resolve("Config/Existing.json"))).equals("Modern"), "modern configuration wins migration collision");
        check(readModules(root.resolve("Config/Empty.json")).getAsJsonArray("mods").isEmpty(), "legacy blank profiles are normalized");
        storage.delete("Legacy");
        check(new ProfileStorage(root).load().stream().noneMatch(config -> config.getName().equals("Legacy")), "deleted migrated configuration never resurrects");
        check(Files.exists(root.resolve("profiles/Legacy.profile")), "deleting migrated configuration keeps old source");
        check(warnings.size() >= 2, "migration reports damage and collisions");
    }

    private static void failedMigration(Path root) throws Exception {
        Files.createDirectories(root.resolve("profiles"));
        Files.writeString(root.resolve("profiles/Retry.profile"), document("Retry", modules("Retry", true)));
        ProfileStorage failing = new ProfileStorage(root, ignored -> { }, (source, target, replace) -> {
            if (target.getFileName().toString().equals("Retry.json")) {
                throw new IOException("injected migration failure");
            }
            move(source, target, replace);
        });
        expect(IOException.class, failing::load);
        check(!Files.exists(root.resolve("Config/.legacy-profiles-migrated")), "failed migration cannot write completion marker");
        check(Files.exists(root.resolve("profiles/Retry.profile")), "failed migration cannot lose legacy source");
        check(new ProfileStorage(root).load().size() == 1, "a later startup retries incomplete migration");
    }

    private static void atomicFailures(Path root) throws Exception {
        ProfileStorage storage = new ProfileStorage(root);
        storage.create("Atomic", modules("Before", true));
        byte[] before = Files.readAllBytes(root.resolve("Config/Atomic.json"));
        AtomicBoolean fail = new AtomicBoolean(true);
        ProfileStorage failing = new ProfileStorage(root, ignored -> { }, (source, target, replace) -> {
            if (fail.get() && source.getFileName().toString().startsWith(".config-")) {
                throw new IOException("injected atomic move failure");
            }
            move(source, target, replace);
        });
        expect(IOException.class, () -> failing.replace("Atomic", modules("After", false)));
        check(java.util.Arrays.equals(before, Files.readAllBytes(root.resolve("Config/Atomic.json"))), "failed replacement preserves complete original bytes");
        expect(IOException.class, () -> failing.create("NeverCreated", modules("After", false)));
        check(!Files.exists(root.resolve("Config/NeverCreated.json")), "failed create leaves no target");
        expect(IOException.class, () -> failing.rename("Atomic", "Renamed", modules("After", false)));
        check(java.util.Arrays.equals(before, Files.readAllBytes(root.resolve("Config/Atomic.json"))), "failed rename rewrites roll back source bytes");
        check(!Files.exists(root.resolve("Config/Renamed.json")), "failed rename does not leave a duplicate target");
        try (Stream<Path> files = Files.list(root.resolve("Config"))) {
            check(files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")), "failed writes remove temporary files");
        }
        fail.set(false);
        failing.replace("Atomic", modules("After", false));
        check(name(readModules(root.resolve("Config/Atomic.json"))).equals("After"), "subsequent successful write commits new state");
    }

    static JsonObject modules(String name, boolean enabled) {
        JsonObject module = new JsonObject();
        module.addProperty("name", name);
        module.addProperty("enabled", enabled);
        module.addProperty("allowed", true);
        module.add("options", new JsonArray());
        JsonObject config = new JsonObject();
        JsonArray modules = new JsonArray();
        modules.add(module);
        config.add("mods", modules);
        return config;
    }

    static String document(String name, JsonObject modules) {
        JsonObject document = new JsonObject();
        document.addProperty("name", name);
        document.add("modConfig", modules);
        return document.toString();
    }

    static JsonObject readModules(Path path) throws IOException {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("modConfig");
    }

    static String name(JsonObject config) {
        return config.getAsJsonArray("mods").get(0).getAsJsonObject().get("name").getAsString();
    }

    static void move(Path source, Path target, boolean replace) throws IOException {
        if (replace) {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } else {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        }
    }

    static void expect(Class<? extends Throwable> type, Checked action) throws Exception {
        ++assertions;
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

    static void check(boolean condition, String message) {
        ++assertions;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    interface Checked {
        void run() throws Exception;
    }
}
