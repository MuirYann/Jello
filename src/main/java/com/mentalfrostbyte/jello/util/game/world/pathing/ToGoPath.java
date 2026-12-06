package com.mentalfrostbyte.jello.util.game.world.pathing;

import com.mentalfrostbyte.jello.util.system.math.vector.Vector3d;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;






public final class ToGoPath {
    private final List<BlockPos> points;
    private final boolean complete;
    private int nearest;
    private Object world;
    private BlockPos goal;
    private ToGoSearch.Travel travel;

    public ToGoPath(List<BlockPos> points, boolean complete) {
        List<BlockPos> copy = new ArrayList<>();
        if (points != null) {
            for (BlockPos point : points) {
                if (point != null && (copy.isEmpty() || !copy.get(copy.size() - 1).equals(point))) {
                    copy.add(point.toImmutable());
                }
            }
        }
        this.points = Collections.unmodifiableList(copy);
        this.complete = complete && !copy.isEmpty();
    }

    public ToGoPath bind(Object world, BlockPos goal, ToGoSearch.Travel travel) {
        this.world = world;
        this.goal = goal == null ? null : goal.toImmutable();
        this.travel = travel;
        return this;
    }

    public boolean belongsTo(Object world) {
        return this.world != null && this.world == world;
    }

    public BlockPos getGoal() {
        return this.goal == null ? this.getLast() : this.goal;
    }

    public ToGoSearch.Travel getTravel() {
        return this.travel;
    }

    public ToGoRouteTracker newTracker() {
        List<ToGoSearch.Point> coordinates = new ArrayList<>(this.points.size());
        for (BlockPos point : this.points) {
            coordinates.add(new ToGoSearch.Point(point.getX(), point.getY(), point.getZ()));
        }
        return new ToGoRouteTracker(coordinates);
    }

    public static ToGoPath empty() {
        return new ToGoPath(new ArrayList<>(), false);
    }

    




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

        boolean finished = goal != null && !clean.isEmpty()
                && clean.get(clean.size() - 1).equals(goal);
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
        double distance = Math.sqrt(player.distanceSq(this.points.get(index)));
        for (int i = index + 1; i < this.points.size(); i++) {
            distance += Math.sqrt(this.points.get(i - 1).distanceSq(this.points.get(i)));
        }
        return distance;
    }
}
