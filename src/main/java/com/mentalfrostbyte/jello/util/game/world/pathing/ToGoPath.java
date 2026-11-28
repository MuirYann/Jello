package com.mentalfrostbyte.jello.util.game.world.pathing;

import com.mentalfrostbyte.jello.util.system.math.vector.Vector3d;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A route produced by the ToGo path planner.  The class intentionally keeps the
 * route as immutable block positions so the renderer and a future walk
 * controller can consume the same data without fighting over mutable nodes.
 */
public final class ToGoPath {
    private final List<BlockPos> points;
    private final boolean complete;
    private int nearest;

    public ToGoPath(List<BlockPos> points, boolean complete) {
        this.points = points == null ? new ArrayList<>() : new ArrayList<>(points);
        this.complete = complete;
    }

    public static ToGoPath empty() {
        return new ToGoPath(new ArrayList<>(), false);
    }

    /**
     * Converts the coarse points returned by PathFinder into block positions and
     * removes backtracks.  This mirrors the useful part of the Rust client's
     * PathManager.setPath cleanup without pulling in its native pathfinder.
     */
    public static ToGoPath fromSteps(List<Vector3d> steps, BlockPos goal) {
        if (steps == null || steps.isEmpty()) {
            return empty();
        }

        List<BlockPos> raw = new ArrayList<>(steps.size());
        for (Vector3d step : steps) {
            BlockPos pos = new BlockPos(
                    (int) Math.floor(step.getX()),
                    (int) Math.floor(step.getY()),
                    (int) Math.floor(step.getZ()));
            if (raw.isEmpty() || !raw.get(raw.size() - 1).equals(pos)) {
                raw.add(pos);
            }
        }

        Map<BlockPos, Integer> lastSeen = new HashMap<>();
        for (int i = 0; i < raw.size(); i++) {
            lastSeen.put(raw.get(i), i);
        }

        List<BlockPos> clean = new ArrayList<>();
        for (int i = 0; i < raw.size(); ) {
            BlockPos pos = raw.get(i);
            clean.add(pos);
            i = lastSeen.get(pos) + 1;
        }

        boolean finished = !clean.isEmpty()
                && (clean.get(clean.size() - 1).equals(goal)
                || clean.get(clean.size() - 1).distanceSq(goal) <= 9.0D);
        return new ToGoPath(clean, finished);
    }

    public boolean isEmpty() {
        return this.points.isEmpty();
    }

    public int size() {
        return this.points.size();
    }

    public List<BlockPos> getPoints() {
        return this.points;
    }

    public boolean isComplete() {
        return this.complete;
    }

    public int getNearest() {
        return this.nearest;
    }

    public BlockPos get(int index) {
        return this.points.get(Math.max(0, Math.min(index, this.points.size() - 1)));
    }

    public BlockPos getLast() {
        return this.points.isEmpty() ? null : this.points.get(this.points.size() - 1);
    }

    public BlockPos getNext() {
        if (this.points.isEmpty()) {
            return null;
        }
        return this.points.get(Math.min(this.nearest + 1, this.points.size() - 1));
    }

    /**
     * Rust's PathManager.updatePlayerNear does a coarse scan and then a fine
     * scan.  Keeping the same shape here avoids jumping backwards when a player
     * drifts slightly off the route, and is cheap enough to run every tick.
     */
    public int updateNearest(BlockPos player) {
        if (this.points.isEmpty()) {
            return 0;
        }

        int index = Math.max(0, Math.min(this.nearest, this.points.size() - 1));
        for (int i = index; i >= Math.max(index - 80, 0); i -= 8) {
            if (this.points.get(i).distanceSq(player) < this.points.get(index).distanceSq(player)) {
                index = i;
            }
        }
        for (int i = index; i < Math.min(index + 80, this.points.size()); i += 8) {
            if (this.points.get(i).distanceSq(player) < this.points.get(index).distanceSq(player)) {
                index = i;
            }
        }
        for (int i = Math.max(index - 8, 0); i <= Math.min(index + 8, this.points.size() - 1); i++) {
            if (this.points.get(i).distanceSq(player) < this.points.get(index).distanceSq(player)) {
                index = i;
            }
        }
        this.nearest = index;
        return index;
    }

    public double remainingDistance(BlockPos player) {
        if (this.points.isEmpty()) {
            return 0.0D;
        }
        int index = this.updateNearest(player);
        double distance = player.distanceSq(this.points.get(index));
        for (int i = index + 1; i < this.points.size(); i++) {
            distance += this.points.get(i - 1).distanceSq(this.points.get(i));
        }
        return Math.sqrt(distance);
    }
}
