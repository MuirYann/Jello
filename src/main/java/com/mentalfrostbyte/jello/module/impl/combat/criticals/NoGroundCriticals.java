package com.mentalfrostbyte.jello.module.impl.combat.criticals;

import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import net.minecraft.network.play.client.CPlayerPacket;

/** LB CriticalsNoGround (7be2a92), with the existing optional landing safety key. */
public class NoGroundCriticals extends Module {
    private boolean airborne;

    public NoGroundCriticals() {
        super(ModuleCategory.COMBAT, "NoGround", "LB NoGround criticals");
        registerSetting(new ModeSetting("Offset", "Compatibility key; both values use LB NoGround", 0, "Vanilla", "OldHypixel"));
        registerSetting(new BooleanSetting("Avoid Fall Damage", "Keep real airborne and first landing ground flags", true));
    }

    @Override
    public void onEnable() { reset(); }

    @Override
    public void onDisable() { reset(); }

    public void reset() { airborne = false; }

    public void modify(CPlayerPacket packet) {
        if (getBooleanValueFromSettingName("Avoid Fall Damage")) {
            if (!mc.player.isOnGround()) {
                airborne = true;
                return;
            }
            if (airborne) {
                airborne = false;
                return;
            }
        }
        packet.onGround = false;
    }
}
