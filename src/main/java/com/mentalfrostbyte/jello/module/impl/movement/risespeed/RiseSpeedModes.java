package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import java.util.List;

/** Exact registration order from Rise 6.9.5 Speed.java (19 entries, not 20). */
public final class RiseSpeedModes {
    public static final List<String> NAMES = List.of("Vanilla", "Strafe", "WD Prediction", "Vulcan",
            "Watchdog", "NCP", "MiniBlox", "Verus", "Matrix", "BlocksMC", "MineMenClub", "WD 6 Tick",
            "KoksCraft", "Legit", "Polar", "Tatako", "Grim", "Grim 2", "NCP Y-Port");
    private RiseSpeedModes() { }

    public static String migrate(String name) {
        if (name == null) return "Vanilla";
        if (NAMES.contains(name)) return name;
        return switch (name) {
            case "Watchdog Prediction" -> "WD Prediction";
            case "Watchdog 6 Tick" -> "WD 6 Tick";
            case "Old NCP Y-port" -> "NCP Y-Port";
            case "UpdatedNCP" -> "NCP";
            case "Hypixel", "HypixelNew" -> "Watchdog";
            case "Minemen" -> "MineMenClub";
            case "YPort" -> "NCP Y-Port";
            // No Rise counterpart exists for the remaining legacy Sigma modes.
            default -> "Vanilla";
        };
    }

    public static String canonical(String name) {
        return switch (name) {
            case "WD Prediction" -> "Watchdog Prediction";
            case "WD 6 Tick" -> "Watchdog 6 Tick";
            case "NCP Y-Port" -> "Old NCP Y-port";
            default -> name;
        };
    }

    public static RiseSpeedMode create(String name, RiseSpeedContext c) {
        return switch (canonical(name)) {
            case "Vanilla" -> new VanillaSpeed(c);
            case "Strafe" -> new StrafeSpeed(c);
            case "Watchdog Prediction" -> new WatchdogPredictionSpeed(c);
            case "Vulcan" -> new VulcanSpeed(c);
            case "Watchdog" -> new WatchdogSpeed(c);
            case "NCP" -> new NCPSpeed(c);
            case "MiniBlox" -> new MiniBloxSpeed(c);
            case "Verus" -> new VerusSpeed(c);
            case "Matrix" -> new MatrixSpeed(c);
            case "BlocksMC" -> new BlocksMCSpeed(c);
            case "MineMenClub" -> new MineMenClubSpeed(c);
            case "Watchdog 6 Tick" -> new Watchdog6TickSpeed(c);
            case "KoksCraft" -> new KoksCraftSpeed(c);
            case "Legit" -> new LegitSpeed(c);
            case "Polar" -> new PolarSpeed(c);
            case "Tatako" -> new TatakoSpeed(c);
            case "Grim" -> new GrimSpeed(c);
            case "Grim 2" -> new Grim2Speed(c);
            case "Old NCP Y-port" -> new OldNCPYPortSpeed(c);
            default -> throw new IllegalArgumentException("Unknown Rise Speed mode: " + name);
        };
    }
}
