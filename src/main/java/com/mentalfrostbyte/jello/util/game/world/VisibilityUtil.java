package com.mentalfrostbyte.jello.util.game.world;

import net.minecraft.block.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.math.vector.Vector3i;









public final class VisibilityUtil {

    private static final Minecraft mc = Minecraft.getInstance();
    private static final double NEAR = 0.05D;
    private static final double FAR = 0.95D;

    private VisibilityUtil() {
    }

    



    public static boolean canSee(Vector3d from, Vector3d to, BlockPos target) {
        if (mc.world == null || mc.player == null) {
            return false;
        }
        BlockRayTraceResult hit = mc.world.rayTraceBlocks(new RayTraceContext(
                from, to, RayTraceContext.BlockMode.COLLIDER, RayTraceContext.FluidMode.NONE, mc.player));
        if (hit.getType() == RayTraceResult.Type.MISS) {
            return true;
        }
        return target != null && hit.getPos().equals(target);
    }


    public static boolean canSeeAny(BlockPos pos) {
        if (mc.player == null) {
            return false;
        }
        return canSeeAny(mc.player.getEyePosition(1.0F), pos);
    }

    public static boolean canSeeAny(Vector3d eye, BlockPos pos) {
        double[] xs = {pos.getX() + NEAR, pos.getX() + FAR};
        double[] ys = {pos.getY() + NEAR, pos.getY() + FAR};
        double[] zs = {pos.getZ() + NEAR, pos.getZ() + FAR};

        for (double x : xs) {
            for (double y : ys) {
                for (double z : zs) {
                    if (canSee(eye, new Vector3d(x, y, z), pos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }


    public static boolean canSeeFace(Vector3d eye, BlockPos pos, Direction face) {
        Vector3i normal = face.getDirectionVec();
        double baseX = pos.getX() + 0.5D + normal.getX() * 0.5D;
        double baseY = pos.getY() + 0.5D + normal.getY() * 0.5D;
        double baseZ = pos.getZ() + 0.5D + normal.getZ() * 0.5D;

        double[] a = {NEAR, FAR};
        double[] b = {NEAR, FAR};

        for (double u : a) {
            for (double v : b) {
                double x = baseX;
                double y = baseY;
                double z = baseZ;

                if (normal.getX() != 0) {
                    y = pos.getY() + u;
                    z = pos.getZ() + v;
                } else if (normal.getY() != 0) {
                    x = pos.getX() + u;
                    z = pos.getZ() + v;
                } else {
                    x = pos.getX() + u;
                    y = pos.getY() + v;
                }

                if (canSee(eye, new Vector3d(x, y, z), pos)) {
                    return true;
                }
            }
        }
        return false;
    }

    



    public static boolean visibleOrClose(BlockPos pos, double placeRange, double wallRange) {
        if (mc.player == null) {
            return false;
        }
        double distance = mc.player.getEyePosition(1.0F).distanceTo(BlockPlace.center(pos));
        if (distance <= placeRange) {
            return true;
        }
        if (distance > wallRange) {
            return false;
        }
        return canSeeAny(pos);
    }


    public static boolean hasExposedFace(BlockPos pos) {
        for (Direction direction : Direction.values()) {
            BlockState neighbour = mc.world.getBlockState(pos.offset(direction));
            if (!neighbour.getMaterial().isSolid()) {
                return true;
            }
        }
        return false;
    }
}
