package com.mentalfrostbyte.jello.module.impl.misc;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import net.minecraft.network.play.client.CConfirmTeleportPacket;
import team.sdhq.eventBus.annotations.EventTarget;

public class PortalGodMode extends Module {
    public PortalGodMode() {
        super(ModuleCategory.MISC, "PortalGodMode", "Makes you invulnerable when you go through a portal and stay in it");
    }

    @EventTarget
    public void onSendPacket(EventSendPacket event) {
        if (this.isEnabled() && event.packet instanceof CConfirmTeleportPacket) {
            event.cancelled = true;
        }
    }
}