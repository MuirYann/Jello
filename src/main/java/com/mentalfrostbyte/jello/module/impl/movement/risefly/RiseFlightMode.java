package com.mentalfrostbyte.jello.module.impl.movement.risefly;

import java.util.Arrays;

/** Registration order and duplicate labels are exactly Rise 6.9.5 Flight.java. */
public enum RiseFlightMode {
    VANILLA("Vanilla", "VanillaFlight"), MATRIX("Matrix", "MatrixFlight"),
    MATRIX_HIGH_JUMP("Matrix Jump", "MatrixHighJumpFlight", "Matrix High Jump"), MATRIX_DAMAGE("Matrix Dmg", "MatrixDamageFlight", "Matrix Damage"),
    GRIM_191181("Grim 1.9+", "Grim191181Flight", "Grim 1.9-1.18.1"), GRIM_2("Grim 2", "Grim2Flight"), GRIM_3("Grim 3", "Grim3Flight"),
    WATCHDOG_PREDICTION("WD Prediction", "WatchdogPredictionFlight", "Watchdog Prediction"),
    WATCHDOG_PREDICTION_2("WD Pred. 2", "SlimeNCPFlight", "Watchdog Prediction 2"), WATCHDOG_2("Watchdog 2", "Watchdog2Flight"),
    MINIBLOX("MiniBlox", "MiniBloxFlight"), VULCAN_2("Vulcan 2", "Vulcan2Flight"), AIR_WALK("Air Walk", "AirWalkFlight"),
    OLD_NCP("Old NCP", "OldNCPFlight"), FUNCRAFT("Funcraft", "FuncraftFlight"), SKY_CAVE("SkyCave", "SkyCaveFlight"),
    LATEST_NCP("Latest NCP", "LatestNCPFlight"), VERUS("Verus", "VerusFlight"), BLOCK("Block", "BlockFlight"),
    MMC("MMC", "MMCFlight"), BUFFER_ABUSE("Buffer Abuse", "BufferAbuseFlight"), ZONE_CRAFT("Zone Craft", "ZoneCraftFlight"),
    SLIME_NCP("Slime NCP", "SlimeNCPFlight"), AIR_JUMP("Air Jump", "AirJumpFlight"), CUBE_CRAFT("CubeCraft", "CubeCraftFlight"),
    MINE_LAND("MineLand", "MineLandFlight"), VULCAN_DEPRECATED("Vulcan Old", "VulcanDeprecatedFlight", "Vulcan (Deprecated)"),
    BLOXD("Bloxd", "BloxdFlight"), VERUS_DAMAGE_NEW("Verus Dmg 2", "VerusDamageNewFlight", "Verus Damage New"), WATCHDOG("Watchdog", "WatchdogFlight"),
    DAMAGE_DEPRECATED("Damage Old", "DamageDeprecatedFlight", "Damage (Deprecated)"), MMC_FIREBALL("MMC Fireball", "MMCFireballFlight"),
    VULCAN_DAMAGE("Vulcan Damage", "VulcanDamageFlight"), SPARTAN_DEPRECATED("Spartan Old", "AirJumpFlight", "Spartan (Deprecated)"),
    VICNIX_DEPRECATED("Vicnix Old", "BufferAbuseFlight", "Vicnix (Deprecated)");

    public final String label, referenceClass, legacyLabel;
    RiseFlightMode(String label, String referenceClass) { this(label, referenceClass, label); }
    RiseFlightMode(String label, String referenceClass, String legacyLabel) {
        this.label = label;
        this.referenceClass = referenceClass;
        this.legacyLabel = legacyLabel;
    }
    public RiseFlightMode behavior() {
        return switch (this) {
            case WATCHDOG_PREDICTION_2 -> SLIME_NCP;
            case SPARTAN_DEPRECATED -> AIR_JUMP;
            case VICNIX_DEPRECATED -> BUFFER_ABUSE;
            default -> this;
        };
    }
    public static RiseFlightMode findLabel(String label) {
        if (label == null) return null;
        return Arrays.stream(values())
                .filter(mode -> mode.label.equals(label) || mode.legacyLabel.equals(label))
                .findFirst().orElse(null);
    }
    public static RiseFlightMode fromLabel(String label) {
        RiseFlightMode mode = findLabel(label);
        return mode == null ? VANILLA : mode;
    }
    public static String[] labels() { return Arrays.stream(values()).map(mode -> mode.label).toArray(String[]::new); }
}
