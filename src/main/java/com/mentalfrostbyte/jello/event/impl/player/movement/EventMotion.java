package com.mentalfrostbyte.jello.event.impl.player.movement;

import com.mentalfrostbyte.jello.event.CancellableEvent;

import java.util.ArrayList;
import java.util.List;

public class EventMotion extends CancellableEvent {
    public static float _prevYaw;
    public static float _prevPitch;
    public static float _yaw;
    public static float _pitch;
    public boolean pre;
    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;
    private boolean onGround;
    private boolean moving;
    private boolean movementSubmitted;
    private double submittedX, submittedY, submittedZ;
    private float submittedYaw, submittedPitch;

    /** An accepted packet (or an unchanged, previously submitted pose) establishes this view. */
    public void setSubmittedMovement(double x, double y, double z, float yaw, float pitch) {
        this.movementSubmitted = Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Float.isFinite(yaw) && Float.isFinite(pitch) && y != -999.0D;
        this.submittedX = x;
        this.submittedY = y;
        this.submittedZ = z;
        this.submittedYaw = yaw;
        this.submittedPitch = pitch;
    }

    public boolean hasSubmittedMovement() { return movementSubmitted; }
    public double getSubmittedX() { return submittedX; }
    public double getSubmittedY() { return submittedY; }
    public double getSubmittedZ() { return submittedZ; }
    public float getSubmittedYaw() { return submittedYaw; }
    public float getSubmittedPitch() { return submittedPitch; }

    public EventMotion(double x, double y, double z, float yaw, float pitch, boolean onGround) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
        this.onGround = onGround;
        this.pre = true;
        this.moving = false;
    }

    public void postUpdate() {
        _yaw = _prevYaw;
        _pitch = _prevPitch;
        _prevYaw = this.yaw;
        _prevPitch = this.pitch;
        this.pre = false;
    }

    public boolean isMoving() {
        return this.moving;
    }

    public void setMoving(boolean moving) {
        this.moving = moving;
    }

    public double getX() {
        return this.x;
    }

    public void setX(double x) {
        this.x = x;
    }

    public double getY() {
        return this.y;
    }

    public void setY(double y) {
        this.y = y;
    }

    public double getZ() {
        return this.z;
    }

    public void setZ(double z) {
        this.z = z;
    }

    public float getYaw() {
        return this.yaw;
    }

    public void setYaw(float yaw) {
        this.yaw = yaw;
    }

    public float getPitch() {
        return this.pitch;
    }

    public void setPitch(float pitch) {
        this.pitch = pitch;
    }

    public boolean isOnGround() {
        return this.onGround;
    }

    public void setOnGround(boolean onGround) {
        this.onGround = onGround;
    }

    public boolean isPre() {
        return this.pre;
    }
}
