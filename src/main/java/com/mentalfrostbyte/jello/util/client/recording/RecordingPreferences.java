package com.mentalfrostbyte.jello.util.client.recording;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Properties;

/** Game-independent, immutable recording settings. An empty directory selects the application default. */
public record RecordingPreferences(CaptureOptions capture, int toggleKey, String saveDirectory) {
    public static final int UNBOUND_KEY = -1;
    // Keyboard key symbols, kept as numbers so the settings model does not depend on GLFW.
    public static final int MIN_TOGGLE_KEY = 32;
    public static final int MAX_TOGGLE_KEY = 348;
    public static final RecordingPreferences DEFAULT = new RecordingPreferences(CaptureOptions.DEFAULT, UNBOUND_KEY, "");

    public RecordingPreferences {
        Objects.requireNonNull(capture, "capture");
        Objects.requireNonNull(saveDirectory, "saveDirectory");
        if (!validToggleKey(toggleKey)) throw new IllegalArgumentException("Recording shortcut must be unbound (-1) or a keyboard key from 32 through 348");
        directoryPath(saveDirectory);
    }

    /** Missing, unreadable and individually damaged values use defaults without discarding other fields. */
    public static RecordingPreferences load(Path file) {
        Objects.requireNonNull(file, "file");
        Properties properties;
        try {
            // Replacement decoding salvages independent fields even if one UTF-8 value is damaged.
            properties = readProperties(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        } catch (IOException | SecurityException failure) { return DEFAULT; }
        CaptureOptions defaults = CaptureOptions.DEFAULT;
        CaptureOptions capture = new CaptureOptions(
                integer(properties, "width", defaults.width(), 16, CaptureOptions.MAX_WIDTH),
                integer(properties, "height", defaults.height(), 16, CaptureOptions.MAX_HEIGHT),
                integer(properties, "fps", defaults.fps(), 1, CaptureOptions.MAX_FPS),
                bitrate(properties));
        int key = integer(properties, "toggleKey", UNBOUND_KEY, UNBOUND_KEY, MAX_TOGGLE_KEY);
        if (!validToggleKey(key)) key = UNBOUND_KEY;
        String directory = properties.getProperty("saveDirectory", "");
        try { directoryPath(directory); }
        catch (IllegalArgumentException failure) { directory = ""; }
        return new RecordingPreferences(capture, key, directory);
    }

    /** Publishes UTF-8 properties through a same-directory atomic replacement. */
    public void save(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        Path absolute = file.toAbsolutePath().normalize();
        Path parent = absolute.getParent();
        if (parent == null) throw new IOException("Choose a recording preferences file");
        Files.createDirectories(parent);
        Properties properties = new Properties();
        properties.setProperty("width", Integer.toString(capture.width()));
        properties.setProperty("height", Integer.toString(capture.height()));
        properties.setProperty("fps", Integer.toString(capture.fps()));
        properties.setProperty("bitrateKbps", Integer.toString(capture.bitrateKbps()));
        properties.setProperty("toggleKey", Integer.toString(toggleKey));
        properties.setProperty("saveDirectory", saveDirectory);
        AtomicFiles.write(absolute, out -> {
            OutputStreamWriter writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            properties.store(writer, "Sigma recording preferences");
            writer.flush();
        });
    }

    /** Resolves against the process working directory, matching normal user-entered filesystem paths. */
    public Path resolveDirectory(Path defaultDirectory) {
        Objects.requireNonNull(defaultDirectory, "defaultDirectory");
        Path directory = saveDirectory.isEmpty() ? defaultDirectory : directoryPath(saveDirectory);
        return directory.toAbsolutePath().normalize();
    }

    private static boolean validToggleKey(int key) { return key == UNBOUND_KEY || key >= MIN_TOGGLE_KEY && key <= MAX_TOGGLE_KEY; }

    private static Path directoryPath(String directory) {
        if (directory.isEmpty()) return null;
        if (directory.isBlank()) throw new IllegalArgumentException("Choose a directory or leave it empty for the default");
        for (int index = 0; index < directory.length(); index++) {
            char value = directory.charAt(index);
            if (Character.isISOControl(value) || value == '\uFFFD') throw new IllegalArgumentException("Recording directory contains invalid characters");
            if (Character.isHighSurrogate(value)) {
                if (++index >= directory.length() || !Character.isLowSurrogate(directory.charAt(index))) {
                    throw new IllegalArgumentException("Recording directory contains invalid Unicode");
                }
            } else if (Character.isLowSurrogate(value)) throw new IllegalArgumentException("Recording directory contains invalid Unicode");
        }
        return Path.of(directory);
    }

    private static int bitrate(Properties properties) {
        // Presence, including a malformed new value, takes precedence over the obsolete unit.
        if (properties.containsKey("bitrateKbps")) {
            return integer(properties, "bitrateKbps", 0, 0, CaptureOptions.MAX_BITRATE_KBPS);
        }
        return integer(properties, "bitrateMbps", 0, 0, 200) * 1000;
    }

    private static int integer(Properties properties, String name, int fallback, int minimum, int maximum) {
        String value = properties.getProperty(name);
        if (value == null) return fallback;
        try {
            int parsed = Integer.parseInt(value.strip());
            return parsed >= minimum && parsed <= maximum ? parsed : fallback;
        } catch (NumberFormatException failure) { return fallback; }
    }

    /** Parse each logical entry separately so a broken Unicode escape cannot hide later good fields. */
    private static Properties readProperties(String text) {
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        Properties result = new Properties();
        StringBuilder entry = new StringBuilder();
        for (String line : text.split("\\r\\n|\\r|\\n", -1)) {
            String leading = line.stripLeading();
            if (entry.length() == 0 && (leading.isEmpty() || leading.startsWith("#") || leading.startsWith("!"))) continue;
            entry.append(line).append('\n');
            int slashes = 0;
            for (int index = line.length() - 1; index >= 0 && line.charAt(index) == '\\'; index--) slashes++;
            if ((slashes & 1) != 0) continue;
            addEntry(result, entry.toString());
            entry.setLength(0);
        }
        if (entry.length() > 0) addEntry(result, entry.toString());
        return result;
    }

    private static void addEntry(Properties target, String text) {
        Properties entry = new Properties();
        try {
            entry.load(new StringReader(text));
            target.putAll(entry);
        } catch (IOException | IllegalArgumentException malformed) { /* Keep the other valid settings. */ }
    }
}
