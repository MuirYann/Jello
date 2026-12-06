package com.mentalfrostbyte.jello.util.game.world.pathing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** Bounded, deterministic ToGo search. Unknown terrain must answer false. */
public final class ToGoSearch {
    public enum Travel { WALK, BRIDGE, FLY }

    public record Point(int x, int y, int z) { }

    public interface Terrain {
        boolean clear(int x, int y, int z);
        boolean supported(int x, int y, int z);
    }

    public record Result(List<Point> points, boolean complete) { }

    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] WALK_HEIGHTS = {0, 1, -1, -2, -3};

    private ToGoSearch() { }

    public static Result find(Terrain terrain, Point start, Point goal, Travel travel, int budget) {
        if (terrain == null || start == null || goal == null || budget < 1
                || !terrain.clear(start.x, start.y, start.z)
                || travel == Travel.WALK && !terrain.supported(start.x, start.y, start.z)) {
            return new Result(List.of(), false);
        }
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator
                .comparingDouble((Node node) -> node.cost + node.heuristic)
                .thenComparingDouble(node -> node.heuristic).thenComparingLong(node -> node.order));
        Map<Point, Double> costs = new HashMap<>();
        Set<Point> closed = new HashSet<>();
        long order = 0L;
        Node first = new Node(start, null, 0.0D, distance(start, goal), order++);
        Node best = first;
        costs.put(start, 0.0D);
        open.add(first);
        int visited = 0;
        while (!open.isEmpty() && visited++ < budget) {
            Node current = open.poll();
            if (!closed.add(current.point)) {
                continue;
            }
            if (current.heuristic < best.heuristic) {
                best = current;
            }
            if (current.point.equals(goal)) {
                return result(current, true);
            }
            for (int[] direction : DIRECTIONS) {
                int x = current.point.x + direction[0];
                int z = current.point.z + direction[1];
                if (travel == Travel.FLY) {
                    order = add(terrain, goal, travel, current, new Point(x, current.point.y, z),
                            open, costs, closed, order);
                    continue;
                }
                for (int dy : WALK_HEIGHTS) {
                    Point next = new Point(x, current.point.y + dy, z);
                    boolean support = terrain.supported(next.x, next.y, next.z);
                    if (!support && (travel != Travel.BRIDGE || dy != 0)) {
                        continue;
                    }
                    if (dy > 0 && !terrain.clear(current.point.x, current.point.y + 1, current.point.z)) {
                        continue; // jumping also needs clearance above the departure cell
                    }
                    boolean descentClear = true;
                    for (int y = next.y; y <= current.point.y; y++) {
                        if (!terrain.clear(x, y, z)) {
                            descentClear = false;
                            break;
                        }
                    }
                    if (!descentClear) {
                        continue;
                    }
                    order = add(terrain, goal, travel, current, next, open, costs, closed, order);
                }
            }
            if (travel == Travel.FLY) {
                order = add(terrain, goal, travel, current,
                        new Point(current.point.x, current.point.y + 1, current.point.z), open, costs, closed, order);
                order = add(terrain, goal, travel, current,
                        new Point(current.point.x, current.point.y - 1, current.point.z), open, costs, closed, order);
            }
        }
        // A route consisting only of the start is not useful progress to an unreachable island.
        return best == first ? new Result(List.of(), false) : result(best, false);
    }

    private static long add(Terrain terrain, Point goal, Travel travel, Node current, Point next,
                            PriorityQueue<Node> open, Map<Point, Double> costs, Set<Point> closed, long order) {
        if (closed.contains(next) || !terrain.clear(next.x, next.y, next.z)) {
            return order;
        }
        double cost = current.cost + distance(current.point, next);
        if (travel == Travel.BRIDGE && !terrain.supported(next.x, next.y, next.z)) {
            cost += 2.0D; // prefer existing ground before spending blocks
        }
        if (cost >= costs.getOrDefault(next, Double.POSITIVE_INFINITY)) {
            return order;
        }
        costs.put(next, cost);
        open.add(new Node(next, current, cost, distance(next, goal), order++));
        return order;
    }

    private static Result result(Node node, boolean complete) {
        List<Point> points = new ArrayList<>();
        for (Node current = node; current != null; current = current.parent) {
            points.add(current.point);
        }
        Collections.reverse(points);
        return new Result(List.copyOf(points), complete);
    }

    private static double distance(Point from, Point to) {
        double dx = (double) to.x - from.x;
        double dy = (double) to.y - from.y;
        double dz = (double) to.z - from.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** The native library uses pre-1.14 BlockPos packing (X:26, Y:12, Z:26). */
    public static Point unpackNative(long packed) {
        return new Point((int) (packed >> 38), (int) (packed << 26 >> 52), (int) (packed << 38 >> 38));
    }

    private record Node(Point point, Node parent, double cost, double heuristic, long order) { }
}
