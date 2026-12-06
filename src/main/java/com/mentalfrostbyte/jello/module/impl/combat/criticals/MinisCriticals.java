package com.mentalfrostbyte.jello.module.impl.combat.criticals;

import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;

/** Old config name retained as LB Low/BlocksMC/Vanilla packet presets; no global jump/step hooks. */
public class MinisCriticals extends PacketCriticals {
    public MinisCriticals() {
        super("Minis", "Compatibility presets for LB packet criticals", "Basic", "Hypixel", "Cubecraft");
        registerSetting(new BooleanSetting("Avoid Fall Damage", "Compatibility key; packet presets do not change real landing flags", false));
    }
}
