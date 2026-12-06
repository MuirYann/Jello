/*
 * Semantic port of LiquidBounce ModuleTeams.
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.item.IDyeableArmorItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.text.Color;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextFormatting;

import java.util.Optional;

/** Semantic port of LB ModuleTeams (7be2a92): scoreboard, explicit name color, prefix and dyed armor. */
public class Teams extends Module {
    public Teams() {
        super(ModuleCategory.COMBAT, "Teams", "Avoid targeting teammates");
        registerSetting(new BooleanSetting("Scoreboard Team", "Match the actual scoreboard team", true));
        registerSetting(new BooleanSetting("Name Color", "Match explicitly colored display names", true));
        registerSetting(new BooleanSetting("Prefix", "Match the first word of names with a prefix", false));
        registerSetting(new BooleanSetting("Armor Color", "Match explicitly dyed leather armor", false));
        registerSetting(new ModeSetting("Armor Slot", "Armor slots used for color matching", 0,
                "Head", "Chest", "Legs", "Feet", "Any"));
    }

    /** Shared combat consumers call this instead of comparing a fallback white color. */
    public static boolean isTeammate(PlayerEntity player) {
        if (player == null || mc.player == null || player == mc.player || Client.getInstance().moduleManager == null) return false;
        Teams module = (Teams) Client.getInstance().moduleManager.getModuleByClass(Teams.class);
        return module != null && module.isEnabled() && module.matches(player);
    }

    public boolean matches(PlayerEntity player) {
        if (mc.player == null || player == null || player == mc.player) return false;
        if (getBooleanValueFromSettingName("Scoreboard Team") && mc.player.getTeam() != null
                && mc.player.getTeam().isSameTeam(player.getTeam())) return true;
        if (getBooleanValueFromSettingName("Name Color")) {
            Integer own = nameColor(mc.player.getDisplayName());
            Integer other = nameColor(player.getDisplayName());
            if (own != null && own.equals(other)) return true;
        }
        if (getBooleanValueFromSettingName("Prefix")) {
            String own = prefix(mc.player.getDisplayName().getString());
            String other = prefix(player.getDisplayName().getString());
            if (own != null && own.equals(other)) return true;
        }
        if (getBooleanValueFromSettingName("Armor Color")) {
            for (EquipmentSlotType slot : EquipmentSlotType.values()) {
                if (slot.getSlotType() != EquipmentSlotType.Group.ARMOR || !usesSlot(slot)) continue;
                Integer own = armorColor(mc.player.getItemStackFromSlot(slot));
                Integer other = armorColor(player.getItemStackFromSlot(slot));
                if (own != null && own.equals(other)) return true;
            }
        }
        return false;
    }

    private boolean usesSlot(EquipmentSlotType slot) {
        return switch (getStringSettingValueByName("Armor Slot")) {
            case "Any" -> true;
            case "Chest" -> slot == EquipmentSlotType.CHEST;
            case "Legs" -> slot == EquipmentSlotType.LEGS;
            case "Feet" -> slot == EquipmentSlotType.FEET;
            default -> slot == EquipmentSlotType.HEAD;
        };
    }

    private static Integer armorColor(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof IDyeableArmorItem armor && armor.hasColor(stack)
                ? armor.getColor(stack) : null;
    }

    private static Integer nameColor(ITextComponent name) {
        if (name == null) return null;
        Color root = name.getStyle().getColor();
        if (root != null) return root.getColor();
        Optional<Integer> result = name.getComponentWithStyle((style, text) -> {
            if (text.isEmpty()) return Optional.empty();
            Color color = style.getColor();
            if (color != null) return Optional.of(color.getColor());
            for (int i = 0; i + 1 < text.length(); i++) {
                if (text.charAt(i) != '\u00a7') continue;
                TextFormatting formatting = TextFormatting.fromFormattingCode(text.charAt(++i));
                if (formatting != null && formatting.isColor()) return Optional.of(formatting.getColor());
            }
            return Optional.empty();
        }, Style.EMPTY);
        return result.orElse(null);
    }

    private static String prefix(String displayName) {
        String plain = TextFormatting.getTextWithoutFormattingCodes(displayName);
        if (plain == null) return null;
        String[] split = plain.trim().split("\\s+", 2);
        return split.length == 2 && !split[0].isEmpty() && !split[1].isEmpty() ? split[0] : null;
    }
}
