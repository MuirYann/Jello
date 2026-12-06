package com.mentalfrostbyte.jello.module.impl.combat.antibot;

import com.mentalfrostbyte.jello.module.impl.combat.AntiBot;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;

/**
 * Compatibility profile for the old "Hypixel" key. LB ModuleAntiBot's literal-NPC idea
 * is restricted to an explicit NPC marker plus an absent tab entry after spawn grace.
 * Formatting codes or invisibility alone are not evidence of a bot.
 */
public class HypixelAntiBot extends MovementAntiBot {
    public HypixelAntiBot() {
        this(null);
    }

    public HypixelAntiBot(AntiBot owner) {
        super(owner);
    }

    @Override
    public boolean isBot(Entity entity) {
        if (super.isBot(entity)) return true;
        if (!(entity instanceof PlayerEntity player) || player == mc.player
                || mc.getConnection() == null || player.ticksExisted < grace()) return false;
        return player.getDisplayName().getString().contains("[NPC]")
                && mc.getConnection().getPlayerInfo(player.getUniqueID()) == null;
    }
}
