package com.mentalfrostbyte.jello.util.game.world.pathing;

import com.mentalfrostbyte.jello.util.system.math.vector.Vector3d;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * ToGo's first-stage path planner.  It deliberately stays on top of the
 * existing Sigma PathFinder for now: the movement controller and the elytra
 * solver are separate stages, while the route cleanup / nearest-point logic
 * already matches the shape of the RustElytraClient path manager.
 */
public final class ToGoPathfinder {
    private ToGoPathfinder() {
    }

    public static ToGoPath plan(BlockPos start, BlockPos goal) {
        return plan(start, goal, true);
    }

    public static ToGoPath plan(BlockPos start, BlockPos goal, boolean nativeFirst) {
        return plan(start, goal, nativeFirst, false);
    }

    public static ToGoPath planSolid(BlockPos start, BlockPos goal) {
        return plan(start, goal, false, true);
    }

    public static ToGoPath plan(BlockPos start, BlockPos goal, boolean nativeFirst, boolean requireSupport) {
        if (start == null || goal == null) {
            return ToGoPath.empty();
        }

        if (nativeFirst && !requireSupport) {
            ToGoPath nether = ToGoNetherPathfinder.plan(start, goal);
            if (nether != null) {
                return nether;
            }
        }

        PathFinder.setRequireSupport(requireSupport);
        ArrayList<Vector3d> steps;
        try {
            steps = PathFinder.pathfindToPos(
                    new Vector3d(start.getX(), start.getY(), start.getZ()),
                    new Vector3d(goal.getX(), goal.getY(), goal.getZ()));
        } finally {
            PathFinder.setRequireSupport(false);
        }
        if (steps == null || steps.isEmpty()) {
            return ToGoPath.empty();
        }

        ToGoPath path = ToGoPath.fromSteps(steps, goal);
        if (path.isEmpty()) {
            return path;
        }

        List<BlockPos> smoothed = smooth(path.getPoints());
        boolean complete = path.isComplete()
                || (!smoothed.isEmpty() && smoothed.get(smoothed.size() - 1).distanceSq(goal) <= 9.0D);
        return new ToGoPath(smoothed, complete);
    }

    /**
     * Collision-aware shortcut pass.  It only removes points when the whole
     * corridor is clear, so it cannot cut through a wall or drop the player off
     * a cliff.  This is the equivalent of the "remove backtracks + rejoin"
     * behavior in the Rust path manager, but implemented against Sigma's own
     * player AABB collision query.
     */
    private static List<BlockPos> smooth(List<BlockPos> points) {
        if (points.size() <= 2) {
            return new ArrayList<>(points);
        }

        List<BlockPos> result = new ArrayList<>();
        int index = 0;
        result.add(points.get(0));
        while (index < points.size() - 1) {
            int next = points.size() - 1;
            while (next > index + 1 && !lineClear(points.get(index), points.get(next))) {
                next--;
            }
            result.add(points.get(next));
            index = next;
        }
        return result;
    }

    private static boolean lineClear(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX();
        int dy = to.getY() - from.getY();
        int dz = to.getZ() - from.getZ();
        int steps = Math.max(Math.max(Math.abs(dx), Math.abs(dy)), Math.abs(dz)) * 2;
        if (steps <= 0) {
            return true;
        }

        for (int i = 0; i <= steps; i++) {
            double t = (double) i / (double) steps;
            int x = (int) Math.floor(from.getX() + dx * t);
            int y = (int) Math.floor(from.getY() + dy * t);
            int z = (int) Math.floor(from.getZ() + dz * t);
            if (!PathFinder.method32449(x, y, z, false)) {
                return false;
            }
        }
        return true;
    }
}
