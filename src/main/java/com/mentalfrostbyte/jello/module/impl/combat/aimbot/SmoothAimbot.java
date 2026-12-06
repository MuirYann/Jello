/* Adapted from LiquidBounce ModuleAimbot/LinearAngleSmooth. CCBlueX 2015-2026, GPL-3.0-or-later. */
package com.mentalfrostbyte.jello.module.impl.combat.aimbot;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.Aimbot;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatMath;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import com.mentalfrostbyte.jello.util.game.player.rotation.util.RotationUtils;
import net.minecraft.entity.Entity;
import team.sdhq.eventBus.annotations.EventTarget;

public class SmoothAimbot extends Module {
    public SmoothAimbot() {
        super(ModuleCategory.COMBAT, "Smooth", "Bounded aim movement independent of rendering FPS");
        registerSetting(new NumberSetting<>("Range", "Aim range", 4F, 1F, 8F, 0.05F));
        registerSetting(new NumberSetting<>("Turn Speed", "Maximum degrees per game tick", 30F, 1F, 180F, 1F));
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!isEnabled() || !event.isPre()) return;
        Aimbot parent = (Aimbot) getParent();
        float range = getNumberValueBySettingName("Range");
        Entity target = parent.getTarget(range);
        Rotation aim = parent.aim(target, range);
        if (aim == null) return;
        float speed = getNumberValueBySettingName("Turn Speed");
        float yaw = CombatMath.approach(mc.player.rotationYaw, aim.yaw, speed);
        float pitch = (float) (mc.player.rotationPitch + CombatMath.clamp(aim.pitch - mc.player.rotationPitch, -speed, speed));
        float[] fixed = RotationUtils.gcdFix(new float[]{yaw, pitch}, new float[]{mc.player.rotationYaw, mc.player.rotationPitch});
        if (parent.getBooleanValueFromSettingName("Horizontal")) mc.player.rotationYaw = fixed[0];
        if (parent.getBooleanValueFromSettingName("Vertical")) mc.player.rotationPitch = fixed[1];
        event.setYaw(mc.player.rotationYaw);
        event.setPitch(mc.player.rotationPitch);
    }

    public float[] toEntity(Entity entity) {
        Rotation aim = ((Aimbot) getParent()).aim(entity, getNumberValueBySettingName("Range"));
        return aim == null ? new float[]{mc.player.rotationYaw, mc.player.rotationPitch} : new float[]{aim.yaw, aim.pitch};
    }
}
