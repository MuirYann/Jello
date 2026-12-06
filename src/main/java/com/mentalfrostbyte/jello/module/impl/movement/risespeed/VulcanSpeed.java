package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.jello.event.impl.player.movement.*;
import net.minecraft.item.BlockItem;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.util.math.BlockPos;

final class VulcanSpeed extends RiseSpeedMode {
    private int nextPlaceTick, stage;
    private double yOffset;
    VulcanSpeed(RiseSpeedContext c) { super(c); }
    private String type() { return c.choice("Vulcan Mode"); }
    @Override public void input(EventMoveInput e) { if ("BHop".equals(type())) e.jumping = false; }
    @Override public void step(EventStep e) { if ("BHop".equals(type())) c.strafe(0.22); }
    @Override public void motion(EventMotion e) {
        if (!e.isPre()) return;
        if (c.sinceVelocity < 2) {
            c.scale(1.4);
            if (c.moving()) c.strafe(); else c.scale(-1);
            // Source's nested ae==2 branch inside ae<2 is unreachable.
        }
        if ("BHop".equals(type())) {
            if (c.airTicks == 0 || c.airTicks == 1 || c.airTicks == 2 || c.airTicks == 4) c.strafe();
            if (c.airTicks == 5) { c.p.setOnGround(true); c.strafe(); e.setOnGround(true); }
        } else if ("Ground".equals(type())) {
            if (c.p.movementInput.jump) c.scale(0.75);
            if (c.ground() && c.moving()) {
                boolean effect = c.speedPotion() >= 2;
                double speed;
                switch (stage) {
                    case 1 -> { yOffset = 0.58F; speed = effect ? c.speed() + 0.2 : 0.487; e.setOnGround(true); }
                    case 2 -> { speed = effect ? c.speed() * 0.71 : 0.197; yOffset -= 0.0784F; e.setOnGround(false); }
                    default -> { stage = 0; speed = c.speed() / (effect ? 0.64 : 0.58); e.setOnGround(true); }
                }
                c.p.setOnGround(true);
                c.strafe(speed); stage++;
                e.setY(e.getY() + yOffset);
                c.diagonal(false);
            } else { c.strafe(); stage = 0; }
        }
    }
    @Override public void postStrafe() {
        if (!"Use Disabler".equals(type())) return;
        if (c.ground()) c.vertical(0.42F);
        boolean late = c.airTicks == 11;
        double speed = switch (c.speedPotion()) {
            case 0 -> late ? 0.3225 : c.ground() ? 0.6505 : 0.36;
            case 1 -> late ? 0.3975 : c.ground() ? 0.7255 : 0.4275;
            default -> late ? 0.4725 : c.ground() ? 0.8005 : 0.495;
        };
        c.strafe(speed);
        // This name describes Rise's profile; it does not install a Disabler.
    }
    @Override public void update() {
        if ("Yport".equals(type()) && (c.airTicks == 0 || c.airTicks == 2 || c.airTicks == 3)) c.strafe();
    }
    @Override public void strafe(EventMoveFlying e) {
        if (!c.moving()) return;
        switch (type()) {
            case "Yport" -> {
                c.strafe();
                if (c.airTicks == 1) c.vertical(-0.15);
                if (c.airTicks == 2) c.vertical(-0.3);
                if (c.ground()) c.jump();
                if (c.airTicks == 1 && c.sinceVelocity > 11) c.strafe(c.speedPotion() > 0 ? 0.05 * c.speedPotion() + 0.308 : 0.3035);
                c.diagonal(false);
            }
            case "Lowhop" -> {
                if (c.speed() < 0.22) c.strafe(0.22);
                if (c.delta() < 0.022) c.strafe();
                switch (c.airTicks) {
                    case 0 -> { c.jump(); c.strafe(c.sinceVelocity > 11 ? 0.485 + c.speedPotion() * 0.06 : c.speed()); }
                    case 1 -> c.strafe();
                    case 2 -> { if (c.jumps % 4 != 1 && !c.p.collidedVertically) c.vertical(RiseSpeedMath.predictedMotion(c.y(), 2)); }
                    case 4 -> { if (c.jumps % 4 == 1 || c.p.collidedVertically) c.vertical(RiseSpeedMath.predictedMotion(c.y(), 4)); }
                    case 5 -> { if (c.jumps % 4 == 1) c.strafe(); }
                    case 8 -> c.strafe();
                }
                if (!c.air(c.y())) c.strafe();
                correctSpeed();
            }
            case "BHop" -> {
                if (c.speed() < 0.22) c.strafe(0.22);
                if (c.delta() < 0.022) c.strafe();
                switch (c.airTicks) {
                    case 0 -> {
                        if (c.speedPotion() == 0 && c.sinceVelocity > 30) c.scale(0.985);
                        if (!c.air(c.y())) c.jump();
                        // Reference compares speed<487.0, not .487; preserve it.
                        c.strafe(c.speed() < 487 && c.sinceVelocity > 10 ? 0.487 : c.speed());
                    }
                    case 1 -> { if (c.speed() < 0.3355 && c.sinceVelocity > 10) c.strafe(0.3355); else c.strafe(); }
                    case 5 -> { if (c.sinceVelocity > 10) c.strafe(0.27); if (!c.air(1)) c.vertical(0.003); }
                    case 9 -> { if (!c.air(c.y())) c.strafe(); if (c.speed() < 0.299) c.strafe(0.299); c.vertical(-0.8); }
                    case 10 -> c.vertical(-10);
                }
                correctSpeed();
                c.diagonal(true);
            }
            case "Funny" -> funny();
        }
    }
    private void funny() {
        int slot = -1;
        for (int i = 0; i < 9; i++) if (c.p.inventory.getStackInSlot(i).getItem() instanceof BlockItem) { slot = i; break; }
        if (slot < 0 || c.p.isHandActive() || c.mc.playerController.getIsHittingBlock()) return;
        // Native use-on references a hand, not a supplied fake stack. Change the
        // server slot temporarily, then restore it in the same ordered sequence.
        if (nextPlaceTick < c.p.ticksExisted) {
            nextPlaceTick = c.p.ticksExisted + 2;
            int selected = c.p.inventory.currentItem;
            if (slot != selected) c.send(new CHeldItemChangePacket(slot));
            try { c.useBlock(new BlockPos(c.p.getPositionVec()).down(), 0, 0); }
            finally { if (slot != selected) c.send(new CHeldItemChangePacket(selected)); }
        }
        int potion = c.speedPotion();
        switch (c.airTicks) {
            case 0 -> { c.strafe(potion == 0 ? 0.55 : potion == 1 ? 0.54 : 0.67); c.vertical(0.2F); }
            case 1 -> { c.vertical(-0.0784000015258789); c.strafe(potion == 0 ? 0.43 : potion == 1 ? 0.49 : 0.57); }
            case 2 -> c.strafe(potion == 0 ? 0.37 : potion == 1 ? 0.44 : 0.47);
        }
    }
    private void correctSpeed() {
        // Keep the source's suspicious absolute-position*1e6 calculation visible;
        // it almost always suppresses the final strafe, and is not a new boost.
        double delta = (c.p.lastTickPosX - c.p.getPosX()) * 0.91F;
        double x = c.p.getPosZ() * 1000000, z = c.p.getPosX() * 1000000;
        boolean skip = Math.hypot(x - delta, z - delta) / 1.3 - 0.026 > 0.0075
                && Math.hypot(x, z) > 0.25 && c.airTicks > 2;
        if (!skip) c.strafe();
    }
    @Override public void disable(boolean live) {
        if (live && "Ground".equals(type())) c.strafe(c.allowed() * 0.6 - 0.02);
    }
}
