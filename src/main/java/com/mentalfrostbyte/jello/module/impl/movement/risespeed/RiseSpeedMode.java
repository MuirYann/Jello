package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.player.movement.*;

/** These objects are deliberately NOT Modules and are never registered on EventBus. */
public abstract class RiseSpeedMode {
    protected final RiseSpeedContext c;
    protected RiseSpeedMode(RiseSpeedContext context) { this.c = context; }
    public void enable() { }
    public void disable(boolean live) { }
    public void update() { }
    public void input(EventMoveInput e) { }
    public void jump(EventJump e) { }
    public void strafe(EventMoveFlying e) { }
    public void move(EventMove e) { }
    public void postStrafe() { }
    public void motion(EventMotion e) { }
    public void receive(EventReceivePacket e) { }
    public void send(EventSendPacket e) { }
    public void teleport() { }
    public void step(EventStep e) { }
    public boolean cancelPush() { return false; }
}
