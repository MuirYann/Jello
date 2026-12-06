package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.player.movement.*;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.util.math.BlockPos;

final class WatchdogSpeed extends RiseSpeedMode {
    private boolean suppress, onIce, uneven, glide, verticallyBlocked;
    private int collisionExpire;
    WatchdogSpeed(RiseSpeedContext c) { super(c); }
    private String type() { return c.choice("Watchdog Mode"); }
    private boolean low() { return "Low Strafe".equals(type()); }
    @Override public void enable() { suppress = c.airTicks > 2; }
    @Override public void input(EventMoveInput e) { e.jumping = false; }
    @Override public void receive(EventReceivePacket e) {
        if (low() && !c.module("AntiKnockback") && c.airTicks >= 1 && c.airTicks <= 3
                && e.packet instanceof SEntityVelocityPacket velocity && velocity.getEntityID() == c.p.getEntityId()) e.cancelled = true;
    }
    @Override public void motion(EventMotion e) {
        if (!e.isPre()) return;
        if (c.moving()) {
            if (c.sinceVelocity < 10 && c.bool("Watchdog Damage Strafe") || c.sinceVelocity == 1) c.strafe();
        } else if (c.sinceVelocity == 1) c.scale(-1);
        if (c.p.collidedHorizontally || c.sinceTeleport < 2) collisionExpire = c.p.ticksExisted + 9;
        if (c.p.ticksExisted > collisionExpire) verticallyBlocked = false;
        if (c.block(-1) == Blocks.ICE || c.block(-1) == Blocks.PACKED_ICE) onIce = true;
        else if (c.airTicks > 1) onIce = false;
        if (c.ground()) { glide = false; uneven = Math.abs(e.getY() - Math.round(e.getY())) > 0.0325; }
        if (c.collision(c.y())) suppress = false;
        if (c.p.collidedVertically && !c.ground() && low() && c.collision(2)) suppress = true;
        if (c.web()) { c.vertical(-0.0784000015258789); c.strafe(c.allowed() * (c.speedPotion() >= 2 ? 4 : c.speedPotion() == 1 ? 3.8 : 3.1)); }
    }
    @Override public void jump(EventJump e) {
        if (c.p.isInLava() || c.web()) e.cancelled = true;
        if (low() && c.bool("Watchdog Alternate Motion")) e.vector.y = 0.42001F;
    }
    @Override public void strafe(EventMoveFlying e) {
        if (!c.moving()) return;
        boolean recent = c.p.ticksExisted <= collisionExpire;
        boolean damage = c.bool("Watchdog Damage Boost"), air = c.bool("Watchdog Air Strafe");
        boolean always = c.bool("Watchdog Always Glide Strafe"), damageStrafe = c.bool("Watchdog Damage Strafe");
        if (c.module("BlockFly") && c.jumpHeld && c.speedPotion() > 0) collisionExpire = c.p.ticksExisted + 8;
        if (c.sinceVelocity < 2 && damageStrafe && !"Strafe".equals(type())) suppress = true;
        if (c.sinceVelocity < 20 && damageStrafe) c.partial(100);
        if (c.ground()) {
            double groundSpeed = c.allowed();
            if (recent) groundSpeed = c.speedPotion() > 0 ? 0.29 : c.base();
            if (!low() || !damage || c.sinceVelocity > 5 || c.speed() < groundSpeed) c.strafe(groundSpeed);
            c.jump();
        }
        int tick = c.airTicks, potion = c.speedPotion();
        if ("Strafe".equals(type())) {
            if (tick == 1 && !suppress && !recent) c.strafe(potion >= 2 ? 0.48 : potion == 1 ? 0.4 : 0.33);
            if (tick == 8 && c.collision(c.y() * 4.7)) c.scale(1.001);
            if (tick == 9 && c.collision(c.y() * 3.5) && !suppress) { c.scale(1.003); if (always || c.turn() >= 2 && c.turn() <= 90) { c.vertical(c.y() + 0.075); c.strafe(); } }
            if (tick == 10 && c.collision(c.y() * 2) && !suppress && !recent) { c.scale(1.005); if (always) c.strafe(Math.max(c.speed(), c.allowed())); }
            if (tick == 11 && c.collision(c.y())) c.strafe(potion >= 2 ? 0.45 : potion == 1 ? 0.375 : 0.31);
            if (c.delta() < 0.0125 && c.bool("Watchdog Friction Override")) c.strafe();
            c.diagonal(true);
            if (c.speed() < 0.125) c.strafe(0.125);
        } else if ("NCP Strafe".equals(type())) {
            if (!suppress) {
                if (tick == 1) { c.strafe(potion >= 2 ? 0.48 : potion == 1 ? 0.4 : 0.334); c.vertical(c.y() + 0.03F); c.diagonal(false); }
                if (tick == 2) { c.partial(25); c.diagonal(true); c.vertical(c.y() - 0.005F); }
                if (tick == 3) { c.diagonal(true); c.vertical(c.y() - 0.04F); }
                if (tick == 4 && (c.sinceVelocity > 1 || damage)) { c.diagonal(true); c.vertical(c.y() - 0.05F); }
                if (tick == 5) c.diagonal(true);
                if ((tick == 6 || tick == 7) && c.sinceVelocity > 10 && damageStrafe) { c.diagonal(true); c.scale(tick == 7 && potion > 0 ? 1.008 : 1.01); }
                if (tick == 8 && c.collision(c.y() * 3) && always) { c.vertical(c.y() + 0.075F); c.strafe(); }
                if (tick == 9 && c.collision(c.y() * 3) && always) c.strafe();
                if (c.collision(c.y())) c.strafe(potion >= 2 ? 0.45 : potion == 1 ? 0.375 : 0.31);
            }
            if (c.speed() < 0.125) c.strafe(0.125);
            if (c.delta() <= 0.0125) c.strafe();
        } else {
            c.diagonal(true);
            if (tick == 1 && !suppress) {
                c.vertical(c.y() + 0.057F);
                double boost = potion >= 2 && !recent ? 0.4875 : potion == 1 && !recent ? 0.41 : 0.3325;
                if (!damage || c.sinceVelocity > 5 || c.speed() < boost) c.strafe(boost);
            }
            // Source air-tick-2 weighted average is identity, not extra acceleration.
            if (tick == 3 && !suppress) c.vertical(c.y() - 0.1309F);
            if (tick == 4 && !suppress) c.vertical(c.y() - 0.2);
            if (tick == 6 && !suppress && c.collision(c.y() * 3) && (always || c.turn() >= 5 && c.turn() <= 90)
                    && (!damage || c.sinceVelocity > 5 || c.speed() < c.allowed() * 0.994) && c.sinceVelocity > 1) {
                c.vertical(c.y() + 0.075);
                c.strafe();
                if (c.speed() < c.allowed() && !recent && !c.module("BlockFly")) c.strafe(potion > 0 ? c.allowed() * 0.994 : c.allowed() - 0.05);
            }
            if (tick < 7 && c.collision(c.y()) && potion > 0 && !uneven) { verticallyBlocked = true; collisionExpire = c.p.ticksExisted + 9; }
            if (tick == 7 && !suppress && c.collision(c.y() * 2) && !c.module("BlockFly") && c.sinceVelocity > 1
                    && (!damage || c.sinceVelocity > 5 || c.speed() < c.allowed() * 1.1)) c.strafe(always ? c.speed() : c.allowed() * 1.1);
            if (c.collision(c.y()) && c.sinceVelocity > 1 && !suppress && tick > 5 && !glide
                    && (!damage || c.sinceVelocity > 5 || c.speed() < c.allowed() * 1.095)) {
                c.strafe(c.bool("Watchdog UHC Mode") || tick <= 6 ? c.allowed() : c.allowed() * (potion >= 2 ? 1.093 : 1.095));
                glide = true;
            }
            if (c.delta() < 0.0125) c.strafe();
            if (c.speed() < 0.1245 && c.bool("Watchdog Friction Override")) c.strafe(0.1245);
            if (tick > 1 && !c.p.collidedHorizontally) c.accelerate(9E-4);
        }
        if (onIce && !suppress && c.speed() < (potion > 0 ? 0.55 : 0.45)) {
            if (c.ground()) c.scale(1.45);
            if (c.block(c.y()) == Blocks.ICE || c.block(c.y()) == Blocks.PACKED_ICE) c.scale(1.01);
            if (tick == 1) c.scale(1.15);
            if (tick > 1 && low()) c.scale(1.015);
        }
        if (low() && c.bool("Watchdog Friction Full Disabler") && c.turn() < 5 && (!verticallyBlocked || tick > 2 && tick < 6)
                && !(c.jumpHeld && c.module("BlockFly")) && c.sinceTeleport > 10 && !suppress && c.sinceVelocity > 1
                && c.speed() < c.base() - 0.0323 && tick < 18) c.eventSpeed(e, c.base() - (potion > 0 ? 0.003 : 0.001));
    }
    @Override public void postStrafe() {
        if (!(c.sinceVelocity > 1 || !c.bool("Watchdog Damage Boost") && c.airTicks < 12) || !c.bool("Watchdog Air Strafe")) return;
        if (c.turn() > 90) c.strafeYaw(c.speed(), c.angle() - 180);
        else if (c.bool("Watchdog Damage Strafe") && c.sinceVelocity > 20) c.partial(75);
    }
    // Empty Move/AABB listeners, debug chat and foreign Scaffold tower globals
    // are excluded. GUI-key deferred toggling depends on Rise's unavailable key
    // interception API; normal parent toggling performs immediate full cleanup.
}

final class Watchdog6TickSpeed extends RiseSpeedMode {
    private int ticks;
    private boolean stairs;
    Watchdog6TickSpeed(RiseSpeedContext c) { super(c); }
    @Override public void enable() { if (!c.ground()) c.owner.setState(false); else c.jump(); }
    @Override public void input(EventMoveInput e) { if (ticks > 7 && ticks < 23) e.jumping = false; }
    @Override public void move(EventMove e) { if (ticks > 7 && ticks < 23) { e.setX(0); e.setZ(0); } }
    @Override public void motion(EventMotion e) {
        if (!e.isPre()) return;
        ticks++;
        if (c.ground()) {
            if (ticks < 23 && ticks > 3) { e.setY(e.getY() + (ticks % 2 != 0 ? 0.296875 : 0.001)); e.setOnGround(false); }
            else if (ticks >= 23) e.setY(e.getY() + 0.001);
        }
    }
    @Override public void jump(EventJump e) { e.vector.y = ticks >= 23 && !stairs && c.sinceCollision >= 6 ? 0.4F : 0.42F; }
    @Override public void strafe(EventMoveFlying e) {
        if (c.ground()) stairs = false;
        var box = c.p.getBoundingBox();
        for (double x = box.minX; x < box.maxX; x += 0.3) for (double z = box.minZ; z < box.maxZ; z += 0.3)
            if (c.world.getBlockState(new BlockPos(x, box.minY - 0.05, z)).getBlock() instanceof StairsBlock) stairs = true;
        if (c.p.hurtTime == 9 && ticks < 23) ticks = 23;
        if (ticks > 24 && !stairs && c.sinceCollision > 5) {
            switch (c.airTicks) {
                case 0 -> { c.strafe(c.allowed() - (ticks <= 48 ? 0.01 : 0)); if (c.ground()) c.jump(); }
                case 1 -> { c.strafe(c.speedPotion() >= 2 ? 0.48 : c.speedPotion() == 1 ? 0.405 : 0.33); c.vertical(0.31); }
                case 2 -> { if (c.speedPotion() > 0) c.scale(1.005); c.vertical(c.y() - 0.11); }
                case 3 -> c.vertical(c.y() - 0.22);
                case 4 -> { if (c.speedPotion() == 0) c.scale(1.005); else if (ticks > 66) c.scale(1.01); }
                case 5 -> { if (c.collision(c.y() * 2)) { c.vertical(c.y() + 0.085); if (c.speedPotion() > 0 && ticks > 66) c.strafe(c.allowed() * 1.069); else if (c.speedPotion() == 0) c.strafe(); } }
            }
            if (c.collision(c.y())) { if (c.speedPotion() > 0 && ticks > 66) c.strafe(c.allowed() * 1.059); else if (c.speedPotion() == 0) c.strafe(); }
            c.step(0.2F);
            if (c.speed() < 0.125) c.strafe(0.125);
            if (c.turn() > 40 && c.speedPotion() > 0) c.scale(0.74);
        }
        if (ticks < 8 || stairs || c.sinceCollision < 6) {
            if (c.ground()) { c.jump(); c.strafe(c.speedPotion() == 0 ? c.allowed() - 0.01 : 0.26); }
            if (c.speed() < 0.125) c.strafe(0.125);
            if (c.airTicks == 1) { c.strafe(); c.vertical(c.y() + 0.057F); }
            if (c.airTicks == 3) c.vertical(c.y() - 0.1309F);
            if (c.airTicks == 4) c.vertical(c.y() - 0.2);
        }
        if (ticks == 24) c.strafe(0.125);
    }
    @Override public void postStrafe() { if (c.turn() > 90) c.strafeYaw(c.speed(), c.angle() - 180); }
    @Override public void disable(boolean live) { if (live && c.ground()) c.stop(); }
}
