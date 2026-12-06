package com.mentalfrostbyte.jello.module.impl.movement;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.jello.event.impl.game.action.EventClick;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.world.EventBlockCollision;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.game.world.EventPushBlock;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveFlying;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.data.ModuleWithModuleSettings;
import com.mentalfrostbyte.jello.module.impl.movement.risefly.RiseFlightEngine;
import com.mentalfrostbyte.jello.module.impl.movement.risefly.RiseFlightMode;
import com.mentalfrostbyte.jello.module.settings.Setting;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.util.math.MathHelper;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.LinkedHashMap;
import java.util.Map;

/** Rise 6.9.5 Flight. Only this object owns event handlers; children are API descriptors. */
public class Fly extends ModuleWithModuleSettings {
    private final RiseFlightEngine flight = new RiseFlightEngine(this);

    public Fly() {
        // CakeEater and the settings GUI require this inheritance and child-query API.
        super(ModuleCategory.MOVEMENT, "Fly", "Rise 6.9.5 flight modes", "Mode", descriptors());
        registerSetting(new BooleanSetting("Disable on Teleport", "Disable when the server corrects position", false),
                new BooleanSetting("View Bobbing", "Show flight view bobbing", false),
                new BooleanSetting("Fake Damage", "Play the local hurt animation on enable", false),
                new BooleanSetting("Smooth Camera", "Use native smooth mouse camera while flying", false),
                new BooleanSetting("Visual Dragon", "Render a local dragon beneath the player", false));
        for (RiseFlightMode mode : RiseFlightMode.values()) {
            switch (mode.behavior()) {
                case VANILLA -> number(mode, "Speed", 1, .1F, 10, .1F);
                case GRIM_191181 -> {
                    number(mode, "Speed", .275F, 0, .32F, .001F);
                    number(mode, "Timer", 1, .1F, 10, .1F);
                    bool(mode, "Glide less/Fly more", true);
                }
                case MATRIX_HIGH_JUMP -> { bool(mode, "Self Damage", false); number(mode, "Height", 1, .42F, 7, .1F); }
                case MATRIX_DAMAGE -> {
                    number(mode, "Timer Speed", 30, 1, 100, .1F); number(mode, "Speed", .07F, 0, 1, .01F);
                    bool(mode, "No Speed", false); bool(mode, "Detect Damage", true); bool(mode, "Auto Disable", true);
                    number(mode, "Fly Ticks", 1000, 0, 1600, 10); bool(mode, "Self Damage", true);
                    bool(mode, "New Self Damage", false); bool(mode, "Packet", true);
                    choice(mode, "Motion Y", "None", "None", "Simple", "Multiply"); number(mode, "Motion", -.01F, -.3F, .3F, .01F);
                }
                case MINIBLOX -> number(mode, "Speed", 5, 5, 9.5F, .1F);
                case FUNCRAFT -> { number(mode, "Speed", 1.2F, .8F, 2, .05F); bool(mode, "Vanilla Kick Bypass", true); }
                case SKY_CAVE -> { number(mode, "Speed", 1.2F, .8F, 10, .05F); number(mode, "Damage Speed", 5, .8F, 10, .05F); }
                case LATEST_NCP -> choice(mode, "NCP Mode", "Normal", "Normal", "Clip");
                case VERUS -> choice(mode, "Sub-Mode", "Fast", "Fast");
                case BUFFER_ABUSE, CUBE_CRAFT -> { number(mode, "Speed", 1, .1F, 9.5F, .1F); bool(mode, "Send Flying", false); }
                case VULCAN_DEPRECATED -> number(mode, "Speed", 1, 1, 10, .1F);
                case VERUS_DAMAGE_NEW, DAMAGE_DEPRECATED -> number(mode, "Speed", 1, .1F, 9.5F, .1F);
                case VULCAN_DAMAGE -> bool(mode, "Self Damage (May Flag More) if not fly will wait for fall damage", true);
                default -> { }
            }
        }
        calledOnEnable();
    }

    private static Module[] descriptors() {
        return java.util.Arrays.stream(RiseFlightMode.values())
                .map(mode -> new Module(ModuleCategory.MOVEMENT, mode.label, "Rise " + mode.referenceClass))
                .toArray(Module[]::new);
    }
    private void number(RiseFlightMode mode, String name, float value, float min, float max, float step) {
        Setting<?> setting = new NumberSetting<>(mode.label + " " + name, "Rise " + name, value, min, max, step) {
            @Override public boolean isHidden() { return selected() != mode; }
        };
        registerSetting(setting);
    }
    private void bool(RiseFlightMode mode, String name, boolean value) {
        Setting<?> setting = new BooleanSetting(mode.label + " " + name, "Rise " + name, value) {
            @Override public boolean isHidden() { return selected() != mode; }
        };
        registerSetting(setting);
    }
    private void choice(RiseFlightMode mode, String name, String value, String... choices) {
        Setting<?> setting = new ModeSetting(mode.label + " " + name, "Rise " + name, value, choices) {
            @Override public boolean isHidden() { return selected() != mode; }
        };
        registerSetting(setting);
    }
    public RiseFlightMode selected() { return RiseFlightMode.fromLabel(modeSetting == null ? null : modeSetting.getCurrentValue()); }
    public double flightNumber(String name) { return getNumberValueBySettingName(selected().label + " " + name); }
    public boolean flightBoolean(String name) { return getBooleanValueFromSettingName(selected().label + " " + name); }
    public String flightChoice(String name) { return getStringSettingValueByName(selected().label + " " + name); }

    @Override public Object getSettingValueBySettingName(String name) {
        return super.getSettingValueBySettingName("Type".equals(name) ? "Mode" : name);
    }
    @Override public void setSetting(String name, String value) { super.setSetting("Type".equals(name) ? "Mode" : name, value); }
    @Override public void calledOnEnable() {
        // Called virtually by the superclass constructor before flight is initialized.
        if (modeSetting == null) return;
        parentModule = null;
        for (Module descriptor : moduleArray) {
            descriptor.enabled = enabled && descriptor.name.equals(selected().label);
            if (descriptor.name.equals(selected().label)) parentModule = descriptor;
        }
        if (flight != null && enabled) flight.select(selected());
    }
    @Override public Module getModWithTypeSetToName() {
        for (Module descriptor : moduleArray) if (descriptor.name.equals(selected().label)) return descriptor;
        return moduleArray[0];
    }
    @Override public boolean isEnabled2() { return isEnabled(); }
    @Override public void toggle() {
        if (enabled && flight.consumeBoundToggle()) return;
        super.toggle();
    }
    @Override public void onEnable() { calledOnEnable(); flight.enable(); }
    @Override public void onDisable() { flight.disable(); for (Module descriptor : moduleArray) descriptor.enabled = false; }
    @Override public void resetModuleState() {
        if (enabled) onDisable(); enabled = false; allowed = true;
        for (Setting<?> setting : settingMap.values()) setting.resetToDefault();
        calledOnEnable();
    }

    /** Old Type/sub-options migrate once; explicit flat values take precedence. */
    @Override public JsonObject initialize(JsonObject config) {
        if (enabled) onDisable();
        JsonObject flat = config.deepCopy();
        Map<String, JsonObject> merged = new LinkedHashMap<>();
        JsonArray original = flat.has("options") && flat.get("options").isJsonArray() ? flat.getAsJsonArray("options") : new JsonArray();
        String label = "Vanilla";
        for (JsonElement element : original) if (element.isJsonObject()) {
            JsonObject option = element.getAsJsonObject();
            if (option.has("name") && option.has("value") && ("Type".equals(option.get("name").getAsString()) || "Mode".equals(option.get("name").getAsString())))
                label = option.get("value").getAsString();
        }
        // Mode is the canonical selector even if a legacy Type appears later.
        for (JsonElement element : original) if (element.isJsonObject()) {
            JsonObject option = element.getAsJsonObject();
            if (option.has("name") && option.has("value") && "Mode".equals(option.get("name").getAsString())) label = option.get("value").getAsString();
        }
        if ("Cubecraft".equals(label)) label = "CubeCraft";
        if ("NCP".equals(label)) label = "Old NCP";
        label = RiseFlightMode.fromLabel(label).label;
        JsonElement nested = flat.get("sub-options");
        if (nested != null && nested.isJsonObject()) {
            for (Map.Entry<String, JsonElement> group : nested.getAsJsonObject().entrySet()) {
                RiseFlightMode groupMode = RiseFlightMode.findLabel(group.getKey());
                String groupLabel = groupMode != null ? groupMode.label
                        : group.getKey().equals("Cubecraft") ? "CubeCraft"
                        : group.getKey().equals("NCP") ? "Old NCP" : group.getKey();
                collect(group.getValue(), merged, groupLabel, false);
            }
        }
        collect(original, merged, label, true);
        JsonObject selector = new JsonObject(); selector.addProperty("name", "Mode"); selector.addProperty("value", label); merged.put("Mode", selector);
        JsonArray options = new JsonArray(); merged.values().forEach(options::add);
        flat.add("options", options); flat.remove("sub-options");
        // Prevent Module.initialize from enabling with unbounded profile numbers.
        boolean enableAfter = flat.has("enabled") && flat.get("enabled").getAsBoolean();
        flat.addProperty("enabled", false); if (!flat.has("allowed")) flat.addProperty("allowed", true);
        super.initialize(flat);
        for (Setting<?> setting : settingMap.values()) if (setting instanceof NumberSetting<?> number) {
            float value = number.getCurrentValue();
            number.setCurrentValue(Float.isFinite(value) ? MathHelper.clamp(value, number.getMin(), number.getMax()) : number.getDefaultValue());
        }
        enabled = enableAfter; calledOnEnable(); if (enabled && mc.world != null) onEnable();
        flat.addProperty("enabled", enableAfter); return flat;
    }
    private void collect(JsonElement entries, Map<String, JsonObject> merged, String label, boolean topLevel) {
        if (entries == null || !entries.isJsonArray()) return;
        for (JsonElement entry : entries.getAsJsonArray()) {
            if (!entry.isJsonObject()) continue;
            JsonObject option = entry.getAsJsonObject();
            if (!option.has("name") || !option.get("name").isJsonPrimitive()) continue;
            String name = normalizeLegacySettingName(option.get("name").getAsString());
            String target = topLevel && settingMap.containsKey(name) ? name : label + " " + name;
            if (!settingMap.containsKey(target)) continue;
            JsonObject copy = option.deepCopy(); copy.addProperty("name", target); merged.put(target, copy);
        }
    }
    private static String normalizeLegacySettingName(String name) {
        for (RiseFlightMode mode : RiseFlightMode.values()) {
            if (!mode.legacyLabel.equals(mode.label) && name.startsWith(mode.legacyLabel + " ")) {
                return mode.label + name.substring(mode.legacyLabel.length());
            }
        }
        return name;
    }
    @Override public JsonObject buildUpModuleData(JsonObject object) {
        JsonObject result = super.buildUpModuleData(object); result.remove("sub-options"); return result;
    }

    @EventTarget public void onUpdate(EventUpdate event) { if (isEnabled()) flight.update(); }
    @EventTarget public void onMotion(EventMotion event) { if (isEnabled()) flight.motion(event); }
    @EventTarget public void onMove(EventMove event) { if (isEnabled()) flight.move(event); }
    @EventTarget public void onStrafe(EventMoveFlying event) { if (isEnabled()) flight.strafe(event); }
    @EventTarget public void onInput(EventMoveInput event) { if (isEnabled()) flight.input(event); }
    @EventTarget public void onCollision(EventBlockCollision event) { if (isEnabled()) flight.collision(event); }
    @EventTarget public void onPush(EventPushBlock event) { if (isEnabled()) flight.push(event); }
    @EventTarget public void onSend(EventSendPacket event) { if (isEnabled()) flight.send(event); }
    @EventTarget public void onReceive(EventReceivePacket event) { if (isEnabled()) flight.receive(event); }
    @EventTarget public void onWorld(EventLoadWorld event) { flight.worldChanged(); }
    @EventTarget public void onRender(EventRender3D event) { if (isEnabled()) flight.render(); }
    @EventTarget public void onClick(EventClick event) { if (isEnabled()) flight.click(event); }
}
