package com.mentalfrostbyte.jello.managers.util.profile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.TreeSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/** Filesystem and JSON boundary; deliberately has no client, module, or rendering dependencies. */
public final class ProfileStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Object FILE_LOCK = new Object();
    private static final String EXTENSION = ".json";
    private static final String LEGACY_EXTENSION = ".profile";
    private static final String MIGRATION_MARKER = ".legacy-profiles-migrated";
    private final Path root;
    private final Path configs;
    private final Path scripts;
    private final Consumer<String> warnings;
    private final AtomicMover mover;

    public ProfileStorage(Path root) {
        this(root, System.err::println);
    }

    public ProfileStorage(Path root, Consumer<String> warnings) {
        this(root, warnings, (source, target, replace) -> {
            if (replace) {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            }
        });
    }

    // Injectable only inside this package, so failure tests do not need OS permission changes.
    ProfileStorage(Path root, Consumer<String> warnings, AtomicMover mover) {
        this.root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
        this.configs = this.root.resolve("Config");
        this.scripts = this.root.resolve("Scripts");
        this.warnings = Objects.requireNonNull(warnings, "warnings");
        this.mover = Objects.requireNonNull(mover, "mover");
    }

    public Path getConfigDirectory() {
        return this.configs;
    }

    public Path getScriptsDirectory() {
        return this.scripts;
    }

    /** Scripts is a directory reservation only. Nothing in this class reads or executes scripts. */
    public List<StoredConfig> load() throws IOException {
        synchronized (FILE_LOCK) {
            prepare();
            List<StoredConfig> loaded = new ArrayList<>();
            Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (Path file : files(this.configs, EXTENSION)) {
                String name = stem(file, EXTENSION);
                try {
                    validateName(name);
                    requireRegularFile(file);
                    StoredConfig stored = new StoredConfig(name, parseDocument(Files.readString(file, StandardCharsets.UTF_8), false));
                    if (!names.add(name)) {
                        warn(file, "case-insensitive duplicate; kept on disk and skipped");
                        continue;
                    }
                    loaded.add(stored);
                } catch (IOException | IllegalArgumentException | JsonParseException failure) {
                    warn(file, failure.getMessage());
                }
            }
            return loaded;
        }
    }

    public StoredConfig create(String name, JsonObject moduleConfig) throws IOException {
        StoredConfig config = new StoredConfig(name, moduleConfig);
        synchronized (FILE_LOCK) {
            prepare();
            if (find(name) != null) {
                throw duplicate(name);
            }
            writeAtomically(path(name), document(config), false);
            return config;
        }
    }

    /** Explicit replacement of an already-owned name; unrelated files are never rewritten. */
    public StoredConfig replace(String name, JsonObject moduleConfig) throws IOException {
        StoredConfig config = new StoredConfig(name, moduleConfig);
        synchronized (FILE_LOCK) {
            prepare();
            Path existing = find(name);
            if (existing != null) {
                requireRegularFile(existing);
            }
            writeAtomically(existing == null ? path(name) : existing, document(config), existing != null);
            return config;
        }
    }

    public StoredConfig rename(String oldName, String newName, JsonObject moduleConfig) throws IOException {
        validateName(oldName);
        StoredConfig renamed = new StoredConfig(newName, moduleConfig);
        synchronized (FILE_LOCK) {
            prepare();
            Path source = find(oldName);
            Path target = path(newName);
            Path collision = find(newName);
            if (collision != null && (source == null || !collision.equals(source))) {
                throw duplicate(newName);
            }
            if (source == null) {
                writeAtomically(target, document(renamed), false);
                return renamed;
            }
            requireRegularFile(source);
            if (source.getFileName().toString().equals(target.getFileName().toString())) {
                writeAtomically(source, document(renamed), true);
                return renamed;
            }
            // Move the source first: a crash can leave the new name, but cannot lose its contents.
            this.mover.move(source, target, false);
            try {
                writeAtomically(target, document(renamed), true);
            } catch (IOException failure) {
                try {
                    this.mover.move(target, source, false);
                } catch (IOException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                throw failure;
            }
            return renamed;
        }
    }

    public void delete(String name) throws IOException {
        validateName(name);
        synchronized (FILE_LOCK) {
            prepare();
            Path existing = find(name);
            if (existing != null) {
                requireRegularFile(existing);
                Files.delete(existing);
            }
        }
    }

    /** Includes damaged files and directories, so recovery never silently overwrites them. */
    public boolean contains(String name) throws IOException {
        validateName(name);
        synchronized (FILE_LOCK) {
            prepare();
            return find(name) != null;
        }
    }

    public StoredConfig parseImport(String fileName, String json) {
        if (fileName == null) {
            throw new IllegalArgumentException("A configuration file name is required");
        }
        String lowerName = fileName.toLowerCase(Locale.ROOT);
        String extension = lowerName.endsWith(EXTENSION) ? EXTENSION
                : lowerName.endsWith(LEGACY_EXTENSION) ? LEGACY_EXTENSION : "";
        String name = fileName.substring(0, fileName.length() - extension.length());
        validateName(name);
        return new StoredConfig(name, parseDocument(json, false));
    }

    /** The exact same validation is used on Windows and other operating systems. */
    public static String validateName(String name) {
        if (name == null || name.isBlank() || name.length() > 64 || !name.equals(name.strip())
                || name.equals(".") || name.equals("..") || name.endsWith(".")) {
            throw new IllegalArgumentException("Configuration names must contain 1-64 characters without surrounding whitespace or a trailing dot");
        }
        for (int i = 0; i < name.length(); i++) {
            char character = name.charAt(i);
            if (Character.isISOControl(character) || "<>:\"/\\|?*".indexOf(character) >= 0) {
                throw new IllegalArgumentException("Configuration name contains a Windows-reserved character");
            }
            if (Character.isSurrogate(character)) {
                if (!Character.isHighSurrogate(character) || i + 1 == name.length()
                        || !Character.isLowSurrogate(name.charAt(++i))) {
                    throw new IllegalArgumentException("Configuration name contains invalid Unicode");
                }
            }
        }
        String device = name.split("\\.", 2)[0].stripTrailing().toUpperCase(Locale.ROOT);
        if (device.equals("CON") || device.equals("PRN") || device.equals("AUX") || device.equals("NUL")
                || device.matches("(?:COM|LPT)[0-9¹²³]")) {
            throw new IllegalArgumentException("Configuration name is reserved by Windows");
        }
        return name;
    }

    public static JsonObject emptyModuleConfig() {
        JsonObject result = new JsonObject();
        result.add("mods", new JsonArray());
        return result;
    }

    /** Internal blank profiles remain supported; only the mods tree crosses the storage boundary. */
    public static JsonObject copyModuleConfig(JsonObject moduleConfig) {
        if (moduleConfig == null || moduleConfig.size() == 0) {
            return emptyModuleConfig();
        }
        return validateModules(moduleConfig);
    }

    public static JsonObject readModuleConfig(JsonObject document) {
        return validateDocument(document, false);
    }

    private static JsonObject parseDocument(String json, boolean legacyEmpty) {
        if (json == null || json.isBlank()) {
            throw new JsonParseException("Configuration JSON is empty");
        }
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.setLenient(false);
            JsonElement parsed = GSON.getAdapter(JsonElement.class).read(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT || parsed == null || !parsed.isJsonObject()) {
                throw new JsonParseException("Configuration JSON must contain exactly one object");
            }
            return validateDocument(parsed.getAsJsonObject(), legacyEmpty);
        } catch (IOException | IllegalStateException | ClassCastException failure) {
            throw new JsonParseException("Invalid configuration JSON structure", failure);
        }
    }

    private static JsonObject validateDocument(JsonObject document, boolean legacyEmpty) {
        if (document == null || !document.has("modConfig") || !document.get("modConfig").isJsonObject()) {
            throw new JsonParseException("Configuration must contain a modConfig object");
        }
        if (document.has("name") && (!document.get("name").isJsonPrimitive()
                || !document.getAsJsonPrimitive("name").isString())) {
            throw new JsonParseException("Configuration name must be a string");
        }
        JsonObject moduleConfig = document.getAsJsonObject("modConfig");
        if (legacyEmpty && moduleConfig.size() == 0) {
            return emptyModuleConfig();
        }
        return validateModules(moduleConfig);
    }

    private static JsonObject validateModules(JsonObject moduleConfig) {
        if (!moduleConfig.has("mods") || !moduleConfig.get("mods").isJsonArray()) {
            throw new JsonParseException("modConfig must contain a mods array");
        }
        for (JsonElement value : moduleConfig.getAsJsonArray("mods")) {
            if (!value.isJsonObject()) {
                throw new JsonParseException("Every mods entry must be an object");
            }
            JsonObject module = value.getAsJsonObject();
            JsonElement name = module.get("name");
            if (name == null || !name.isJsonPrimitive() || !name.getAsJsonPrimitive().isString()
                    || name.getAsString().isBlank()) {
                throw new JsonParseException("Every module must have a nonempty string name");
            }
            for (String flag : new String[]{"enabled", "allowed"}) {
                JsonElement setting = module.get(flag);
                if (setting == null || !setting.isJsonPrimitive() || (!setting.getAsJsonPrimitive().isBoolean()
                        && !(setting.getAsJsonPrimitive().isString() && (setting.getAsString().equalsIgnoreCase("true")
                        || setting.getAsString().equalsIgnoreCase("false"))))) {
                    throw new JsonParseException("Every module must have a boolean " + flag);
                }
            }
            if (module.has("options") && !module.get("options").isJsonArray()) {
                throw new JsonParseException("Module options must be an array");
            }
            if (module.has("options")) {
                validateSettingArray(module.getAsJsonArray("options"), "module options");
            }
            if (module.has("sub-options")) {
                if (!module.get("sub-options").isJsonObject()) {
                    throw new JsonParseException("Module sub-options must be an object");
                }
                for (var entry : module.getAsJsonObject("sub-options").entrySet()) {
                    if (entry.getKey().isBlank() || !entry.getValue().isJsonArray()) {
                        throw new JsonParseException("Sub-options must map module names to setting arrays");
                    }
                    validateSettingArray(entry.getValue().getAsJsonArray(), "sub-options for " + entry.getKey());
                }
            }
        }
        JsonObject result = new JsonObject();
        result.add("mods", moduleConfig.getAsJsonArray("mods").deepCopy());
        return result;
    }

    private static void validateSettingArray(JsonArray settings, String description) {
        for (JsonElement value : settings) {
            if (!value.isJsonObject()) {
                throw new JsonParseException("Every " + description + " entry must be an object");
            }
            JsonObject setting = value.getAsJsonObject();
            JsonElement name = setting.get("name");
            if (name == null || !name.isJsonPrimitive() || !name.getAsJsonPrimitive().isString()
                    || name.getAsString().isBlank()) {
                throw new JsonParseException("Every " + description + " entry must have a nonempty string name");
            }
            JsonElement settingValue = setting.get("value");
            if (settingValue == null || settingValue.isJsonNull() || settingValue.isJsonObject()) {
                throw new JsonParseException("Every " + description + " entry must have a scalar or array value");
            }
            if (setting.has("children")) {
                if (!setting.get("children").isJsonArray()) {
                    throw new JsonParseException("Setting children must be an array");
                }
                validateSettingArray(setting.getAsJsonArray("children"), "setting children");
            }
        }
    }

    private void prepare() throws IOException {
        requireDirectory(this.root);
        requireDirectory(this.configs);
        requireDirectory(this.scripts);
        migrateLegacy();
    }

    private void migrateLegacy() throws IOException {
        Path marker = this.configs.resolve(MIGRATION_MARKER);
        if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
            requireRegularFile(marker);
            return;
        }
        Path legacy = this.root.resolve("profiles");
        if (Files.exists(legacy, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(legacy, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Legacy profiles path is not a regular directory: " + legacy);
            }
            for (Path file : files(legacy, LEGACY_EXTENSION)) {
                String name = stem(file, LEGACY_EXTENSION);
                JsonObject modules;
                try {
                    validateName(name);
                    requireRegularFile(file);
                    modules = parseDocument(Files.readString(file, StandardCharsets.UTF_8), true);
                } catch (IllegalArgumentException | JsonParseException failure) {
                    warn(file, "legacy configuration kept without migration: " + failure.getMessage());
                    continue;
                }
                if (find(name) != null) {
                    warn(file, "legacy name already exists in Config; original kept without replacement");
                    continue;
                }
                writeAtomically(path(name), document(new StoredConfig(name, modules)), false);
            }
        }
        // An interrupted or failed migration never reaches this marker. Legacy files are never deleted.
        writeAtomically(marker, "legacy-profiles-migration-v1\n".getBytes(StandardCharsets.UTF_8), false);
    }

    private Path find(String name) throws IOException {
        Path found = null;
        for (Path file : files(this.configs, EXTENSION)) {
            if (stem(file, EXTENSION).equalsIgnoreCase(name)) {
                if (found != null) {
                    throw new IOException("Ambiguous case-insensitive configuration name: " + name);
                }
                found = file;
            }
        }
        return found;
    }

    private static List<Path> files(Path directory, String extension) throws IOException {
        List<Path> result = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path path : stream) {
                if (path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension)) {
                    result.add(path);
                }
            }
        }
        result.sort(Comparator.comparing((Path path) -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(path -> path.getFileName().toString()));
        return result;
    }

    private Path path(String name) {
        return this.configs.resolve(validateName(name) + EXTENSION);
    }

    private FileAlreadyExistsException duplicate(String name) {
        return new FileAlreadyExistsException(path(name).toString(), null, "A configuration with this name already exists (ignoring case)");
    }

    private void writeAtomically(Path target, byte[] bytes, boolean replace) throws IOException {
        Path temporary = Files.createTempFile(this.configs, ".config-", ".tmp");
        IOException failure = null;
        try {
            try (FileChannel output = FileChannel.open(temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    output.write(buffer);
                }
                output.force(true);
            }
            if (!replace && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new FileAlreadyExistsException(target.toString());
            }
            // Do not fall back to truncate/write when atomic moves are unsupported or fail.
            this.mover.move(temporary, target, replace);
        } catch (IOException writeFailure) {
            failure = writeFailure;
            throw writeFailure;
        } finally {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanupFailure) {
                if (failure != null) {
                    failure.addSuppressed(cleanupFailure);
                } else {
                    this.warnings.accept("Unable to remove configuration temporary file " + temporary + ": " + cleanupFailure.getMessage());
                }
            }
        }
    }

    private static void requireDirectory(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) {
            throw new IOException("Configuration directory must not be a symbolic link: " + path);
        }
        Files.createDirectories(path);
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Not a directory: " + path);
        }
    }

    private static void requireRegularFile(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Not a regular configuration file: " + path);
        }
    }

    private static byte[] document(StoredConfig config) {
        JsonObject document = new JsonObject();
        document.addProperty("name", config.name);
        document.add("modConfig", config.getModuleConfig());
        return GSON.toJson(document).getBytes(StandardCharsets.UTF_8);
    }

    private static String stem(Path file, String extension) {
        String name = file.getFileName().toString();
        return name.substring(0, name.length() - extension.length());
    }

    private void warn(Path file, String message) {
        this.warnings.accept("Unable to load configuration " + file + ": " + message);
    }

    @FunctionalInterface
    interface AtomicMover {
        void move(Path source, Path target, boolean replace) throws IOException;
    }

    public static final class StoredConfig {
        private final String name;
        private final JsonObject moduleConfig;

        public StoredConfig(String name, JsonObject moduleConfig) {
            this.name = validateName(name);
            this.moduleConfig = copyModuleConfig(moduleConfig);
        }

        public String getName() {
            return this.name;
        }

        public JsonObject getModuleConfig() {
            return this.moduleConfig.deepCopy();
        }
    }
}
