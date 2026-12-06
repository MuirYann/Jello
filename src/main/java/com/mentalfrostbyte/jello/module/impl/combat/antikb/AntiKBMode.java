package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.network.play.server.SExplosionPacket;

/** Mode hooks are dispatched by AntiKnockback on the client thread, never by Netty. */
public abstract class AntiKBMode extends Module {
    protected AntiKBMode(String name, String description) {
        super(ModuleCategory.COMBAT, name, description);
    }

    public boolean isOperational() {
        return true;
    }

    public boolean needsDamageEvents() {
        return false;
    }

    public void handleVelocity(SEntityVelocityPacket packet, AntiKBSession session, long tick) {
        session.connection.handleEntityVelocity(packet);
    }

    public void handleExplosion(SExplosionPacket packet, AntiKBSession session, long tick) {
        session.connection.handleExplosion(packet);
    }

    public void onDamage(AntiKBSession session, long tick) {
    }

    public void tick(AntiKBSession session, long tick) {
    }

    public void moveInput(EventMoveInput event, AntiKBSession session, long tick) {
    }

    /** releasePending is true only for a toggle/mode change within the same world. */
    public void reset(boolean releasePending) {
    }

    @Override
    public void onEnable() {
        mc.execute(() -> reset(false));
    }

    @Override
    public void onDisable() {
        mc.execute(() -> reset(true));
    }
}
