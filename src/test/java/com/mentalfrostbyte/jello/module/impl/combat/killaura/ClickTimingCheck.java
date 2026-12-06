package com.mentalfrostbyte.jello.module.impl.combat.killaura;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;

import java.util.Arrays;

/** Runs the production profile migration, mode loader and click clock without a Minecraft window. */
public final class ClickTimingCheck {
    private static final long TICK = 50_000_000L;
    private static int checks;

    public static void main(String[] args) {
        configCompatibility();
        cpsIgnoresVanillaCooldown();
        modernCooldownIgnoresCps();
        settingAndProfileChangesDiscardDeadlines();
        System.out.println("ClickTimingCheck: " + checks + " assertions passed");
    }

    private static void configCompatibility() {
        check(Arrays.asList(ClickTiming.availableModes()).containsAll(
                Arrays.asList("Normal", "Hit Select", "1.9+", "1.9+ Anim", "1.8")), "retain all modes and add explicit 1.8");
        for (boolean cooldown : new boolean[]{false, true}) {
            JsonObject old = profile(null, cooldown);
            JsonObject oldSnapshot = old.deepCopy();
            JsonObject migrated = ClickTiming.migrateConfig(old);
            check(loadedMode(migrated).equals(cooldown ? "1.9+" : "Normal"), "pre-mode cooldown switch migration");
            check(old.equals(oldSnapshot), "import does not mutate source profile");
            check(ClickTiming.migrateConfig(migrated).equals(migrated), "migration is idempotent");
            check(option(migrated, "Cooldown").get("value").getAsBoolean() == cooldown, "retain legacy setting value");
            check(option(migrated, "Min CPS").get("value").getAsInt() == 8, "retain unrelated options");

            for (String mode : ClickTiming.availableModes()) {
                JsonObject explicit = profile(mode, cooldown);
                check(loadedMode(ClickTiming.migrateConfig(explicit)).equals(mode), "explicit mode wins over legacy switch: " + mode);
                // Config option order must not change precedence.
                JsonArray reversed = new JsonArray();
                JsonArray options = explicit.getAsJsonArray("options");
                for (int i = options.size() - 1; i >= 0; i--) reversed.add(options.get(i));
                explicit.add("options", reversed);
                check(loadedMode(ClickTiming.migrateConfig(explicit)).equals(mode), "explicit mode precedence is order independent");
            }
        }
        for (String alias : new String[]{"1.8 Click", "1.8 Clicks", "CPS"}) {
            check(loadedMode(ClickTiming.migrateConfig(profile(alias, true))).equals("1.8"), "legacy CPS alias: " + alias);
        }
        check(loadedMode(ClickTiming.migrateConfig(profile("1.9+ With 1.8 Animations", false))).equals("1.9+ Anim"),
                "retain legacy animation alias");
        check(loadedMode(ClickTiming.migrateConfig(profile("unknown", true))).equals("Normal"), "invalid explicit mode uses safe CPS default");
        JsonObject empty = new JsonObject();
        check(loadedMode(ClickTiming.migrateConfig(empty)).equals("Normal") && !empty.has("options"), "old profile without options starts in CPS mode");

        ModeSetting mode = modeSetting();
        mode.setCurrentValue("1.8");
        JsonObject saved = mode.buildUpSettingData(new JsonObject());
        mode.setCurrentValue("1.9+");
        mode.loadCurrentValueFromJSONObject(saved);
        check(mode.getCurrentValue().equals("1.8"), "new mode round-trips through real settings serialization");
    }

    private static void cpsIgnoresVanillaCooldown() {
        for (String mode : new String[]{"Normal", "1.8", "Hit Select"}) {
            for (boolean oldCooldown : new boolean[]{false, true}) {
                String loaded = loadedMode(ClickTiming.migrateConfig(profile(mode, oldCooldown)));
                for (int cps = 1; cps <= 20; cps++) {
                    ClickTiming timing = new ClickTiming();
                    timing.configure(loaded, cps, cps);
                    check(!timing.usesCooldown(), "CPS mode does not use cooldown: " + mode);
                    check(timing.usesHitSelect() == mode.equals("Hit Select"), "retain hit-select targeting gate");
                    ClickDelayCalculator delays = new ClickDelayCalculator(cps, cps);
                    int attacks = 0;
                    for (long now = 0; now < 120_000_000_000L; now += TICK) {
                        if (timing.isReady(now, () -> { throw new AssertionError("CPS queried vanilla cooldown"); })) {
                            timing.consume(now, delays.getClickDelayNanos());
                            delays.nextClickDelay();
                            attacks++;
                        }
                        check(!timing.isReady(now, () -> 1.0D), "one CPS click at most per tick");
                    }
                    check(Math.abs(attacks - cps * 120) <= 1, "Min/Max CPS control rate with legacy switch=" + oldCooldown
                            + ": " + mode + " / " + cps + " -> " + attacks);
                }
            }
        }
        ClickTiming random = new ClickTiming();
        random.configure("1.8", 7, 16);
        ClickDelayCalculator delays = new ClickDelayCalculator(16, 7);
        int attacks = 0;
        for (long now = 0; now < 120_000_000_000L; now += TICK) {
            if (random.isReady(now, () -> 0.0D)) {
                random.consume(now, delays.nextClickDelay());
                attacks++;
            }
        }
        check(attacks >= 7 * 120 && attacks <= 16 * 120, "ranged/reversed CPS config drives the actual clock");
    }

    private static void modernCooldownIgnoresCps() {
        for (String mode : new String[]{"1.9+", "1.9+ Anim"}) {
            for (int cps : new int[]{1, 8, 20}) {
                for (int weaponTicks : new int[]{1, 5, 10, 13, 20}) {
                    ClickTiming timing = new ClickTiming();
                    timing.configure(mode, cps, cps);
                    ClickDelayCalculator delays = new ClickDelayCalculator(cps, cps);
                    int attacks = 0;
                    int last = -weaponTicks;
                    for (int tick = 0; tick < 2400; tick++) {
                        // CombatActions resets the vanilla attack timer to zero after each real attack.
                        double strength = Math.min(1.0D, (double) (tick - last) / weaponTicks);
                        if (timing.isReady(tick * TICK, () -> strength)) {
                            check(strength >= 1.0D, "modern attack waits for full weapon cooldown");
                            timing.consume(tick * TICK, delays.getClickDelayNanos());
                            last = tick;
                            attacks++;
                        }
                    }
                    int intervalTicks = Math.max(5, weaponTicks);
                    check(attacks == 1 + 2399 / intervalTicks, "modern cooldown independent of CPS: " + mode
                            + " / " + cps + " / weapon ticks " + weaponTicks + " -> " + attacks);
                }
            }
        }
        ClickTiming timing = new ClickTiming();
        timing.configure("1.9+", 20, 20);
        check(!timing.isReady(0, () -> 0.99D), "nearly full cooldown is not ready");
        check(timing.isReady(0, () -> 1.0D), "fully charged cooldown is ready without protocol restriction");
        timing.consume(0, TICK);
        check(!timing.isReady(249_999_999L, () -> 1.0D) && timing.isReady(250_000_000L, () -> 1.0D),
                "retain modern minimum interval for intentional misses");
    }

    private static void settingAndProfileChangesDiscardDeadlines() {
        ClickTiming timing = new ClickTiming();
        ModeSetting mode = modeSetting();
        mode.setCurrentValue("1.8");
        timing.configure(mode.getCurrentValue(), 1, 1);
        timing.consume(0, 1_000_000_000L);
        check(!timing.isReady(TICK, () -> 1.0D), "slow CPS deadline is pending");
        check(timing.configure(mode.getCurrentValue(), 20, 20), "CPS edits invalidate old deadline");
        check(timing.isReady(TICK, () -> 0.0D), "CPS change cannot retain old one-second delay");
        timing.consume(TICK, TICK);
        check(!timing.configure(mode.getCurrentValue(), 20, 20), "repeated reads do not reset the clock");
        check(!timing.isReady(TICK + 1, () -> 1.0D), "unchanged settings cannot bank an early click");

        // ModeSetting's JSON loader writes currentValue directly and does not notify observers.
        mode.loadCurrentValueFromJSONObject(option(ClickTiming.migrateConfig(profile("1.9+", false)), "Click Delay Mode"));
        check(timing.configure(mode.getCurrentValue(), 20, 20), "config loader mode changes are detected without observers");
        check(!timing.isReady(TICK + 1, () -> 0.0D), "switching to modern enforces the current cooldown");
        check(timing.isReady(TICK + 1, () -> 1.0D), "switching to modern discards the old CPS deadline");
        timing.consume(TICK + 1, TICK);
        mode.loadCurrentValueFromJSONObject(option(ClickTiming.migrateConfig(profile("1.8", true)), "Click Delay Mode"));
        timing.configure(mode.getCurrentValue(), 20, 20);
        check(timing.isReady(TICK + 2, () -> 0.0D), "switching back to CPS discards modern deadline and residual legacy flag");
        timing.consume(TICK + 2, TICK);
        timing.reset();
        check(timing.isReady(TICK + 3, () -> 0.0D), "enable/world/profile reset clears a pending click");
    }

    private static ModeSetting modeSetting() {
        return new ModeSetting("Click Delay Mode", "", ClickTiming.DEFAULT_MODE, ClickTiming.availableModes());
    }

    private static String loadedMode(JsonObject profile) {
        ModeSetting setting = modeSetting();
        setting.loadCurrentValueFromJSONObject(option(profile, "Click Delay Mode"));
        return setting.getCurrentValue();
    }

    private static JsonObject profile(String mode, boolean cooldown) {
        JsonObject profile = new JsonObject();
        profile.addProperty("enabled", false);
        profile.addProperty("allowed", true);
        JsonArray options = new JsonArray();
        JsonObject legacy = new JsonObject();
        legacy.addProperty("name", "Cooldown");
        legacy.addProperty("value", cooldown);
        options.add(legacy);
        if (mode != null) {
            JsonObject selected = new JsonObject();
            selected.addProperty("name", "Click Delay Mode");
            selected.addProperty("value", mode);
            options.add(selected);
        }
        JsonObject minCps = new JsonObject();
        minCps.addProperty("name", "Min CPS");
        minCps.addProperty("value", 8);
        options.add(minCps);
        profile.add("options", options);
        return profile;
    }

    private static JsonObject option(JsonObject profile, String name) {
        for (var option : profile.getAsJsonArray("options")) {
            JsonObject object = option.getAsJsonObject();
            if (object.get("name").getAsString().equals(name)) return object;
        }
        throw new AssertionError("Missing setting " + name);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
