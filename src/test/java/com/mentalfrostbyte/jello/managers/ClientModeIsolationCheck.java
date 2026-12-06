package com.mentalfrostbyte.jello.managers;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.impl.jello.KeyManager;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.buttons.JelloOptionsButton;
import com.mentalfrostbyte.jello.managers.util.profile.Profile;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import net.minecraft.client.Minecraft;
import sun.misc.Unsafe;

import java.lang.reflect.Field;

/** Exercises production module/keybind/save boundaries without a window, server, or user files. */
public final class ClientModeIsolationCheck {
    private static int assertions;

    public static void main(String[] args) {
        int exit = 0;
        try {
            runChecks();
        } catch (Throwable failure) {
            failure.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void runChecks() throws Exception {
        Client client = Client.getInstance();
        Module.mc = (Minecraft) unsafe().allocateInstance(Minecraft.class);
        ModuleManager manager = new ModuleManager();
        client.moduleManager = manager;
        CommonModule common = new CommonModule();
        JelloOnlyModule exclusive = new JelloOnlyModule();
        manager.getModuleMap().put(CommonModule.class, common);
        manager.getModuleMap().put(JelloOnlyModule.class, exclusive);

        client.clientMode = ClientMode.CLASSIC;
        exclusive.setState(true);
        exclusive.setEnabledBasic(true);
        exclusive.setEnabled(true);
        check(!exclusive.enabled && exclusive.enables == 0, "Classic cannot activate a Jello-only module through any setter");
        exclusive.initialize(moduleConfig("NameTags", true));
        check(!exclusive.enabled && exclusive.enables == 0, "legacy profiles cannot bypass mode availability");
        check(manager.getModulesByCategory(ModuleCategory.RENDER).size() == 1,
                "Classic category navigation omits unavailable modules");
        common.setState(true);
        check(common.isEnabled() && common.enables == 1, "shared modules still activate in Classic");
        common.setState(false);
        client.clientMode = ClientMode.JELLO;
        exclusive.setState(true);
        check(exclusive.isEnabled() && exclusive.enables == 1, "Jello-only modules still activate in Jello");
        client.clientMode = ClientMode.CLASSIC;
        exclusive.setState(false);
        check(!exclusive.enabled && exclusive.disables == 1, "unavailable modules can always be disabled and cleaned up");
        client.clientMode = ClientMode.NOADDONS;
        common.setState(true);
        check(!common.enabled, "No Addons rejects module activation");
        client.clientMode = ClientMode.INDETERMINATE;
        common.setState(true);
        check(!common.enabled, "mode selection rejects module activation");

        JsonObject config = new JsonObject();
        JsonArray legacy = new JsonArray();
        legacy.add(binding("NameTags", 78));
        legacy.add(binding("Shared", 71));
        config.add("keybinds", legacy);
        client.clientMode = ClientMode.JELLO;
        KeyManager jelloKeys = new KeyManager(ClientMode.JELLO);
        jelloKeys.method13732(config);
        check(jelloKeys.method13729(exclusive) == 78, "legacy Jello-only key resolves in Jello");
        jelloKeys.method13725(74, common);
        // This is the real selection-screen order: global mode changes before the old manager saves.
        client.clientMode = ClientMode.INDETERMINATE;
        jelloKeys.getKeybindsJSONObject(config);
        check(config.has("jelloKeybinds") && !config.has("classicKeybinds"), "key saving uses its owner, not the selection screen mode");

        manager.getModuleMap().remove(JelloOnlyModule.class);
        client.clientMode = ClientMode.CLASSIC;
        KeyManager classicKeys = new KeyManager(ClientMode.CLASSIC);
        classicKeys.method13732(config);
        check(classicKeys.method13729(common) == 71 && classicKeys.getBindedObjects(78).isEmpty(),
                "Classic migration ignores absent modules without adopting Jello's changes");
        classicKeys.method13725(70, common);
        classicKeys.getKeybindsJSONObject(config);
        manager.getModuleMap().put(JelloOnlyModule.class, exclusive);
        client.clientMode = ClientMode.JELLO;
        KeyManager restored = new KeyManager(ClientMode.JELLO);
        restored.method13732(config);
        check(restored.method13729(exclusive) == 78 && restored.method13729(common) == 74,
                "Classic saves preserve Jello-only and shared-module Jello bindings");
        classicKeys.method13725(0, common);
        classicKeys.getKeybindsJSONObject(config);
        KeyManager emptyClassic = new KeyManager(ClientMode.CLASSIC);
        emptyClassic.method13732(config);
        check(emptyClassic.method13729(common) == -1, "explicit empty mode bindings survive reload");

        MemoryProfiles profiles = new MemoryProfiles("PvP");
        set(manager, "mode", ClientMode.JELLO);
        set(manager, "profile", profiles);
        set(manager, "keyManager", restored);
        exclusive.setState(true);
        client.clientMode = ClientMode.INDETERMINATE;
        manager.method14660(config);
        check("PvP".equals(config.get("jelloProfile").getAsString()), "old manager saves its Jello profile during mode selection");
        check(enabled(profiles.current.moduleConfig, "NameTags"), "save retains raw enabled state before reset");
        profiles = new MemoryProfiles("Classic");
        set(manager, "mode", ClientMode.CLASSIC);
        set(manager, "profile", profiles);
        set(manager, "keyManager", classicKeys);
        manager.method14660(config);
        check("PvP".equals(config.get("jelloProfile").getAsString())
                && "PvP".equals(config.get("profile").getAsString()), "Classic manager cannot overwrite Jello profile selection");
        profiles.saves = 0;
        set(manager, "mode", ClientMode.NOADDONS);
        manager.method14660(config);
        check(profiles.saves == 0, "No Addons cannot overwrite module profiles");

        JelloOptionsButton pause = (JelloOptionsButton) unsafe().allocateInstance(JelloOptionsButton.class);
        client.clientMode = ClientMode.CLASSIC;
        check(pause.isPauseScreen(), "Classic pause menu preserves vanilla pause behavior");
        client.clientMode = ClientMode.JELLO;
        check(!pause.isPauseScreen(), "Jello pause menu preserves its existing behavior");
        System.out.println("PASSED: " + assertions + " client mode isolation assertions");
    }

    private static JsonObject binding(String module, int key) {
        JsonObject bound = new JsonObject();
        bound.addProperty("type", "mod");
        bound.addProperty("target", module);
        bound.addProperty("key", key);
        return bound;
    }

    private static JsonObject moduleConfig(String name, boolean enabled) {
        JsonObject config = new JsonObject();
        config.addProperty("name", name);
        config.addProperty("enabled", enabled);
        config.addProperty("allowed", true);
        config.add("options", new JsonArray());
        return config;
    }

    private static boolean enabled(JsonObject profile, String name) {
        for (var value : profile.getAsJsonArray("mods")) {
            JsonObject module = value.getAsJsonObject();
            if (name.equals(module.get("name").getAsString())) {
                return module.get("enabled").getAsBoolean();
            }
        }
        return false;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        ++assertions;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static class CommonModule extends Module {
        int enables;
        int disables;

        CommonModule() {
            super(ModuleCategory.RENDER, "Shared", "test");
        }

        @Override
        public void onEnable() {
            ++enables;
        }

        @Override
        public void onDisable() {
            ++disables;
        }
    }

    private static final class JelloOnlyModule extends CommonModule {
        JelloOnlyModule() {
            this.name = "NameTags";
            setAvailableOnClassic(false);
        }
    }

    private static final class MemoryProfiles extends ProfileManager {
        final Profile current;
        int saves;

        MemoryProfiles(String name) {
            current = new Profile(name, new JsonObject());
        }

        @Override
        public Profile getCurrentConfig() {
            return current;
        }

        @Override
        public void saveAndReplaceConfigs() {
            ++saves;
        }
    }
}
