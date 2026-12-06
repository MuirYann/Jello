package com.mentalfrostbyte.jello.util.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Keeps mode-specific choices separate while reading existing installations' settings. */
public final class ClientModeConfig {
    private ClientModeConfig() {
    }

    public static boolean hasModules(ClientMode mode) {
        return mode == ClientMode.JELLO || mode == ClientMode.CLASSIC;
    }

    public static String profileName(JsonObject config, ClientMode mode) {
        if (mode == ClientMode.CLASSIC) {
            return "Classic";
        }
        String selected = string(config, "jelloProfile");
        if (selected == null) {
            selected = string(config, "profile");
            // Older Classic sessions overwrote the shared selection with their reserved profile.
            if ("Classic".equalsIgnoreCase(selected)) {
                selected = null;
            }
        }
        return selected == null ? "Default" : selected;
    }

    public static void saveProfile(JsonObject config, ClientMode mode, String name) {
        if (config != null && mode == ClientMode.JELLO) {
            config.addProperty("jelloProfile", name);
            config.addProperty("profile", name);
        }
    }

    public static JsonArray keybinds(JsonObject config, ClientMode mode) {
        if (config == null || !hasModules(mode)) {
            return null;
        }
        String key = keybindKey(mode);
        // An explicit empty array is significant: that mode has no user keybinds.
        JsonElement value = config.has(key) ? config.get(key) : config.get("keybinds");
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : null;
    }

    public static void saveKeybinds(JsonObject config, ClientMode mode, JsonArray keybinds) {
        if (config != null && hasModules(mode)) {
            // Retain the legacy array for the other mode's first migration.
            config.add(keybindKey(mode), keybinds.deepCopy());
        }
    }

    private static String keybindKey(ClientMode mode) {
        return mode == ClientMode.CLASSIC ? "classicKeybinds" : "jelloKeybinds";
    }

    private static String string(JsonObject config, String key) {
        if (config == null || !config.has(key)) {
            return null;
        }
        try {
            String value = config.get(key).getAsString();
            return value.isBlank() ? null : value;
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
