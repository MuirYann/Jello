package com.mentalfrostbyte.jello.module.impl.combat.killaura;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.function.DoubleSupplier;

/** The selected click mode owns timing; protocol selection only affects attack/swing packets. */
public final class ClickTiming {
    public static final String DEFAULT_MODE = "Normal";
    private static final long COOLDOWN_INTERVAL_NANOS = 250_000_000L;

    private final AttackClock clock = new AttackClock();
    private String mode = DEFAULT_MODE;
    private double minCps = Double.NaN;
    private double maxCps = Double.NaN;

    public static String[] availableModes() {
        // Retain the existing names/order for profiles and integrations using mode indices.
        return new String[]{"Normal", "Hit Select", "1.9+", "1.9+ Anim", "1.8"};
    }

    public static String canonicalMode(String mode) {
        if (mode == null) return DEFAULT_MODE;
        return switch (mode) {
            case "1.8", "1.8 Click", "1.8 Clicks", "CPS" -> "1.8";
            case "Hit Select", "1.9+", "1.9+ Anim" -> mode;
            case "1.9+ With 1.8 Animations" -> "1.9+ Anim";
            default -> DEFAULT_MODE;
        };
    }

    /** Import the pre-mode Cooldown switch only when the profile has no explicit click mode. */
    public static JsonObject migrateConfig(JsonObject config) {
        JsonObject migrated = config.deepCopy();
        JsonArray options = migrated.getAsJsonArray("options");
        if (options == null) {
            options = new JsonArray();
            migrated.add("options", options);
        }
        boolean hasMode = false;
        boolean legacyCooldown = false;
        for (int i = 0; i < options.size(); i++) {
            JsonObject option = options.get(i).getAsJsonObject();
            if (!option.has("name") || !option.has("value")) continue;
            String name = option.get("name").getAsString();
            if ("Click Delay Mode".equals(name)) {
                hasMode = true;
                String value = option.get("value").isJsonNull() ? null : option.get("value").getAsString();
                option.addProperty("value", canonicalMode(value));
            } else if ("Cooldown".equals(name) && !option.get("value").isJsonNull()) {
                legacyCooldown = Boolean.parseBoolean(option.get("value").getAsString());
            }
        }
        if (!hasMode) {
            JsonObject mode = new JsonObject();
            mode.addProperty("name", "Click Delay Mode");
            mode.addProperty("value", legacyCooldown ? "1.9+" : DEFAULT_MODE);
            options.add(mode);
        }
        return migrated;
    }

    /** Also catches config loaders/reset paths that assign currentValue without notifying observers. */
    public boolean configure(String selectedMode, double minCps, double maxCps) {
        String canonical = canonicalMode(selectedMode);
        if (mode.equals(canonical) && Double.compare(this.minCps, minCps) == 0
                && Double.compare(this.maxCps, maxCps) == 0) return false;
        mode = canonical;
        this.minCps = minCps;
        this.maxCps = maxCps;
        reset();
        return true;
    }

    public boolean usesCooldown() {
        return "1.9+".equals(mode) || "1.9+ Anim".equals(mode);
    }

    public boolean usesHitSelect() {
        return "Hit Select".equals(mode);
    }

    public boolean isReady(long now, DoubleSupplier cooledAttackStrength) {
        return clock.isReady(now) && (!usesCooldown() || cooledAttackStrength.getAsDouble() >= 1.0D);
    }

    public void consume(long now, long cpsIntervalNanos) {
        clock.consume(now, usesCooldown() ? COOLDOWN_INTERVAL_NANOS : cpsIntervalNanos);
    }

    public void reset() {
        clock.reset();
    }
}
