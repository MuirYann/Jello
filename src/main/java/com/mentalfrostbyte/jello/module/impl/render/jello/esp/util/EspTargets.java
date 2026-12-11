package com.mentalfrostbyte.jello.module.impl.render.jello.esp.util;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.util.game.player.PlayerUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;

/** The parent ESP filters apply consistently to every visual mode. */
public final class EspTargets {
    private EspTargets() { }

    public static boolean isSelected(Module mode, Entity entity) {
        if (!(entity instanceof LivingEntity) || !entity.isAlive() || entity == Module.mc.player
                || Client.getInstance().botManager.isBot(entity)) return false;
        Module parent = mode.getParent();
        if (entity.isInvisible() && (parent == null || !parent.getBooleanValueFromSettingName("Show Invisibles"))) return false;
        return switch (PlayerUtil.getEntityCategory(entity)) {
            case PLAYER -> parent == null || parent.getBooleanValueFromSettingName("Show Players");
            case MONSTER -> parent != null && parent.getBooleanValueFromSettingName("Show Mobs");
            case NON_PLAYER -> parent != null && parent.getBooleanValueFromSettingName("Show Passives");
            default -> false;
        };
    }
}
