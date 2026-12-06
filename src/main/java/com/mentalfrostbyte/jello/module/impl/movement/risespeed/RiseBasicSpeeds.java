package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.jello.event.impl.player.movement.*;
import net.minecraft.network.play.client.CPlayerPacket;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;

/* Each class below ports the correspondingly named speed subtree source. Empty
 * listeners and unused source computations are intentionally omitted. */
final class VanillaSpeed extends RiseSpeedMode {
    VanillaSpeed(RiseSpeedContext c) { super(c); }
    @Override public void strafe(EventMoveFlying e) {
        if (c.moving() && c.ground()) c.jump();
        c.eventSpeed(e, c.number("Vanilla Speed"));
    }
}

final class StrafeSpeed extends RiseSpeedMode {
    StrafeSpeed(RiseSpeedContext c) { super(c); }
    @Override public void input(EventMoveInput e) { e.jumping = false; }
    @Override public void strafe(EventMoveFlying e) {
        if (!c.moving()) { c.stop(); return; }
        if (c.ground()) c.jump();
        if (c.bool("Strafe Hurt Boost") && c.p.hurtTime == 9) c.strafe(c.number("Strafe Boost Speed"));
        c.strafe();
    }
}

final class KoksCraftSpeed extends RiseSpeedMode {
    private int jumps;
    KoksCraftSpeed(RiseSpeedContext c) { super(c); }
    @Override public void motion(EventMotion e) {
        if (!e.isPre()) return;
        if (c.ground()) {
            if (c.p.hurtTime == 0) c.strafe(c.allowed() * 0.99);
            c.jump();
            jumps++;
        }
        if (c.airTicks == 1 && c.p.hurtTime == 0)
            c.vertical(RiseSpeedMath.predictedMotion(c.y(), jumps % 2 == 0 ? 2 : 4));
    }
}

final class LegitSpeed extends RiseSpeedMode {
    LegitSpeed(RiseSpeedContext c) { super(c); }
    @Override public void update() {
        if ("Rotate (Fully Legit)".equals(c.choice("Legit Rotation Exploit"))) {
            if (!c.module("KillAura") && !c.ground() && c.sideways == 0 && c.sinceTeleport > 5)
                c.rotate(c.p.rotationYaw + 45);
        } else if ("Speed Equivalent".equals(c.choice("Legit Rotation Exploit"))) c.diagonal(true);
        if (c.bool("Legit No Jump Delay")) c.p.jumpTicks = 0;
        if (c.bool("Legit CPU SpeedUp")) c.timer(1.004F); else c.releaseTimer();
    }
    @Override public void strafe(EventMoveFlying e) {
        ProtocolVersion target = c.network.getTargetProtocolVersion();
        if (target.newerThanOrEqualTo(ProtocolVersion.v1_19_4)
                && target.olderThan(ProtocolVersion.v1_21_2) && c.sinceVelocity > 2 && c.sinceTeleport > 2) c.accelerate(1E-5);
        if (c.ground() && c.moving() && c.jumpHeld && !c.p.isInWater()) c.jump();
        // Source PacketSend listener merely reads sprinting: no packet rewrite.
    }
}

final class PolarSpeed extends RiseSpeedMode {
    PolarSpeed(RiseSpeedContext c) { super(c); }
    @Override public void update() {
        c.timer(1.009F);
        // Source only calls RotationComponent.bd(), a boolean getter, and discards its return.
    }
    @Override public void strafe(EventMoveFlying e) {
        if (c.airTicks == 5 && c.jumps % 2 != 0) c.vertical(c.y() - 0.03);
        if (c.ground()) c.jump();
        c.accelerate(0.002);
    }
}

final class TatakoSpeed extends RiseSpeedMode {
    TatakoSpeed(RiseSpeedContext c) { super(c); }
    @Override public void update() { if (c.moving()) c.rotate(c.direction()); }
    @Override public void strafe(EventMoveFlying e) {
        if (c.moving() && c.ground()) c.jump();
        if (c.ground()) { c.accelerate(0.005); c.partial(95); }
        if (c.airTicks == 1) c.partial(60);
        c.partial(c.airTicks == 2 ? 50 : 1);
        if (c.airTicks == 1) c.vertical(RiseSpeedMath.predictedMotion(c.y() + 0.12, 2));
        if (c.delta() < 0.005) c.strafe();
        c.accelerate(8E-4);
        c.diagonal(false);
    }
}

final class MatrixSpeed extends RiseSpeedMode {
    private int ticksSinceSneak;
    MatrixSpeed(RiseSpeedContext c) { super(c); }
    @Override public void jump(EventJump e) { ticksSinceSneak++; }
    @Override public void input(EventMoveInput e) { e.sneaking = false; e.jumping = true; }
    @Override public void strafe(EventMoveFlying e) {
        if (c.p.getPosY() % 0.015625 == 0 || c.speed() < 0.2) c.strafe();
        if (c.speed() < 0.195 && !c.p.isHandActive()) c.strafe(0.195);
        if (c.ground()) { c.scale(1.001); c.strafe(); }
        if (c.sinceVelocity > 1) c.vertical(c.y() - 0.00348);
        if (c.airTicks == 1 || c.collision(c.y())) c.partial(65);
        if (c.sinceVelocity < 12) c.strafe();
        c.diagonal(true);
        if (c.sneakHeld) {
            ticksSinceSneak = 0;
            c.strafe(0.07);
            c.timer((float)c.number("Matrix Sneak Timer"));
        } else {
            // Source never restores its sneak timer here; restore deliberately to
            // avoid leaving a 30x timer active after the user releases sneak.
            c.releaseTimer();
            if (++ticksSinceSneak == 1) {
                c.noEvent(new CPlayerPacket.PositionRotationPacket(c.p.getPosX(), c.p.getPosY(), c.p.getPosZ(), c.p.rotationYaw, c.p.rotationPitch, false));
                c.noEvent(new CPlayerPacket.PositionPacket(c.p.getPosX(), c.p.getPosY(), c.p.getPosZ(), false));
                c.noEvent(new CPlayerPacket.PositionRotationPacket(c.p.getPosX(), c.p.getPosY(), c.p.getPosZ(), c.p.rotationYaw, c.p.rotationPitch, false));
            }
        }
    }
    @Override public void motion(EventMotion e) {
        if (e.isPre() && c.ground() && !c.p.isHandActive()) c.jump();
    }
}

final class MineMenClubSpeed extends RiseSpeedMode {
    MineMenClubSpeed(RiseSpeedContext c) { super(c); }
    @Override public void move(EventMove e) {
        if (c.sinceVelocity <= 8) return;
        if (c.ground() || c.turn() < 90) c.strafe();
        else if (c.bool("MineMenClub More Strafing")) c.strafe(c.speed() * 0.7);
    }
    @Override public void motion(EventMotion e) { if (e.isPre() && c.ground()) c.jump(); }
    // Source roundToGround's return and velocity captures are never consumed;
    // its Strafe listener is empty and simulateStrafe is never called.
}

final class OldNCPYPortSpeed extends RiseSpeedMode {
    private int stage;
    private double speed, lastDistance;
    OldNCPYPortSpeed(RiseSpeedContext c) { super(c); }
    @Override public void enable() { stage = 2; speed = 0.2873; }
    @Override public void input(EventMoveInput e) { e.jumping = false; }
    @Override public void jump(EventJump e) { e.vector.y = 0.4F; }
    @Override public void motion(EventMotion e) {
        if (!e.isPre()) return;
        lastDistance = Math.hypot(c.p.getPosX() - c.p.lastTickPosX, c.p.getPosZ() - c.p.lastTickPosZ);
        if (stage == 3) e.setY(e.getY() + 0.4);
    }
    @Override public void strafe(EventMoveFlying e) {
        switch (stage) {
            case 2 -> { speed *= 2.14; stage = 3; }
            case 3 -> { stage = 2; speed = lastDistance - 0.66 * (lastDistance - 0.2873); }
            default -> {
                if (c.collision(c.y()) || c.p.collidedVertically) stage = 1;
                speed = lastDistance - lastDistance / 159;
            }
        }
        if (c.p.collidedHorizontally) speed = 0.2873;
        if (c.airTicks == 1 && c.sinceTeleport > 2) speed = 0.3873;
        if (!c.ground()) stage++;
        c.eventSpeed(e, speed);
        c.diagonal(false);
        // Smooth Camera is declared but never read by the reference.
    }
}
