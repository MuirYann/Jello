package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import net.minecraft.util.math.vector.Vector3d;

final class WatchdogPredictionSpeed extends RiseSpeedMode {
    private Vector3d saved;
    private boolean boostPending;
    WatchdogPredictionSpeed(RiseSpeedContext c) { super(c); }
    private void save() { saved = new Vector3d(c.p.getMotion().x, c.y(), c.p.getMotion().z); c.vertical(0); c.stop(); }
    private void restore(double subtract) {
        c.motion(RiseSpeedMath.trim(saved.x), RiseSpeedMath.trim(saved.y) - subtract, RiseSpeedMath.trim(saved.z));
        saved = null; boostPending = true;
    }
    @Override public void input(EventMoveInput e) { if (c.p.isInWater()) e.jumping = true; }
    @Override public void postStrafe() {
        if (c.ground() && c.moving() && !c.p.isInWater()) c.jump();
        if (c.airTicks == 5 && c.sinceVelocity > 7) save();
        else if (saved != null && c.sinceVelocity > 7 && c.airTicks == 6) { restore(0.02); c.accelerate(0.1); }
        else if (boostPending && c.sinceVelocity > 7 && !c.blocking() && c.airTicks == 7) {
            c.accelerate(0.06); boostPending = false;
        }
        if (c.p.isInWater()) {
            if ((c.airTicks - 1) % 3 == 0 && c.sinceVelocity > 1) save();
            else if (saved != null && c.sinceVelocity > 2) { restore(1E-14); c.accelerate(c.blocking() ? 0.063 : 0.087); }
            else if (boostPending && c.sinceVelocity > 2) { boostPending = false; c.accelerate(c.blocking() ? 0.063 : 0.086); }
        }
    }
    @Override public void disable(boolean live) {
        if (live && saved != null) c.motion(saved.x * 0.91F, saved.y, saved.z * 0.91F);
        saved = null; boostPending = false;
    }
    @Override public void teleport() { saved = null; boostPending = false; }
    // Source's Speed setting is never read; no decorative setting is exposed.
}
