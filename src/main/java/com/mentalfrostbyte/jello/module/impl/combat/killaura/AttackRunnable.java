package com.mentalfrostbyte.jello.module.impl.combat.killaura;

import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import net.minecraft.client.Minecraft;

/** Compatibility entry point; all decisions go through the current KillAura implementation. */
@Deprecated
public final class AttackRunnable implements Runnable {
    private final KillAura killAura;
    public AttackRunnable(KillAura killAura) { this.killAura = killAura; }
    @Override public void run() { Minecraft.getInstance().execute(killAura::attackCurrentTarget); }
}
