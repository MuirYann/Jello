package com.mentalfrostbyte.jello.module.impl.combat.criticals;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import net.minecraft.entity.LivingEntity;

/** Old name retained as LB Falling; the historical KillAura setting remains usable. */
public class AAC4Criticals extends PacketCriticals {
    public AAC4Criticals() {
        super("AAC 4", "Compatibility preset for LB Falling packet criticals", "Falling");
        registerSetting(new BooleanSetting("KillAura", "Only operate while KillAura is enabled", false));
    }

    @Override
    public boolean accepts(LivingEntity target) {
        return super.accepts(target) && (!getBooleanValueFromSettingName("KillAura")
                || Client.getInstance().moduleManager.getModuleByClass(KillAura.class).isEnabled());
    }
}
