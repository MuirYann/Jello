/*
 * Adapted from LiquidBounce CriticalsPacket.kt.
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source: https://github.com/CCBlueX/LiquidBounce/tree/7be2a92c2c79b4ce33b9d1dc87e9049940bdf335
 */
package com.mentalfrostbyte.jello.module.impl.combat.criticals;

/** LB CriticalsPacket.kt (7be2a92) offsets; old mode names are config aliases only. */
public final class CriticalPacketPatterns {
    private CriticalPacketPatterns() { }

    public record Move(double offset, boolean onGround) { }

    public static Move[] forMode(String mode, int tick, boolean onGround) {
        if (mode == null) mode = "NCP";
        return switch (mode) {
            case "Vanilla", "Cubecraft" -> offsets(0.2, 0.01);
            case "Strict", "Falling", "AAC 4" -> offsets(0.0625, 0.0625013579, 0.0000013579);
            case "OldNCP", "Low", "Basic", "Hover" -> offsets(1.0e-9, 0.0);
            case "NewNCP", "Down", "Minemen" -> offsets(-1.0e-9);
            case "Grim" -> onGround ? new Move[0] : offsets(-0.000001);
            case "Hypixel", "BlocksMC" -> tick % 4 == 0
                    ? new Move[]{new Move(0.0011, true), new Move(0.0, false)} : new Move[0];
            default -> offsets(0.11, 0.1100013579, 0.0000013579);
        };
    }

    private static Move[] offsets(double... offsets) {
        Move[] result = new Move[offsets.length];
        for (int i = 0; i < offsets.length; i++) result[i] = new Move(offsets[i], false);
        return result;
    }
}
