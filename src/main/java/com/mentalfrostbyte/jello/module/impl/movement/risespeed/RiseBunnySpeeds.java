package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveFlying;
import net.minecraft.network.play.server.SEntityVelocityPacket;

final class NCPSpeed extends RiseSpeedMode {
    private double speed;
    private boolean reset;
    NCPSpeed(RiseSpeedContext c) { super(c); }
    @Override public void receive(EventReceivePacket e) {
        if (c.bool("NCP Damage Boost") && e.packet instanceof SEntityVelocityPacket velocity
                && velocity.getEntityID() == c.p.getEntityId())
            speed = Math.hypot(velocity.getMotionX() / 8000.0, velocity.getMotionZ() / 8000.0);
    }
    @Override public void strafe(EventMoveFlying e) {
        if (c.bool("NCP Low Hop") && c.airTicks == 4) c.vertical(-0.09800000190734864);
        if (c.bool("NCP Y-port Hop") && c.airTicks == 5 && Math.abs(c.y() - 0.09800000190734864) < 0.12)
            c.vertical(-0.09800000190734864);
        if (c.bool("NCP Custom Boost") && c.sinceBoostVelocity <= c.number("NCP Hurt Time")) speed = c.number("NCP Boost Speed");
        double allowed = c.allowed();
        if (c.moving()) {
            if (c.airTicks == 0) {
                float jump = (float)c.number("NCP Jump Motion");
                c.vertical(c.jumpBoost(c.p.collidedHorizontally || jump != 0.4F ? 0.42F : jump));
            }
            speed = RiseSpeedMath.bunnySpeed(speed, allowed, c.airTicks, c.number("NCP Ground Speed"), c.number("NCP Bunny Slope"));
            c.timer((float)c.number("NCP Timer"));
            reset = false;
        } else if (!reset) { speed = allowed; c.timer(1); reset = true; }
        if (c.p.collidedHorizontally) speed = allowed;
        c.eventSpeed(e, Math.max(speed, allowed), Math.random() / 2000);
    }
    @Override public void teleport() { speed = 0; }
}

final class BlocksMCSpeed extends RiseSpeedMode {
    private double speed;
    private boolean reset;
    BlocksMCSpeed(RiseSpeedContext c) { super(c); }
    @Override public void strafe(EventMoveFlying e) {
        double allowed = c.allowed();
        if (c.moving()) {
            if (c.airTicks == 0) c.vertical(c.jumpBoost(0.42F));
            speed = RiseSpeedMath.bunnySpeed(speed, allowed, c.airTicks, c.speedPotion() > 0 ? 1.4 : 2.15, 0.8);
            reset = false;
        } else if (!reset) { speed = allowed; reset = true; }
        if (c.p.collidedHorizontally) speed = allowed;
        c.eventSpeed(e, Math.max(speed, allowed), Math.random() / 2000);
    }
    @Override public void motion(EventMotion e) {
        if (e.isPre() && !c.moving()) {
            e.setX(e.getX() + (Math.random() - 0.5) / 3);
            e.setZ(e.getZ() + (Math.random() - 0.5) / 3);
        }
    }
    @Override public void teleport() { speed = 0; }
    // PacketSend source only checks instanceof EntityAction, with no effect.
}
