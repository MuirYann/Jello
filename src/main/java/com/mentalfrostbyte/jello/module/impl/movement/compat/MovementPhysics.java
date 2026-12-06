/*
 * Movement behavior adapted from LiquidBounce, Copyright (c) 2015-2026 CCBlueX.
 * Sources: utils/entity/EntityExtensions.kt (withStrafe), ModuleTargetStrafe.kt.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.compat;

/** Pure movement math local to the movement modules; no Minecraft or global utility state. */
public final class MovementPhysics {
    private MovementPhysics() {
    }

    public record Horizontal(double x, double z) {
        public double speed() {
            return Math.hypot(x, z);
        }
    }

    public static boolean moving(float forward, float sideways) {
        return forward != 0.0F || sideways != 0.0F;
    }

    /** Minecraft yaw: zero faces +Z; positive sideways input moves left. */
    public static Horizontal strafe(double x, double z, float yaw, float forward, float sideways,
                                    double speed, double strength) {
        if (!moving(forward, sideways)) {
            return new Horizontal(0.0, 0.0);
        }
        double length = Math.hypot(forward, sideways);
        double radians = Math.toRadians(yaw);
        double targetX = (sideways * Math.cos(radians) - forward * Math.sin(radians)) / length * speed;
        double targetZ = (forward * Math.cos(radians) + sideways * Math.sin(radians)) / length * speed;
        double clampedStrength = Math.max(0.0, Math.min(1.0, strength));
        return new Horizontal(x * (1.0 - clampedStrength) + targetX * clampedStrength,
                z * (1.0 - clampedStrength) + targetZ * clampedStrength);
    }

    public static double vertical(boolean jumping, boolean sneaking, double up, double down, double glide) {
        if (jumping == sneaking) {
            return glide;
        }
        return jumping ? up : -down;
    }

    public static Horizontal cap(double x, double z, double maximum) {
        double length = Math.hypot(x, z);
        if (length <= maximum || length == 0.0) {
            return new Horizontal(x, z);
        }
        return new Horizontal(x / length * maximum, z / length * maximum);
    }

    /** LiquidBounce's radial correction plus tangent, normalized to the existing movement speed. */
    public static Horizontal orbit(double relativeX, double relativeZ, double speed, double radius, int direction) {
        double distance = Math.hypot(relativeX, relativeZ);
        if (speed <= 0.0 || distance < 1.0E-6) {
            return new Horizontal(0.0, 0.0);
        }
        double yaw = Math.atan2(relativeZ, relativeX);
        double approach = Math.max(-speed, distance - radius);
        double x = Math.cos(yaw) * approach - Math.sin(yaw) * speed * direction;
        double z = Math.sin(yaw) * approach + Math.cos(yaw) * speed * direction;
        double length = Math.hypot(x, z);
        return length == 0.0 ? new Horizontal(0.0, 0.0)
                : new Horizontal(x / length * speed, z / length * speed);
    }
}
