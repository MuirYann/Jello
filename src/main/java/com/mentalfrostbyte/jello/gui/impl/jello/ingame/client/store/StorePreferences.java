package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** Store-only preferences and explicit installation receipts; never part of module profiles. */
public final class StorePreferences {
    private final Path file;
    private boolean applyVisuals = true;
    private final Map<String, String> installations = new LinkedHashMap<>();

    public StorePreferences(Path file) { this.file = file; }
    public boolean applyVisuals() { return applyVisuals; }
    public Map<String, String> installations() { return Map.copyOf(installations); }

    public void load() throws IOException {
        if (!Files.isRegularFile(file)) { applyVisuals = true; installations.clear(); return; }
        if (Files.size(file) > 256 * 1024) throw new IOException("Store preferences are too large.");
        try {
            boolean loadedVisuals = true;
            Map<String, String> loadedInstallations = new LinkedHashMap<>();
            JsonObject value = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            if (value.has("applyVisuals") && value.get("applyVisuals").isJsonPrimitive()
                    && value.getAsJsonPrimitive("applyVisuals").isBoolean()) loadedVisuals = value.get("applyVisuals").getAsBoolean();
            if (value.has("installations") && value.get("installations").isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : value.getAsJsonObject("installations").entrySet()) {
                    if (entry.getKey().startsWith("Config/") && entry.getKey().length() <= 160
                            && entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isString()
                            && entry.getValue().getAsString().length() <= 64) {
                        loadedInstallations.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            }
            applyVisuals = loadedVisuals;
            installations.clear(); installations.putAll(loadedInstallations);
        } catch (RuntimeException invalid) { throw new IOException("Store preferences could not be read.", invalid); }
    }

    public void setApplyVisuals(boolean enabled) throws IOException {
        boolean previous = applyVisuals; applyVisuals = enabled;
        try { save(); } catch (IOException e) { applyVisuals = previous; throw e; }
    }

    public void recordInstallation(String sourcePath, String localName) throws IOException {
        String previous = installations.put(sourcePath, localName);
        try { save(); } catch (IOException e) {
            if (previous == null) installations.remove(sourcePath); else installations.put(sourcePath, previous);
            throw e;
        }
    }

    private void save() throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        JsonObject value = new JsonObject(); value.addProperty("version", 1); value.addProperty("applyVisuals", applyVisuals);
        JsonObject receipts = new JsonObject(); installations.forEach(receipts::addProperty); value.add("installations", receipts);
        Path temp = Files.createTempFile(file.toAbsolutePath().getParent(), "store-preferences-", ".tmp");
        try {
            Files.writeString(temp, value.toString(), StandardCharsets.UTF_8);
            try { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }
}
