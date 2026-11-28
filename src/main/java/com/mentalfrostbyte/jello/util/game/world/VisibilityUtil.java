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

/**
 * Multi-point visibility, ported from Zio's {@code BlockSampleMode.X8} + {@code WorldUtils.canSee}.
 *
 * <p>The single centre ray the old aura used has two failure modes: it misses a block whose face is only
 * reachable from a corner, and it rejects placements the server accepts because the server only checks the
 * clicked face. Sampling the eight corners of a block and treating "hit the target block anywhere" as visible
 * fixes both, and the distance shortcut keeps the expensive raycasts off the hot path.</p>
 */
public final class VisibilityUtil {

    private static final Minecraft mc = Minecraft.getInstance();
    private static final double NEAR = 0.05D;
    private static final double FAR = 0.95D;

    private VisibilityUtil() {
    }

    /**
     * @param target block the ray is supposed to reach; a hit on any of its faces counts as visible, a hit on
     *               anything else is cover
     */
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

    /** Eight corner samples of one block: visible if any corner reaches the block without cover. */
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

    /** Four corner samples on the given face, for placements that have to click that specific side. */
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

    /**
     * Zio's placement rule: everything inside {@code placeRange} counts as visible, beyond that only blocks
     * within {@code wallRange} and actually reachable through the eight-corner test stay candidates.
     */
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

    /** Cheap geometric test: at least one neighbour cell is non-solid, so the face exists to click on. */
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
