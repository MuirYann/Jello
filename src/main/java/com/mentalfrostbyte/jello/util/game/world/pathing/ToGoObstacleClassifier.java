package com.mentalfrostbyte.jello.util.game.world.pathing;

import net.minecraft.block.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;

/**
 * Decides what to do when the path's next point is blocked.
 *
 * <p>The old controller mined every block in the next cell even when it was
 * behind another wall, outside reach, or unbreakable.  That leaves the player
 * swinging at a block that never receives damage, which looks like a stuck
 * AutoWalk.  This class first resolves the actual ray hit, then scores the hit
 * block and chooses to mine, walk around, or stop.</p>
 */
public final class ToGoObstacleClassifier {
    public enum Decision {
        CLEAR,
        MINE,
        DETOUR
    }

    public static final class Result {
        public final Decision decision;
        public final BlockPos block;
        public final float hardness;
        public final String reason;

        private Result(Decision decision, BlockPos block, float hardness, String reason) {
            this.decision = decision;
            this.block = block;
            this.hardness = hardness;
            this.reason = reason;
        }

        public static Result clear() {
            return new Result(Decision.CLEAR, null, 0.0F, "clear");
        }

        public static Result mine(BlockPos pos, float hardness) {
            return new Result(Decision.MINE, pos, hardness, "visible and mineable");
        }

        public static Result detour(BlockPos pos, float hardness, String reason) {
            return new Result(Decision.DETOUR, pos, hardness, reason);
        }
    }

    private static final Minecraft mc = Minecraft.getInstance();
    private static final float MAX_MINE_HARDNESS = 3.0F;

    private ToGoObstacleClassifier() {
    }

    public static Result inspect(BlockPos next, double playerY) {
        if (mc.world == null || mc.player == null || next == null) {
            return Result.clear();
        }

        int feetY = (int) Math.floor(playerY);
        BlockPos feet = new BlockPos(next.getX(), feetY, next.getZ());
        BlockPos head = feet.up();
        BlockPos route = new BlockPos(next.getX(), next.getY(), next.getZ());

        for (BlockPos candidate : new BlockPos[]{feet, head, route}) {
            if (!isSolid(candidate)) {
                continue;
            }

            BlockState state = mc.world.getBlockState(candidate);
            float hardness = state.getBlockHardness(mc.world, candidate);
            Hit hit = ray(candidate);
            if (!hit.visible) {
                // The block is behind terrain or outside reach.  Mining it
                // would just make the controller swing forever.
                return Result.detour(candidate, hardness, "not visible / out of reach");
            }

            if (hit.block != null && !hit.block.equals(candidate)) {
                BlockState hitState = mc.world.getBlockState(hit.block);
                float hitHardness = hitState.getBlockHardness(mc.world, hit.block);
                if (isMineable(hit.block, hitState, hitHardness)) {
                    return Result.mine(hit.block, hitHardness);
                }
                return Result.detour(hit.block, hitHardness, "ray blocked by another block");
            }

            if (!isMineable(candidate, state, hardness)) {
                return Result.detour(candidate, hardness, "unbreakable or wrong tool");
            }
            if (hardness > MAX_MINE_HARDNESS) {
                return Result.detour(candidate, hardness, "too hard to mine");
            }

            // A block directly under the next point is a bridge problem, not
            // a wall problem.  Let Walk's bridge logic handle that separately.
            if (candidate.equals(route) && isSolid(feet.down())) {
                return Result.detour(candidate, hardness, "route block above solid ground");
            }

            return Result.mine(candidate, hardness);
        }

        return Result.clear();
    }

    /**
     * Looks only at the two blocks directly in front of the player.  The far
     * end of a route segment may be outside reach (and is not an obstruction),
     * so testing it here caused false detours on every long point.
     */
    public static Result inspectAhead(BlockPos next) {
        if (mc.world == null || mc.player == null || next == null) {
            return Result.clear();
        }

        double dx = next.getX() + 0.5D - mc.player.getPosX();
        double dz = next.getZ() + 0.5D - mc.player.getPosZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 0.01D) {
            return Result.clear();
        }
        dx /= length;
        dz /= length;

        BlockPos base = mc.player.getPosition();
        for (int step = 1; step <= 3; step++) {
            int bx = (int) Math.floor(mc.player.getPosX() + dx * step);
            int bz = (int) Math.floor(mc.player.getPosZ() + dz * step);
            for (int up = 0; up <= 1; up++) {
                BlockPos pos = new BlockPos(bx, base.getY() + up, bz);
                if (pos.equals(base) || pos.equals(base.up()) || !isSolid(pos)) {
                    continue;
                }
                // A single block at foot level is a step, not a wall; Walk's
                // jump logic handles it.  Only treat it as obstruction when the
                // route is not climbing.
                if (up == 0 && next.getY() > base.getY()) {
                    continue;
                }

                BlockState state = mc.world.getBlockState(pos);
                float hardness = state.getBlockHardness(mc.world, pos);
                if (!isMineable(pos, state, hardness)) {
                    if (ray(pos).visible) {
                        return Result.detour(pos, hardness, "unbreakable block in front");
                    }
                    continue;
                }
                if (hardness > MAX_MINE_HARDNESS) {
                    if (ray(pos).visible) {
                        return Result.detour(pos, hardness, "too hard to mine");
                    }
                    continue;
                }
                Hit hit = ray(pos);
                if (!hit.visible) {
                    continue;
                }
                if (hit.block != null && !hit.block.equals(pos)) {
                    BlockState hitState = mc.world.getBlockState(hit.block);
                    float hitHardness = hitState.getBlockHardness(mc.world, hit.block);
                    if (isMineable(hit.block, hitState, hitHardness)
                            && hitHardness <= MAX_MINE_HARDNESS) {
                        return Result.mine(hit.block, hitHardness);
                    }
                    return Result.detour(hit.block, hitHardness, "ray blocked by another block");
                }
                return Result.mine(pos, hardness);
            }
        }
        return Result.clear();
    }

    private static boolean isSolid(BlockPos pos) {
        if (mc.world == null) {
            return false;
        }
        BlockState state = mc.world.getBlockState(pos);
        return state.getMaterial().isSolid() && !state.getMaterial().isLiquid();
    }

    private static boolean isMineable(BlockPos pos, BlockState state, float hardness) {
        if (hardness < 0.0F) {
            return false;
        }
        if (!state.getMaterial().isSolid() || state.getMaterial().isLiquid()) {
            return false;
        }
        return mc.player.func_234569_d_(state);
    }

    private static Hit ray(BlockPos target) {
        if (mc.player == null || mc.world == null) {
            return new Hit(false, null);
        }
        Vector3d eye = new Vector3d(mc.player.getPosX(),
                mc.player.getPosY() + mc.player.getEyeHeight(), mc.player.getPosZ());
        Vector3d center = new Vector3d(target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D);
        double reach = mc.playerController == null ? 4.5D : mc.playerController.getBlockReachDistance();
        if (eye.distanceTo(center) > reach + 0.5D) {
            return new Hit(false, null);
        }

        BlockRayTraceResult trace = mc.world.rayTraceBlocks(new RayTraceContext(
                eye, center, RayTraceContext.BlockMode.OUTLINE,
                RayTraceContext.FluidMode.NONE, mc.player));
        if (trace.getType() == RayTraceResult.Type.MISS) {
            return new Hit(false, null);
        }
        return new Hit(true, trace.getPos());
    }

    private static final class Hit {
        private final boolean visible;
        private final BlockPos block;

        private Hit(boolean visible, BlockPos block) {
            this.visible = visible;
            this.block = block;
        }
    }
}
