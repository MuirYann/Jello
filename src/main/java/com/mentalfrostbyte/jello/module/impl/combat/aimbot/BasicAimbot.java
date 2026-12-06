/* Adapted from LiquidBounce ModuleAimbot. CCBlueX 2015-2026, GPL-3.0-or-later. */
package com.mentalfrostbyte.jello.module.impl.combat.aimbot;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.Aimbot;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import net.minecraft.entity.Entity;
import team.sdhq.eventBus.annotations.EventTarget;

public class BasicAimbot extends Module {
    public BasicAimbot() {
        super(ModuleCategory.COMBAT, "Basic", "Aim directly at a reachable point each game tick");
        registerSetting(new NumberSetting<>("Range", "Aim range", 4F, 1F, 8F, 0.05F));
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!isEnabled() || !event.isPre()) return;
        Aimbot parent = (Aimbot) getParent();
        float range = getNumberValueBySettingName("Range");
        Entity target = parent.getTarget(range);
        Rotation aim = parent.aim(target, range);
        if (aim == null) return;
        if (parent.getBooleanValueFromSettingName("Horizontal")) mc.player.rotationYaw = aim.yaw;
        if (parent.getBooleanValueFromSettingName("Vertical")) mc.player.rotationPitch = aim.pitch;
        event.setYaw(mc.player.rotationYaw);
        event.setPitch(mc.player.rotationPitch);
    }
}
