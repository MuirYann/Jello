package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.player.movement.*;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.network.play.server.SEntityVelocityPacket;

final class GrimSpeed extends RiseSpeedMode {
    private int groundSpoof;
    GrimSpeed(RiseSpeedContext c) { super(c); }
    @Override public void update() {
        if (!c.web() && !c.ground() && !c.bool("Grim Fast Fall")
                && (!c.mc.gameSettings.keyBindForward.isKeyDown() || !c.mc.gameSettings.keyBindRight.isKeyDown())
                && (!c.mc.gameSettings.keyBindForward.isKeyDown() || !c.mc.gameSettings.keyBindLeft.isKeyDown()))
            c.rotate((float)(c.p.rotationYaw + 45 + Math.random()));
    }
    @Override public void motion(EventMotion e) {
        if (!c.bool("Grim Fast Fall")) return;
        if (e.isPre()) {
            groundSpoof = groundSpoof == 0 && e.isOnGround() ? 1 : 0;
            e.setOnGround(groundSpoof != 0);
            if (c.ground()) c.jump();
        } else if (!c.ground() && c.airTicks >= 1 && c.airTicks <= 5) {
            if (c.network.getTargetProtocolVersion().newerThanOrEqualTo(ProtocolVersion.v1_9))
                c.send(new CEntityActionPacket(c.p, CEntityActionPacket.Action.START_FALL_FLYING));
            // The old wrapper targeted the first global Via connection; native
            // NetworkManager routing intentionally targets this live connection.
            if (c.airTicks == 2) c.jump();
        }
    }
    @Override public void input(EventMoveInput e) {
        if (c.bool("Grim Fast Fall") && !c.ground() && c.airTicks >= 1 && c.airTicks <= 5) e.sneaking = false;
    }
    @Override public void strafe(EventMoveFlying e) {
        double size = c.number("Grim Bounding Box Size");
        for (Entity entity : c.world.getAllEntities()) {
            if (entity != c.p && entity instanceof LivingEntity
                    && c.p.getBoundingBox().grow(size).intersects(entity.getBoundingBox()))
                c.accelerate(c.number("Grim In Player Speed"));
        }
        c.accelerate(c.number("Grim Move Flying Increase"));
        if (c.p.hurtTime == 0 && c.ground() && c.jumpHeld
                && (!c.module("AntiKnockback") || c.sinceVelocity == 0 || c.sinceVelocity >= 6)) c.jump();
        // GrimVelocity's private transaction state has no native equivalent.
    }
}

final class Grim2Speed extends RiseSpeedMode {
    private boolean shouldJump;
    private int strafeTicks;
    Grim2Speed(RiseSpeedContext c) { super(c); }
    @Override public void enable() { c.groundPair(c.bool("Grim 2 High Ping")); c.timer(1); }
    @Override public void motion(EventMotion e) {
        if (e.isPre()) shouldJump = false;
        else if (strafeTicks % 2 == 0) c.groundPair(c.bool("Grim 2 High Ping"));
    }
    @Override public void jump(EventJump e) { if (!c.p.isJumping) e.cancelled = true; }
    @Override public void input(EventMoveInput e) { if (shouldJump) e.jumping = true; }
    @Override public void strafe(EventMoveFlying e) {
        c.accelerate((strafeTicks % 2 == 0 && c.ground() ? 0.085 : 0.03) * c.number("Grim 2 Speed"));
        strafeTicks++;
    }
    @Override public void teleport() { if (strafeTicks % 2 == 1) strafeTicks++; c.timer(1); }
    @Override public void receive(EventReceivePacket e) {
        if (e.packet instanceof SEntityVelocityPacket velocity && velocity.getEntityID() == c.p.getEntityId()) shouldJump = true;
    }
    // sentDoublePacket=self and unused groundTicks/shouldJump pre-reset are source remnants.
    // Rise explicitly limits reliability to protocol 1.9-1.18.1 and low ping;
    // sending these packets is not evidence that a server accepts this technique.
}
