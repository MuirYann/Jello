package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;

/** Removes the client's missed-attack penalty without changing server damage timers. */
public final class NoHitDelay extends Module {
    public NoHitDelay() {
        super(ModuleCategory.COMBAT, "NoHitDelay", "Removes the delay after a missed attack");
    }

    @Override
    public void onEnable() {
        if (mc != null) mc.clearAttackDelay();
    }

    public static boolean isActive() {
        ModuleManager manager = Client.getInstance().moduleManager;
        if (manager == null) return false;
        Module module = manager.getModuleByClass(NoHitDelay.class);
        return module != null && module.isEnabled();
    }
}
