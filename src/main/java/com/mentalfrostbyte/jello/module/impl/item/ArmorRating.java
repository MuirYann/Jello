/*
 * Damage-reduction model adapted from LiquidBounce ArmorComparator.kt (7be2a92).
 * Copyright (c) 2015 - 2026 CCBlueX
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the GNU General Public License, version 3 or any later version, WITHOUT ANY
 * WARRANTY; without even MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See https://www.gnu.org/licenses/ for the GNU General Public License.
 */
package com.mentalfrostbyte.jello.module.impl.item;

/** Armor damage model, independent of Minecraft initialization. Higher reduction is better. */
public final class ArmorRating {
    private ArmorRating() { }

    public static double modernReduction(double damage, double armor, double toughness, int protection) {
        double effective = Math.min(20.0, Math.max(armor * 0.2, armor - damage / (2.0 + toughness / 4.0)));
        double armorFactor = 1.0 - effective / 25.0;
        double enchantFactor = 1.0 - Math.min(20, Math.max(0, protection)) / 25.0;
        return 1.0 - armorFactor * enchantFactor;
    }

    public static int legacyProtection(int level) {
        return level <= 0 ? 0 : (int) Math.floor((6.0 + level * level) * 0.75 / 3.0);
    }

    public static double legacyReduction(double armor, int protection) {
        double armorFactor = 1.0 - Math.min(0.8, Math.max(0.0, armor) * 0.04);
        double enchantFactor = 1.0 - Math.min(0.8, Math.max(0, protection) * 0.04);
        return 1.0 - armorFactor * enchantFactor;
    }
}
