package com.mentalfrostbyte.jello.util.game.world.pathing;

import net.minecraft.block.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;






public final class ToGoGoal {
    private static final Minecraft mc = Minecraft.getInstance();

    private ToGoGoal() {
    }

    public static BlockPos bestLanding(BlockPos goal) {
        if (goal == null || mc.world == null || !ToGoPathfinder.isLoaded(goal)) {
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
        return player.equals(goal) && isWalkable(goal);
    }

    public static boolean reachedHorizontal(BlockPos player, BlockPos goal) {
        if (player == null || goal == null) {
            return false;
        }
        return Math.abs(player.getX() - goal.getX()) <= 1
                && Math.abs(player.getZ() - goal.getZ()) <= 1;
    }

    private static boolean isWalkable(BlockPos pos) {
        return ToGoPathfinder.isSafeFooting(pos);
    }
}
