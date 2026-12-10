package com.mentalfrostbyte.jello.managers;

import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.managers.util.profile.Profile;
import com.mentalfrostbyte.jello.managers.util.profile.ProfileStorage;
import com.mentalfrostbyte.jello.managers.util.profile.VisualConfigMerge;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.data.ModuleSettingInitializr;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.client.ClientModeConfig;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ProfileManager {
    private final List<Profile> savedConfigs = new ArrayList<>();
    private final Map<Profile, String> storedNames = new IdentityHashMap<>();
    private Profile currentConfigs;
    private ProfileStorage storage;
    private ClientMode ownerMode;

    public ProfileManager() {
    }

    /** Allows standalone storage/manager tests to use an isolated directory. */
    public ProfileManager(ProfileStorage storage) {
        if (storage == null) {
            throw new IllegalArgumentException("storage must not be null");
        }
        this.storage = storage;
    }

    public static String validateConfigName(String name) {
        return ProfileStorage.validateName(name);
    }

    public File getConfigDirectory() {
        return storage().getConfigDirectory().toFile();
    }

    public File getScriptsDirectory() {
        return storage().getScriptsDirectory().toFile();
    }

    /** Saves a snapshot under a new name without changing the active configuration. */
    public synchronized Profile saveCurrentAs(String name) throws IOException {
        validateConfigName(name);
        ensureNameAvailable(name, null);
        return addStored(storage().create(name, captureCurrentModuleConfig()));
    }

    /** The current model is updated only after its atomic disk replacement succeeds. */
    public synchronized void saveCurrent() throws IOException {
        requireCurrent();
        overwriteWithCurrent(this.currentConfigs);
    }

    /** Explicit overwrite for command callers; never remove a target before saving its replacement. */
    public synchronized void overwriteWithCurrent(Profile target) throws IOException {
        String name = storedName(target);
        ProfileStorage.StoredConfig stored = storage().replace(name, captureCurrentModuleConfig());
        target.moduleConfig = stored.getModuleConfig();
    }

    public synchronized Profile renameConfig(Profile config, String newName) throws IOException {
        validateConfigName(newName);
        String oldName = storedName(config);
        if (oldName.equals(newName)) {
            return config;
        }
        if (isProtectedClassic(config)) {
            throw new IllegalArgumentException("The Classic configuration cannot be renamed");
        }
        ensureNameAvailable(newName, config);
        JsonObject modules = config == this.currentConfigs ? captureCurrentModuleConfig() : config.moduleConfig;
        ProfileStorage.StoredConfig renamed = storage().rename(oldName, newName, modules);
        config.profileName = renamed.getName();
        config.moduleConfig = renamed.getModuleConfig();
        this.storedNames.put(config, renamed.getName());
        if (config == this.currentConfigs) {
            saveSelection(config.profileName);
        }
        return config;
    }

    /** Imports only a validated module configuration. It never applies or silently replaces it. */
    public synchronized Profile importConfig(String fileName, String json) throws IOException {
        ProfileStorage.StoredConfig imported = storage().parseImport(fileName, json);
        ensureNameAvailable(imported.getName(), null);
        return addStored(storage().create(imported.getName(), imported.getModuleConfig()));
    }

    /** Compatibility API. New objects are create-only; tracked objects save their owned file. */
    public synchronized void saveConfig(Profile config) {
        if (config == null) {
            throw new IllegalArgumentException("A configuration is required");
        }
        validateConfigName(config.profileName);
        try {
            if (this.storedNames.containsKey(config)) {
                String name = storedName(config);
                ProfileStorage.StoredConfig stored = storage().replace(name, config.moduleConfig);
                config.moduleConfig = stored.getModuleConfig();
                return;
            }
            ensureNameAvailable(config.profileName, null);
            ProfileStorage.StoredConfig stored = storage().create(config.profileName, config.moduleConfig);
            config.moduleConfig = stored.getModuleConfig();
            this.savedConfigs.add(0, config);
            this.storedNames.put(config, stored.getName());
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to save configuration: " + config.profileName, failure);
        }
    }

    /** Older callers must not create entries that disappear on restart. */
    public void listOnly(Profile config) {
        saveConfig(config);
    }

    public void removeConfig(Profile config) {
        checkConfig(config);
    }

    /** Deletes disk first, then list membership; false means protected or not managed here. */
    public synchronized boolean checkConfig(Profile config) {
        if (!this.storedNames.containsKey(config) || this.savedConfigs.size() <= 1 || isProtectedClassic(config)) {
            return false;
        }
        String name = storedName(config);
        Profile replacement = null;
        JsonObject previousModules = null;
        if (config == this.currentConfigs) {
            for (Profile candidate : this.savedConfigs) {
                if (candidate != config) {
                    replacement = candidate;
                    break;
                }
            }
            previousModules = ProfileStorage.copyModuleConfig(captureCurrentModuleConfig());
            try {
                applyModuleConfig(ProfileStorage.copyModuleConfig(replacement.moduleConfig));
            } catch (RuntimeException failure) {
                restoreModules(previousModules, failure);
                throw failure;
            }
        }
        try {
            storage().delete(name);
        } catch (IOException failure) {
            if (previousModules != null) {
                restoreModules(previousModules, failure);
            }
            throw new UncheckedIOException("Failed to delete configuration: " + name, failure);
        }
        this.savedConfigs.remove(config);
        this.storedNames.remove(config);
        if (replacement != null) {
            // Deliberately do not call loadConfig: it would save and recreate the deleted current file.
            this.currentConfigs = replacement;
            saveSelection(replacement.profileName);
        }
        return true;
    }

    public synchronized boolean removeConfig(String configName) {
        Profile config = getConfigByName(configName);
        return config != null && checkConfig(config);
    }

    public synchronized Profile getConfigByName(String name) {
        if (name == null) {
            return null;
        }
        for (Profile config : this.savedConfigs) {
            if (config.profileName.equalsIgnoreCase(name)) {
                return config;
            }
        }
        return null;
    }

    public synchronized void loadProfile(String name) throws IOException {
        if (this.ownerMode == null) {
            this.ownerMode = runtimeMode();
        }
        List<Profile> loaded = new ArrayList<>();
        for (ProfileStorage.StoredConfig stored : storage().load()) {
            loaded.add(new Profile(stored.getName(), stored.getModuleConfig()));
        }
        String requested = this.ownerMode == ClientMode.CLASSIC ? "Classic" : name;
        try {
            validateConfigName(requested);
        } catch (IllegalArgumentException invalidSelection) {
            requested = "Default";
        }
        Profile selected = find(loaded, requested);
        if (selected == null && this.ownerMode != ClientMode.CLASSIC && !loaded.isEmpty()) {
            // A deleted selected name must not cause a new empty configuration to reappear.
            selected = loaded.get(0);
        }
        if (selected == null) {
            String available = requested;
            if (storage().contains(available)) {
                // Keep a damaged selected file intact and recover into a separate safe name.
                String recovery = this.ownerMode == ClientMode.CLASSIC ? "Classic Recovery" : "Recovered Config";
                selected = find(loaded, recovery);
                available = recovery;
                int suffix = 1;
                while (selected == null && storage().contains(available)) {
                    available = recovery + " " + suffix++;
                    selected = find(loaded, available);
                }
            }
            if (selected == null) {
                ProfileStorage.StoredConfig initial = storage().create(available, ProfileStorage.emptyModuleConfig());
                selected = new Profile(initial.getName(), initial.getModuleConfig());
                loaded.add(selected);
            }
        }
        applyModuleConfig(ProfileStorage.copyModuleConfig(selected.moduleConfig));
        this.savedConfigs.clear();
        this.savedConfigs.addAll(loaded);
        this.storedNames.clear();
        for (Profile config : loaded) {
            this.storedNames.put(config, config.profileName);
        }
        this.currentConfigs = selected;
    }

    public synchronized boolean getConfigByCaseInsensitiveName(String name) {
        return getConfigByName(name) != null;
    }

    /** Kept for lifecycle callers. Each create/rename/delete already persists its own single file. */
    public void saveAndReplaceConfigs() throws IOException {
        saveCurrent();
    }

    public synchronized Profile getCurrentConfig() {
        return this.currentConfigs;
    }

    /** Existing callers continue to apply the complete selected configuration. */
    public synchronized void loadConfig(Profile config) {
        loadConfig(config, true);
    }

    /** When visuals are excluded, retain the live GUI/RENDER modules without changing the source profile. */
    public synchronized void loadConfig(Profile config, boolean applyVisuals) {
        storedName(config);
        requireCurrent();
        if (config == this.currentConfigs) {
            try {
                saveCurrent();
                return;
            } catch (IOException failure) {
                throw new UncheckedIOException("Failed to save current configuration", failure);
            }
        }
        JsonObject selected = ProfileStorage.copyModuleConfig(config.moduleConfig);
        try {
            // Persist the outgoing runtime state before applying anything from the selected file.
            saveCurrent();
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to save current configuration before switching", failure);
        }
        JsonObject previous = ProfileStorage.copyModuleConfig(this.currentConfigs.moduleConfig);
        if (!applyVisuals) {
            selected = VisualConfigMerge.keepCurrentVisuals(selected, previous, currentVisualModuleNames());
        }
        try {
            applyModuleConfig(selected.deepCopy());
            if (isClassicMode()) {
                // Classic imports a deep copy while retaining its own profile and the source Jello file.
                ProfileStorage.StoredConfig imported = storage().replace(storedName(this.currentConfigs), selected);
                this.currentConfigs.moduleConfig = imported.getModuleConfig();
            } else {
                this.currentConfigs = config;
            }
        } catch (IOException failure) {
            restoreModules(previous, failure);
            throw new UncheckedIOException("Failed to save Classic imported configuration", failure);
        } catch (RuntimeException failure) {
            restoreModules(previous, failure);
            throw failure;
        }
        saveSelection(this.currentConfigs.profileName);
    }

    public synchronized List<Profile> getAllConfigs() {
        return Collections.unmodifiableList(new ArrayList<>(this.savedConfigs));
    }

    // Small protected runtime boundary keeps tests independent from Minecraft and OpenGL.
    protected JsonObject captureCurrentModuleConfig() {
        return Client.getInstance().moduleManager.loadCurrentConfig(new JsonObject());
    }

    /** Categories are runtime metadata, not part of the serialized mods entries. */
    protected Set<String> currentVisualModuleNames() {
        Set<String> names = new HashSet<>();
        for (Module module : Client.getInstance().moduleManager.getModuleMap().values()) {
            ModuleCategory category = module.getCategoryBasedOnMode();
            if (ModuleCategory.GUI.equals(category) || ModuleCategory.RENDER.equals(category)) {
                names.add(module.getName());
            }
        }
        return names;
    }

    protected void applyModuleConfig(JsonObject modules) {
        // GUI layouts live in Client.config and HudPositions, outside this mods-only payload.
        ModuleSettingInitializr.modOffsetMap = new HashMap<>();
        Client.getInstance().moduleManager.load(modules);
    }

    protected ClientMode runtimeMode() {
        return Client.getInstance().clientMode;
    }

    protected void saveSelection(String name) {
        ClientModeConfig.saveProfile(Client.getInstance().config, mode(), name);
        Client.getInstance().saveClientData();
    }

    private ProfileStorage storage() {
        if (this.storage == null) {
            this.storage = new ProfileStorage(Client.getInstance().file.toPath(), warning -> Client.logger.warn(warning));
        }
        return this.storage;
    }

    private Profile addStored(ProfileStorage.StoredConfig stored) {
        Profile config = new Profile(stored.getName(), stored.getModuleConfig());
        this.savedConfigs.add(0, config);
        this.storedNames.put(config, config.profileName);
        return config;
    }

    private void ensureNameAvailable(String name, Profile except) throws FileAlreadyExistsException {
        Profile existing = getConfigByName(name);
        if (existing != null && existing != except) {
            throw new FileAlreadyExistsException(name, null, "A configuration with this name already exists (ignoring case)");
        }
    }

    private String storedName(Profile config) {
        String name = this.storedNames.get(config);
        if (name == null) {
            throw new IllegalArgumentException("Configuration is not managed here");
        }
        if (!name.equals(config.profileName)) {
            throw new IllegalArgumentException("Use renameConfig to rename a configuration before saving it");
        }
        return name;
    }

    private void requireCurrent() {
        if (this.currentConfigs == null) {
            throw new IllegalStateException("No current configuration has been loaded");
        }
    }

    private boolean isProtectedClassic(Profile config) {
        return "Classic".equalsIgnoreCase(this.storedNames.get(config)) || isClassicMode() && config == this.currentConfigs;
    }

    private boolean isClassicMode() {
        return mode() == ClientMode.CLASSIC;
    }

    private ClientMode mode() {
        return this.ownerMode == null ? runtimeMode() : this.ownerMode;
    }

    private void restoreModules(JsonObject previous, Throwable failure) {
        try {
            applyModuleConfig(previous.deepCopy());
        } catch (RuntimeException restoreFailure) {
            failure.addSuppressed(restoreFailure);
        }
    }

    private static Profile find(List<Profile> configs, String name) {
        for (Profile config : configs) {
            if (config.profileName.equalsIgnoreCase(name)) {
                return config;
            }
        }
        return null;
    }
}
