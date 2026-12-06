package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.jello.event.impl.player.movement.*;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;

final class VerusSpeed extends RiseSpeedMode {
    private int ticks;
    private boolean fastReady, lastStopped, stopHandled;
    private double hopSpeed;
    VerusSpeed(RiseSpeedContext c) { super(c); }
    private String type() { return c.choice("Verus Mode"); }
    @Override public void enable() { if ("yPort".equals(type())) bucket(); }
    @Override public void disable(boolean live) { if (live && "yPort".equals(type())) bucket(); }
    /** 1.16 use-on has no ItemStack field; use the actual selected bucket only. */
    private void bucket() {
        if (!c.module("BlockFly") && !c.p.isHandActive() && !c.mc.playerController.getIsHittingBlock()
                && c.p.getHeldItemMainhand().getItem() == Items.WATER_BUCKET)
            c.useBlock(new BlockPos(c.p.getPositionVec()), Math.random(), Math.random());
    }
    @Override public void input(EventMoveInput e) { e.jumping = false; e.sneaking = false; }
    @Override public void update() { if ("Hop".equals(type()) && c.moving()) c.rotate(c.direction()); }
    @Override public void motion(EventMotion e) {
        if (!e.isPre() || !c.moving() || !"Fast".equals(type())) return;
        if (c.forward <= 0) { lastStopped = true; return; }
        if (c.ground()) {
            if (c.speed() > 0.3) lastStopped = false;
            e.setOnGround(true);
            c.strafe(0.41);
            c.vertical(0.42F);
            c.timer(2.1F);
            ticks = 0;
        } else if (ticks >= 10) { fastReady = true; c.strafe(0.35F); return; }
        else {
            if (fastReady) c.strafe(lastStopped ? 0.2 : ticks <= 1 ? 0.35F : 0.69F - (ticks - 2F) * 0.019F);
            c.vertical(0);
            c.timer(0.9F);
            e.setOnGround(true);
            c.p.setOnGround(true);
        }
        ticks++;
    }
    @Override public void strafe(EventMoveFlying e) {
        if ("Hop".equals(type())) {
            double allowed = c.allowed();
            if (c.moving()) {
                if (c.airTicks == 0) c.vertical(c.jumpBoost(0.42F)); // source's 0.39F conditional always resolves to .42F
                hopSpeed = RiseSpeedMath.bunnySpeed(hopSpeed, allowed, c.airTicks, 1.76, 0.439);
                c.timer(1); stopHandled = false;
            } else if (!stopHandled) { hopSpeed = allowed; c.timer(1); stopHandled = true; }
            c.eventSpeed(e, Math.max(hopSpeed, allowed), Math.random() / 2000);
            if (c.sinceBoostVelocity <= 20) c.eventSpeed(e, hopSpeed * 2);
            if (c.p.isInWater()) c.eventSpeed(e, 0.4);
            if (c.speedPotion() > 0) {
                c.eventSpeed(e, 0.93 * Math.max(hopSpeed, allowed), 1);
                if (c.p.collidedHorizontally) hopSpeed = allowed;
                if (c.sinceBoostVelocity <= 20) c.eventSpeed(e, hopSpeed * 2);
            }
        } else if ("yPort".equals(type())) {
            c.diagonal(false);
            if (c.jumpHeld && c.ground()) c.vertical(0.42F);
            if (!c.jumpHeld && c.airTicks < 2) {
                bucket();
                c.strafe(c.speedPotion() > 0 ? 0.179 * c.speedPotion() + 0.46 : 0.4645);
                if (c.ground()) {
                    c.vertical(0);
                    c.strafe(c.speedPotion() > 0 ? 0.092 * c.speedPotion() + 0.55 : 0.558);
                }
            } else if (c.speedPotion() > 0) c.strafe(0.04 * c.speedPotion() + 0.41);
            else c.eventSpeed(e, 0.41);
            c.diagonal(false);
        }
    }
    @Override public void move(EventMove e) {
        if (!c.moving() || !"LowHop".equals(type())) return;
        if (c.ground()) { e.setY(0.42F); c.strafe(0.69F + c.speedPotion() * 0.1); c.vertical(0); }
        else c.strafe(0.41F + c.speedPotion() * 0.055);
        if (c.sinceBoostVelocity <= 20) c.strafe(1 + c.speedPotion() * 0.055);
        c.p.setSprinting(true);
        c.p.isAirBorne = true;
    }
    // Attack counters/nextActionTick in the reference do not affect movement.
}
