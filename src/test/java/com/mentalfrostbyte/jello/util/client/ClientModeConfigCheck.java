package com.mentalfrostbyte.jello.util.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Standalone migration and round-trip checks; does not initialize Minecraft. */
public final class ClientModeConfigCheck {
    private static int assertions;

    public static void main(String[] args) {
        JsonObject config = new JsonObject();
        check("Default".equals(ClientModeConfig.profileName(config, ClientMode.JELLO)), "new Jello selection");
        check("Classic".equals(ClientModeConfig.profileName(config, ClientMode.CLASSIC)), "reserved Classic selection");
        config.addProperty("profile", "PvP");
        check("PvP".equals(ClientModeConfig.profileName(config, ClientMode.JELLO)), "migrate legacy Jello selection");
        ClientModeConfig.saveProfile(config, ClientMode.CLASSIC, "Classic");
        check("PvP".equals(ClientModeConfig.profileName(config, ClientMode.JELLO)), "Classic does not overwrite legacy Jello selection");
        config.addProperty("profile", "Classic");
        check("Default".equals(ClientModeConfig.profileName(config, ClientMode.JELLO)), "recover legacy Classic contamination");
        ClientModeConfig.saveProfile(config, ClientMode.JELLO, "Building");
        ClientModeConfig.saveProfile(config, ClientMode.CLASSIC, "Classic");
        ClientModeConfig.saveProfile(config, ClientMode.NOADDONS, "Default");
        check("Building".equals(ClientModeConfig.profileName(config, ClientMode.JELLO)), "Jello selection survives other modes");
        check("Building".equals(config.get("profile").getAsString()), "legacy selection remains Jello-compatible");
        config.addProperty("profile", "PvP");
        check("Building".equals(ClientModeConfig.profileName(config, ClientMode.JELLO)), "explicit Jello selection takes precedence");

        JsonArray legacy = new JsonArray();
        legacy.add(binding("NameTags", 78));
        legacy.add(binding("Fly", 71));
        config.add("keybinds", legacy);
        check(ClientModeConfig.keybinds(config, ClientMode.JELLO).equals(legacy), "Jello reads legacy bindings");
        check(ClientModeConfig.keybinds(config, ClientMode.CLASSIC).equals(legacy), "Classic reads legacy bindings");
        JsonArray classic = new JsonArray();
        classic.add(binding("Fly", 70));
        ClientModeConfig.saveKeybinds(config, ClientMode.CLASSIC, classic);
        classic.add(binding("Speed", 72));
        check(ClientModeConfig.keybinds(config, ClientMode.CLASSIC).size() == 1, "saved bindings are independent snapshots");
        check(ClientModeConfig.keybinds(config, ClientMode.JELLO).equals(legacy), "Classic save retains Jello-only legacy bindings");
        check(config.getAsJsonArray("keybinds").equals(legacy), "migration preserves original data");
        ClientModeConfig.saveKeybinds(config, ClientMode.JELLO, new JsonArray());
        check(ClientModeConfig.keybinds(config, ClientMode.JELLO).isEmpty(), "explicit unbind-all does not resurrect legacy bindings");
        check(ClientModeConfig.keybinds(config, ClientMode.CLASSIC).get(0).getAsJsonObject().get("key").getAsInt() == 70,
                "unbinding Jello leaves Classic key intact");
        JsonObject roundTrip = JsonParser.parseString(config.toString()).getAsJsonObject();
        check(ClientModeConfig.keybinds(roundTrip, ClientMode.JELLO).isEmpty(), "Jello bindings survive restart");
        check(ClientModeConfig.keybinds(roundTrip, ClientMode.CLASSIC).size() == 1, "Classic bindings survive restart");
        check("Building".equals(ClientModeConfig.profileName(roundTrip, ClientMode.JELLO)), "Jello profile survives restart");
        JsonObject before = roundTrip.deepCopy();
        ClientModeConfig.saveKeybinds(roundTrip, ClientMode.NOADDONS, legacy);
        ClientModeConfig.saveProfile(roundTrip, ClientMode.INDETERMINATE, "Wrong");
        check(before.equals(roundTrip), "inactive modes cannot save mod settings");
        check(ClientModeConfig.keybinds(roundTrip, ClientMode.NOADDONS) == null, "No Addons does not load mod bindings");
        check(ClientModeConfig.keybinds(null, ClientMode.JELLO) == null, "missing keybind config");
        config.addProperty("jelloProfile", false);
        config.add("jelloProfile", new JsonObject());
        config.addProperty("profile", "Fallback");
        check("Fallback".equals(ClientModeConfig.profileName(config, ClientMode.JELLO)), "malformed selection falls back safely");
        System.out.println("PASSED: " + assertions + " client mode config assertions");
    }

    private static JsonObject binding(String module, int key) {
        JsonObject bound = new JsonObject();
        bound.addProperty("type", "mod");
        bound.addProperty("target", module);
        bound.addProperty("key", key);
        return bound;
    }

    private static void check(boolean condition, String message) {
        ++assertions;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
