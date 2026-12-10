package com.mentalfrostbyte.jello.managers.util.profile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Pure mods-tree merge; no client, filesystem, module instances, or rendering dependencies. */
public final class VisualConfigMerge {
    private VisualConfigMerge() {
    }

    /**
     * Takes all ordinary modules from selected and complete visual entries from the current runtime snapshot.
     * Names must come from the registered modules: category is deliberately not serialized in a profile.
     * Neither input nor any nested options/sub-options are shared with the returned configuration.
     */
    public static JsonObject keepCurrentVisuals(JsonObject selected, JsonObject current, Set<String> visualNames) {
        Objects.requireNonNull(visualNames, "visualNames");
        JsonObject result = ProfileStorage.copyModuleConfig(selected);
        JsonObject snapshot = ProfileStorage.copyModuleConfig(current);
        Map<String, JsonObject> retained = new LinkedHashMap<>();
        for (JsonElement entry : snapshot.getAsJsonArray("mods")) {
            JsonObject module = entry.getAsJsonObject();
            String name = module.get("name").getAsString();
            if (visualNames.contains(name)) {
                retained.put(name, module);
            }
        }
        // A real runtime snapshot serializes every registered module. Refuse to silently reset a missing visual.
        if (!retained.keySet().containsAll(visualNames)) {
            throw new IllegalArgumentException("Current configuration is missing registered visual modules");
        }

        JsonArray merged = new JsonArray();
        for (JsonElement entry : result.getAsJsonArray("mods")) {
            JsonObject module = entry.getAsJsonObject();
            String name = module.get("name").getAsString();
            if (visualNames.contains(name)) {
                JsonObject replacement = retained.remove(name);
                if (replacement != null) {
                    merged.add(replacement);
                }
                // Discard repeated selected visual entries: a later duplicate must not override the snapshot.
            } else {
                merged.add(module);
            }
        }
        // ModuleManager.load resets all modules first; even visuals absent from selected must be initialized.
        for (JsonObject module : retained.values()) {
            merged.add(module);
        }
        result.add("mods", merged);
        return result;
    }
}
