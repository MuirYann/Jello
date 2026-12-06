package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

/**
 * Version-independent placement state and rotation math used by BlockFly.
 * Behaviour reference: LiquidBounce's ModuleScaffold, ScaffoldTechnique and BlockPosOffsets,
 * revision 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335 (CCBlueX).
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
public final class ScaffoldPlacementState {
    private int groundedY;
    private int tick;
    private int nextPlacementTick;
    private int lastPlacementTick = Integer.MIN_VALUE;

    public void reset(double playerY) {
        groundedY = floor(playerY) - 1;
        tick = nextPlacementTick = 0;
        lastPlacementTick = Integer.MIN_VALUE;
    }

    public void tick(double playerY, boolean grounded) {
        ++tick;
        if (grounded) {
            groundedY = floor(playerY) - 1;
        }
    }

    public int placementY(double playerY, double verticalMotion, String sameY, boolean jumpHeld) {
        boolean hold = "On".equals(sameY) || "JumpKey".equals(sameY) && !jumpHeld
                || "Falling".equals(sameY) && verticalMotion < 0.2D;
        return hold ? groundedY : floor(playerY) - 1;
    }

    public boolean ready() {
        return tick != lastPlacementTick && tick >= nextPlacementTick;
    }

    public void placed(int delayTicks) {
        lastPlacementTick = tick;
        nextPlacementTick = tick + Math.max(1, Math.min(40, delayTicks));
    }

    /** Distance to the movement line, then distance to the player, as in ScaffoldTechnique. */
    public static double positionScore(double x, double y, double z, double originX, double originY,
                                       double originZ, double directionX, double directionZ) {
        double dx = x - originX;
        double dy = y - originY;
        double dz = z - originZ;
        double lengthSquared = directionX * directionX + directionZ * directionZ;
        double lineDistance = lengthSquared < 1.0E-10D ? dx * dx + dz * dz
                : Math.pow(dx * directionZ - dz * directionX, 2.0D) / lengthSquared;
        return lineDistance * 100.0D + dx * dx + dy * dy + dz * dz;
    }

    /**
     * Horizontal cells crossed by the camera's lookahead ray, including both side cells at a corner.
     * Walking the grid from the actual fractional position avoids truncation gaps and keeps diagonal
     * expansion connected through horizontal faces. Values are absolute block X/Z coordinates.
     */
    public static int[][] expandPath(double originX, double originZ, float cameraYaw, int distance) {
        if (!Float.isFinite(cameraYaw)) {
            return new int[][]{{floor(originX), floor(originZ)}};
        }
        double angle = Math.toRadians(cameraYaw);
        return expandPath(originX, originZ, -Math.sin(angle), Math.cos(angle), distance);
    }

    /** Horizontal cells crossed by a unit movement vector, including both cells at a corner. */
    public static int[][] expandPath(double originX, double originZ, double directionX, double directionZ, int distance) {
        int x = floor(originX);
        int z = floor(originZ);
        java.util.List<int[]> cells = new java.util.ArrayList<>();
        cells.add(new int[]{x, z});
        if (!Double.isFinite(originX) || !Double.isFinite(originZ) || !Double.isFinite(directionX)
                || !Double.isFinite(directionZ) || distance <= 0) {
            return cells.toArray(new int[0][]);
        }
        double length = Math.hypot(directionX, directionZ);
        if (length < 1.0E-10D) return cells.toArray(new int[0][]);
        double dx = directionX / length;
        double dz = directionZ / length;
        int stepX = Math.abs(dx) < 1.0E-10D ? 0 : dx > 0D ? 1 : -1;
        int stepZ = Math.abs(dz) < 1.0E-10D ? 0 : dz > 0D ? 1 : -1;
        double strideX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1D / dx);
        double strideZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1D / dz);
        double nextX = stepX == 0 ? Double.POSITIVE_INFINITY : (x + (stepX > 0 ? 1D : 0D) - originX) / dx;
        double nextZ = stepZ == 0 ? Double.POSITIVE_INFINITY : (z + (stepZ > 0 ? 1D : 0D) - originZ) / dz;
        while (Math.min(nextX, nextZ) <= distance + 1.0E-9D) {
            if (Math.abs(nextX - nextZ) < 1.0E-9D) {
                cells.add(new int[]{x + stepX, z});
                cells.add(new int[]{x, z + stepZ});
                x += stepX;
                z += stepZ;
                cells.add(new int[]{x, z});
                nextX += strideX;
                nextZ += strideZ;
            } else if (nextX < nextZ) {
                x += stepX;
                cells.add(new int[]{x, z});
                nextX += strideX;
            } else {
                z += stepZ;
                cells.add(new int[]{x, z});
                nextZ += strideZ;
            }
        }
        return cells.toArray(new int[0][]);
    }

    public static float[] limitRotation(float yaw, float pitch, float targetYaw, float targetPitch,
                                        float maxChange, double sensitivity) {
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch) || !Float.isFinite(targetYaw)
                || !Float.isFinite(targetPitch) || !Float.isFinite(maxChange) || maxChange <= 0F) {
            return new float[]{yaw, pitch};
        }
        float currentPitch = Math.max(-90F, Math.min(90F, pitch));
        double deltaYaw = wrap(targetYaw - yaw);
        double deltaPitch = Math.max(-90F, Math.min(90F, targetPitch)) - currentPitch;
        double length = Math.hypot(deltaYaw, deltaPitch);
        double scale = length > maxChange ? maxChange / length : 1D;
        double boundedSensitivity = Double.isFinite(sensitivity) ? Math.max(0D, Math.min(1D, sensitivity)) : 0.5D;
        double step = Math.pow(boundedSensitivity * 0.6D + 0.2D, 3D) * 1.2D;
        long yawSteps = Math.round(deltaYaw * scale / step);
        long pitchSteps = Math.round(deltaPitch * scale / step);
        pitchSteps = Math.max((long) Math.ceil((-90D - currentPitch) / step),
                Math.min((long) Math.floor((90D - currentPitch) / step), pitchSteps));
        // Rounding to mouse steps may exceed the angular budget. Remove whole steps, preserving both constraints.
        while (Math.hypot(yawSteps, pitchSteps) * step > maxChange) {
            if (Math.abs(yawSteps) >= Math.abs(pitchSteps)) yawSteps -= Long.signum(yawSteps);
            else pitchSteps -= Long.signum(pitchSteps);
        }
        return new float[]{(float) (yaw + yawSteps * step), (float) (currentPitch + pitchSteps * step)};
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private static float wrap(float angle) {
        angle %= 360.0F;
        if (angle >= 180.0F) angle -= 360.0F;
        if (angle < -180.0F) angle += 360.0F;
        return angle;
    }
}
