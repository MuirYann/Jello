package com.mentalfrostbyte.jello.module.impl.player.nofall;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.server.SPlayerPositionLookPacket;
import team.sdhq.eventBus.annotations.EventTarget;

public class CancelNoFall extends Module {
    public static boolean falling;

    public CancelNoFall() {
        super(ModuleCategory.PLAYER, "Cancel", "Cancel NoFall");
    }
    @Override
    public void onDisable() {
        falling = false;
    }

    @EventTarget
    public void onSendPacket(EventSendPacket event) {
        if (!this.isEnabled() || event.cancelled || mc.player == null) return;
        if (event.packet instanceof CPlayerPacket) {
            if (mc.player.fallDistance > 3f) {
                falling = true;
                event.cancelled = true;
                return;
            }
            falling = false;
        }
    }
    @EventTarget
    public void onReceivePacket(EventReceivePacket event) {
        if (!this.isEnabled() || !falling || mc.player == null || mc.getConnection() == null) {
            return;
        }

        if (event.packet instanceof SPlayerPositionLookPacket packet) {
            mc.getConnection().sendPacket(
                    new CPlayerPacket.PositionRotationPacket(
                            packet.getX(), packet.getY(),
                            packet.getZ(), packet.getYaw(),
                            packet.getPitch(), true
                    )
            );
            falling = false;
        }
    }
}
