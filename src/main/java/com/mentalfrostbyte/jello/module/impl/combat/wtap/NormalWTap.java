package com.mentalfrostbyte.jello.module.impl.combat.wtap;

import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import net.minecraft.network.play.client.CEntityActionPacket;

/** LB ModuleSuperKnockback.Packet (7be2a92), called only for an actual attack. */
public class NormalWTap extends Module {
    public NormalWTap() {
        super(ModuleCategory.COMBAT, "Normal", "LB packet sprint reset on attack");
    }

    public void tap() {
        if (mc.player.isSprinting() || mc.player.serverSprintState) send(CEntityActionPacket.Action.STOP_SPRINTING);
        send(CEntityActionPacket.Action.START_SPRINTING);
        send(CEntityActionPacket.Action.STOP_SPRINTING);
        send(CEntityActionPacket.Action.START_SPRINTING);
        mc.player.setSprinting(true);
        mc.player.serverSprintState = true;
    }

    private void send(CEntityActionPacket.Action action) {
        mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, action));
    }
}
