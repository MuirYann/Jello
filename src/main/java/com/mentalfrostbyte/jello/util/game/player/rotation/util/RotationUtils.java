package com.mentalfrostbyte.jello.util.game.player.rotation.util;

import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.*;
import net.minecraft.util.math.vector.Vector3d;

import java.util.concurrent.ThreadLocalRandom;

public class RotationUtils {
    private static final Minecraft mc = Minecraft.getInstance();

       
                                                                                              
                                                                                               
                                                                                              
                                                                                     
       
    private static final double FACE_MARGIN_HORIZONTAL = 0.18;
    private static final double FACE_MARGIN_VERTICAL = 0.28;

    public static Rotation limitAngleChange(Rotation currentRotation, Rotation targetRotation, float horizontalSpeed, float verticalSpeed) {
        float yawDifference = getAngleDifference(currentRotation.yaw, targetRotation.yaw);
        float pitchDifference = getAngleDifference(currentRotation.pitch, targetRotation.pitch);

        return new Rotation(
                currentRotation.yaw + (yawDifference > horizontalSpeed ? horizontalSpeed : Math.max(yawDifference, -horizontalSpeed)),
                currentRotation.pitch + (pitchDifference > verticalSpeed ? verticalSpeed : Math.max(pitchDifference, -verticalSpeed))
        );
    }
    public static float updateRotation(float current, float calc, float maxDelta, float[] velocityState) {
        float f = MathHelper.wrapAngleTo180_float(calc - current);
        float dir = Math.signum(f);
        float distance = Math.abs(f);

        float accel = maxDelta * 0.25F;
        float decel = maxDelta * 0.35F;

        if (distance < 0.05F) {
            velocityState[0] = 0F;
            return calc;
        }

        float speed = Math.abs(velocityState[0]);
        float stoppingDistance = (speed * speed) / (2F * decel);

        if (distance <= stoppingDistance) {
            speed -= decel;
        } else {
            speed += accel;
        }

        speed = MathHelper.clamp(speed, 0F, maxDelta);
        if (speed > distance) speed = distance;

        velocityState[0] = speed * dir;

        return current + velocityState[0];
    }

    public static float gcdQuantum() {
        return (float) mouseCountDegrees();
    }

    private static double mouseCountDegrees() {
        double d4 = mc.gameSettings.mouseSensitivity * 0.6D + 0.2D;
        double d5 = d4 * d4 * d4 * 8.0D;
        return d5 * 0.15D;
    }
    private static final int MOUSE_FRAMES_PER_TICK = 3;
    public static float[] gcdFix(float[] currentRotation, float[] lastRotation) {
        float currentYaw   = currentRotation[0];
        float currentPitch = currentRotation[1];
        float lastYaw      = lastRotation[0];
        float lastPitch    = lastRotation[1];

        double d5;
        double quantum;
        double d4 = mc.gameSettings.mouseSensitivity * 0.6D + 0.2D;
        d5 = d4 * d4 * d4 * 8.0D;
        quantum = d5 * 0.15D;

        if (!(quantum > 0.0D) || Double.isNaN(quantum)) {
            return new float[]{
                    lastYaw + MathHelper.wrapAngleTo180_float(currentYaw - lastYaw),
                    MathHelper.clamp(currentPitch, -90.0F, 90.0F)
            };
        }

        long yawCounts   = (long) (MathHelper.wrapAngleTo180_float(currentYaw - lastYaw) / quantum);
        long pitchCounts = (long) ((currentPitch - lastPitch) / quantum);

        float yaw = lastYaw;
        float pitch = lastPitch;
        for (int frame = 0; frame < MOUSE_FRAMES_PER_TICK; frame++) {
            yaw   = (float) ((double) yaw   + (splitMouseCounts(yawCounts, frame) * d5) * 0.15D);
            pitch = (float) ((double) pitch + (splitMouseCounts(pitchCounts, frame) * d5) * 0.15D);
        }

        pitch = MathHelper.clamp(pitch, -90.0F, 90.0F);

        float gcd = serverGcd();
        yaw   = avoidExactGcdMultiple(yaw, lastYaw, true, gcd);
        pitch = avoidExactGcdMultiple(pitch, lastPitch, false, gcd);
        return new float[]{yaw, pitch};
    }

    private static long splitMouseCounts(long counts, int frame) {
        long base = counts / MOUSE_FRAMES_PER_TICK;
        long rest = counts - base * MOUSE_FRAMES_PER_TICK;
        if (rest < 0) {
            return base + (frame < -rest ? -1 : 0);
        }
        return base + (frame < rest ? 1 : 0);
    }

    private static float serverGcd() {
        float percent = (float) (mc.gameSettings.mouseSensitivity * 200.0D);
        float gcdOne = (float) ((percent / 200F) * 0.6F + 0.2F);
        return gcdOne * gcdOne * gcdOne * 1.2F;
    }

    private static float avoidExactGcdMultiple(float rotation, float lastRotation, boolean yaw, float gcd) {
        if (!wouldBeFlagged(rotation, lastRotation, yaw, gcd)) {
            return rotation;
        }

        float delta = rotation - lastRotation;
        float step = Math.max(Math.ulp(Math.abs(rotation)), Math.ulp(Math.abs(delta)));
        if (!(step > 0.0F)) {
            step = Math.ulp(1.0F);
        }

        for (int attempt = 1; attempt <= 6; attempt++) {
            float span = step * attempt;

            float up = rotation + span;
            if ((yaw || up <= 90.0F) && !wouldBeFlagged(up, lastRotation, yaw, gcd)) {
                return up;
            }

            float down = rotation - span;
            if ((yaw || down >= -90.0F) && !wouldBeFlagged(down, lastRotation, yaw, gcd)) {
                return down;
            }
        }

        return rotation;
    }

    private static boolean wouldBeFlagged(float rotation, float lastRotation, boolean yaw, float gcd) {
        float delta = rotation - lastRotation;
        if (flaggedDelta(Math.abs(delta), gcd)) {
            return true;
        }
        return yaw && flaggedDelta(Math.abs(MathHelper.wrapAngleTo180_float(delta)), gcd);
    }

    private static boolean flaggedDelta(float absDelta, float gcd) {
        if (Float.isNaN(absDelta) || Float.isNaN(gcd) || !(gcd > 0.0F) || !(absDelta > 1.0F)) {
            return false;
        }

        float steps = (int) (absDelta / gcd);
        float snapped = steps * gcd;
        float reversed = absDelta - snapped;
        float modulo = absDelta;
        modulo -= reversed % gcd;
        float funny = absDelta - modulo;
        return funny == 0.0F;
    }

    public static float[] scaffoldRots(
            double bx, double by, double bz,
            float lastYaw, float lastPitch,
            float yawSpeed, float pitchSpeed,
            boolean random,
            float[] yawVelocity, float[] pitchVelocity
    ) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return new float[]{lastYaw, lastPitch};

        double px = mc.player.getPosX();
        double py = mc.player.getPosY() + mc.player.getEyeHeight();
        double pz = mc.player.getPosZ();

        double x = bx - px;
        double y = by - py;
        double z = bz - pz;

        double groundDist = Math.max(Math.sqrt(x * x + z * z), 0.0001);

        float targetYaw = (float) Math.toDegrees(Math.atan2(z, x)) - 90.0F;
        float targetPitch = (float) -(Math.toDegrees(Math.atan2(y, groundDist)));

        if (random) {
            targetYaw += ThreadLocalRandom.current().nextFloat(-2.0F, 2.0F);
            targetPitch += ThreadLocalRandom.current().nextFloat(-0.2F, 0.2F);
        }

        float yaw = RotationUtils.updateRotation(lastYaw, targetYaw, yawSpeed, yawVelocity);
        float pitch = RotationUtils.updateRotation(lastPitch, targetPitch, pitchSpeed, pitchVelocity);
        pitch = MathHelper.clamp(pitch, -90.0F, 90.0F);
        yaw = MathHelper.wrapDegrees(yaw);

        return new float[]{yaw, pitch};
    }

    public static Rotation getRotationsToPosition(Vector3d var0) {
        float[] var3 = getRotationsToVector(
                Minecraft.getInstance().player.getPositionVec().add(0.0, Minecraft.getInstance().player.getEyeHeight(), 0.0),
                var0
        );

        return new Rotation(var3[0], var3[1]);
    }

    public static Vector3d getEntityPosition(Entity var0) {
        return calculateBoundingBoxPosition(var0.boundingBox);
    }

    public static float wrapAngleDifference(float var0, float var1) {
        return MathHelper.wrapAngleTo180_float(-(var0 - var1));
    }

    public static Vector3d calculateBoundingBoxPosition(AxisAlignedBB var0) {
        return calculateBoundingBoxPosition(var0, Vector3d.ZERO);
    }

       
                                                                                 
       
    public static double getFaceMarginHorizontal(AxisAlignedBB var0) {
        return Math.min(FACE_MARGIN_HORIZONTAL, Math.min(var0.getXSize(), var0.getZSize()) * 0.30);
    }

       
                                                                                               
       
    public static double getFaceMarginVertical(AxisAlignedBB var0) {
        return Math.min(FACE_MARGIN_VERTICAL, var0.getYSize() * 0.25);
    }

       
                                                                                              
                                                                                            
                                                                                              
                                                                                          
                                  
       
    public static Vector3d calculateBoundingBoxPosition(AxisAlignedBB var0, Vector3d aimOffset) {
        double var1 = getFaceMarginHorizontal(var0);
        double var2 = getFaceMarginVertical(var0);

        double var3 = var0.minX + var1;
        double var4 = var0.maxX - var1;
        double var5 = var0.minZ + var1;
        double var6 = var0.maxZ - var1;
        double var7 = var0.minY + var2;
        double var8 = var0.maxY - var2;

        double var9 = clampInside(var0.getCenter().x, var3, var4, aimOffset.x);
        double var10 = clampInside(mc.player.getPosY() + (double) mc.player.getEyeHeight(), var7, var8, aimOffset.y);
        double var11 = clampInside(var0.getCenter().z, var5, var6, aimOffset.z);

        return new Vector3d(var9, var10, var11);
    }

       
                                                                                            
                                      
       
    private static double clampInside(double value, double lo, double hi, double offset) {
        return Math.max(lo, Math.min(hi, value + offset));
    }

    public static float[] getRotationsToVector(Vector3d var0, Vector3d var1) {
        double var4 = var1.x - var0.x;
        double var6 = var1.z - var0.z;
        double var8 = var1.y - var0.y;

        double var10 = MathHelper.sqrt(var4 * var4 + var6 * var6);

        float var12 = smoothAngle(
                0.0F,
                (float) (Math.atan2(var6, var4) * 180.0 / Math.PI) - 90.0F,
                360.0F
        );

        float var13 = smoothAngle(
                Minecraft.getInstance().player.rotationPitch,
                (float) (-(Math.atan2(var8, var10) * 180.0 / Math.PI)),
                360.0F
        );

        return new float[]{var12, var13};
    }

    public static float smoothAngle(float var0, float var1, float var2) {
        float var5 = MathHelper.wrapAngleTo180_float(var1 - var0);

        if (var5 > var2) {
            var5 = var2;
        }

        if (var5 < -var2) {
            var5 = -var2;
        }

        return var0 + var5;
    }

    public static float getAngleDifference(float target, float current) {
        target %= 360.0F;
        current %= 360.0F;

        if (target < 0.0F) {
            target += 360.0F;
        }

        if (current < 0.0F) {
            current += 360.0F;
        }

        float var4 = current - target;

        return !(var4 > 180.0F)
                ? (!(var4 < -180.0F) ? var4 : var4 + 360.0F)
                : var4 - 360.0F;
    }

    public static Rotation getAdvancedRotation(Entity target, boolean raycast) {
        return getAdvancedRotation(target, raycast, mc.player.rotationYaw, mc.player.rotationPitch);
    }

    public static Rotation getAdvancedRotation(Entity target, boolean raycast, float currentYaw, float currentPitch) {
        return getAdvancedRotation(target, raycast, currentYaw, currentPitch, Vector3d.ZERO);
    }

    public static Rotation getAdvancedRotation(Entity target, boolean raycast, float currentYaw, float currentPitch, Vector3d aimOffset) {
        Vector3d entityPosition = calculateBoundingBoxPosition(target.boundingBox, aimOffset);

        if (!raycast || isHovering(entityPosition)) {
            return getRotationsToPosition(entityPosition);
        }

        float partialTicks = mc.getRenderPartialTicks();

        Rotation best = null;
        float bestErr = Float.MAX_VALUE;

        double marginHorizontal = getFaceMarginHorizontal(target.boundingBox);
        double marginVertical = getFaceMarginVertical(target.boundingBox);

        double interiorMinY = target.boundingBox.minY + marginVertical;
        double interiorMaxY = target.boundingBox.maxY - marginVertical;
        double interiorHeight = interiorMaxY - interiorMinY;

                                                                                             
                                                          
        double[] heights = new double[]{
                target.getPosY() + target.getEyeHeight(),
                interiorMinY + interiorHeight * 0.55,
                interiorMinY + interiorHeight * 0.15};

                                                                                        
        double adjustmentX = Math.max(0.0, target.boundingBox.getXSize() / 2.0 - marginHorizontal) * 0.75;
        double adjustmentZ = Math.max(0.0, target.boundingBox.getZSize() / 2.0 - marginHorizontal) * 0.75;

        double minX = target.boundingBox.minX + marginHorizontal;
        double maxX = target.boundingBox.maxX - marginHorizontal;
        double minZ = target.boundingBox.minZ + marginHorizontal;
        double maxZ = target.boundingBox.maxZ - marginHorizontal;

        for (int heightLevel = 0; heightLevel < heights.length; heightLevel++) {
            double heightAdjustment = heights[heightLevel];

            double[] xs = new double[3];
            double[] ys = new double[3];
            double[] zs = new double[3];

            xs[0] = target.getPosX();
            ys[0] = heightAdjustment;
            zs[0] = target.getPosZ();

            for (int s = 0; s < 2; s++) {
                int sideAdjustment = s == 0 ? -1 : 1;

                double ix = target.lastTickPosX
                        + (target.getPosX() - target.lastTickPosX) * partialTicks;

                double iz = target.lastTickPosZ
                        + (target.getPosZ() - target.lastTickPosZ) * partialTicks;

                double iy = target.lastTickPosY
                        + (target.getPosY() - target.lastTickPosY) * partialTicks
                        + heightAdjustment
                        + 0.05;

                double candidateX = ix;
                double candidateZ = iz;

                if (!(mc.player.getPosX() < ix + adjustmentX * sideAdjustment)) {
                    if (mc.player.getPosX() > ix + adjustmentX * sideAdjustment) {
                        if (!(mc.player.getPosZ() < iz - adjustmentZ * sideAdjustment)) {
                            candidateX = ix + adjustmentX * sideAdjustment;
                        } else {
                            candidateX = ix - adjustmentX * sideAdjustment;
                        }

                        if (!(mc.player.getPosX() > candidateX + adjustmentX * sideAdjustment)) {
                            candidateZ = iz + adjustmentZ * sideAdjustment;
                        } else {
                            candidateZ = iz - adjustmentZ * sideAdjustment;
                        }
                    }
                } else {
                    if (!(mc.player.getPosZ() > iz + adjustmentZ * sideAdjustment)) {
                        candidateX = ix - adjustmentX * sideAdjustment;
                    } else {
                        candidateX = ix + adjustmentX * sideAdjustment;
                    }

                    if (!(mc.player.getPosX() < candidateX - adjustmentX * sideAdjustment)) {
                        candidateZ = iz - adjustmentZ * sideAdjustment;
                    } else {
                        candidateZ = iz + adjustmentZ * sideAdjustment;
                    }
                }

                xs[1 + s] = candidateX;
                ys[1 + s] = iy;
                zs[1 + s] = candidateZ;
            }

            for (int i = 0; i < 3; i++) {
                Vector3d c = new Vector3d(
                        Math.max(minX, Math.min(maxX, xs[i] + aimOffset.x)),
                        Math.max(interiorMinY, Math.min(interiorMaxY, ys[i] + aimOffset.y)),
                        Math.max(minZ, Math.min(maxZ, zs[i] + aimOffset.z)));
                if (!isHovering(c)) continue;
                Rotation r = rotationTowards(c, currentYaw, currentPitch);
                float err = Math.abs(wrapAngleDifference(currentYaw, r.yaw))
                        + Math.abs(r.pitch - currentPitch) * 1.5f;
                if (err < bestErr) {
                    bestErr = err;
                    best = r;
                }
            }
        }

        return best;
    }

    private static Rotation rotationTowards(Vector3d point, float currentYaw, float currentPitch) {
        double dx = point.x - mc.player.getPosX();
        double dy = point.y - (double) mc.player.getEyeHeight() - 0.02 - mc.player.getPosY();
        double dz = point.z - mc.player.getPosZ();

        double horizontalDistance = MathHelper.sqrt(dx * dx + dz * dz);

        float y = smoothAngle(
                currentYaw,
                (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0F,
                360.0F
        );

        float p = smoothAngle(
                currentPitch,
                (float) (-(Math.atan2(dy, horizontalDistance) * 180.0 / Math.PI)),
                360.0F
        );

        return new Rotation(y, p);
    }

    public static boolean isHovering(Vector3d end) {
        Vector3d start = new Vector3d(
                mc.player.getPosX(),
                mc.player.getPosY() + (double) mc.player.getEyeHeight(),
                mc.player.getPosZ()
        );

        RayTraceContext ctx = new RayTraceContext(
                start,
                end,
                RayTraceContext.BlockMode.OUTLINE,
                RayTraceContext.FluidMode.NONE,
                mc.player
        );

        BlockRayTraceResult ray = mc.world.rayTraceBlocks(ctx);

        return ray.getType() == RayTraceResult.Type.MISS || ray.getType() == RayTraceResult.Type.ENTITY;
    }
}
