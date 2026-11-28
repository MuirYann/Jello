package com.mentalfrostbyte.jello.util.game.world.pathing;

import net.minecraft.block.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;

/**
 * Goal resolution for ToGo.  The route's last point is often inside a block
 * or on a wall; asking the player to touch that exact block makes AutoWalk
 * oscillate around it.  A 3x3 landing search gives a stable place to stop.
 */
public final class ToGoGoal {
    private static final Minecraft mc = Minecraft.getInstance();

    private ToGoGoal() {
    }

    public static BlockPos bestLanding(BlockPos goal) {
        if (goal == null || mc.world == null) {
            return goal;
        }

        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos candidate = new BlockPos(goal.getX() + dx, goal.getY() + dy, goal.getZ() + dz);
                    if (!isWalkable(candidate)) {
                        continue;
                    }
                    double score = Math.abs(dx) + Math.abs(dz) + Math.abs(dy) * 1.5D;
                    if (score < bestScore || (score == bestScore && candidate.getY() > (best == null ? 0 : best.getY()))) {
                        best = candidate;
                        bestScore = score;
                    }
                }
            }
        }
        return best == null ? goal : best;
    }

    public static boolean reached(BlockPos player, BlockPos goal) {
        if (player == null || goal == null) {
            return false;
        }
        BlockPos landing = bestLanding(goal);
        int dx = Math.abs(player.getX() - landing.getX());
        int dz = Math.abs(player.getZ() - landing.getZ());
        int dy = Math.abs(player.getY() - landing.getY());
        // 3x3 horizontal footprint, with a two-block vertical tolerance so a
        // doorway or a one-block step still counts as arrival.
        return dx <= 1 && dz <= 1 && dy <= 2;
    }

    public static boolean reachedHorizontal(BlockPos player, BlockPos goal) {
        if (player == null || goal == null) {
            return false;
        }
        return Math.abs(player.getX() - goal.getX()) <= 1
                && Math.abs(player.getZ() - goal.getZ()) <= 1;
    }

    private static boolean isWalkable(BlockPos pos) {
        if (mc.world == null) {
            return false;
        }
        BlockState feet = mc.world.getBlockState(pos);
        BlockState head = mc.world.getBlockState(pos.up());
        BlockState below = mc.world.getBlockState(pos.down());
        return feet.getMaterial().isReplaceable()
                && !feet.getMaterial().isLiquid()
                && head.getMaterial().isReplaceable()
                && !head.getMaterial().isLiquid()
                && below.getMaterial().isSolid()
                && !below.getMaterial().isLiquid();
    }
}
