/*
 * Kit-aware scoring behavior adapted from LiquidBounce ArmorComparator/ArmorEvaluation (7be2a92).
 * Copyright (c) 2015 - 2026 CCBlueX
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the GNU General Public License, version 3 or any later version, WITHOUT ANY
 * WARRANTY; without even MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See https://www.gnu.org/licenses/ for the GNU General Public License.
 */
package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.client.Minecraft;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ItemStack;

/** Rates a replacement together with the currently worn pieces in the other three slots. */
public final class ItemArmorScoring {
    private static final Minecraft mc = Minecraft.getInstance();
    private static final EquipmentSlotType[] TYPES = {
            EquipmentSlotType.HEAD, EquipmentSlotType.CHEST, EquipmentSlotType.LEGS, EquipmentSlotType.FEET
    };

    private ItemArmorScoring() { }

    public static float score(ItemStack candidate, EquipmentSlotType type) {
        if (!(candidate.getItem() instanceof ArmorItem armor) || armor.getEquipmentSlot() != type) return -1.0F;
        boolean legacy = JelloPortal.getVersion().olderThanOrEqualTo(ProtocolVersion.v1_8);
        double defense = armor.getDamageReduceAmount();
        double toughness = armor.getArmorMaterial().getToughness();
        int level = EnchantmentHelper.getEnchantmentLevel(Enchantments.PROTECTION, candidate);
        int protection = legacy ? ArmorRating.legacyProtection(level) : level;
        for (EquipmentSlotType otherType : TYPES) {
            if (otherType == type) continue;
            ItemStack other = mc.player.getItemStackFromSlot(otherType);
            if (!(other.getItem() instanceof ArmorItem otherArmor)) continue;
            defense += otherArmor.getDamageReduceAmount();
            toughness += otherArmor.getArmorMaterial().getToughness();
            int otherLevel = EnchantmentHelper.getEnchantmentLevel(Enchantments.PROTECTION, other);
            protection += legacy ? ArmorRating.legacyProtection(otherLevel) : otherLevel;
        }
        // General melee damage is the only damage type implied by these modules' settings.
        // Specialized protection does not outweigh actual melee defense.
        double reduction = legacy ? ArmorRating.legacyReduction(defense, protection)
                : ArmorRating.modernReduction(6.0, defense, toughness, protection);
        return (float) Math.round(reduction * 1_000_000.0);
    }
}
