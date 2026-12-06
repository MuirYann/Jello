package com.mentalfrostbyte.jello.util.game.world.pathing;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Standalone navigation regressions; no Minecraft, OpenGL, socket or native library. */
public final class ToGoNavigationCheck {
    private static int checks;

    public static void main(String[] args) {
        flatGroundAndCorners();
        stairsAndHeadroom();
        voidAndUnknownChunks();
        bridgeAndFlightAreExplicit();
        boundedSearch();
        orderedTracker();
        flightTrackerPreservesTurns();
        nativeCoordinates();
        System.out.println("ToGoNavigationCheck: " + checks + " checks passed");
    }

    private static void flatGroundAndCorners() {
        Grid grid = new Grid();
        for (int x = -5; x <= 7; x++) {
            for (int z = -5; z <= 5; z++) {
                grid.solid(x, 63, z);
            }
        }
        for (int z = -3; z <= 3; z++) {
            grid.solid(2, 64, z).solid(2, 65, z).solid(2, 66, z);
        }
        ToGoSearch.Result route = find(grid, p(0, 64, 0), p(5, 64, 0), ToGoSearch.Travel.WALK);
        check(route.complete(), "ground planner goes around a wall");
        for (int i = 0; i < route.points().size(); i++) {
            ToGoSearch.Point point = route.points().get(i);
            check(grid.supported(point.x(), point.y(), point.z()), "every walking point has support");
            check(grid.clear(point.x(), point.y(), point.z()), "every walking point has headroom");
            if (i > 0) {
                ToGoSearch.Point before = route.points().get(i - 1);
                check(Math.abs(point.x() - before.x()) + Math.abs(point.z() - before.z()) == 1,
                        "ground path preserves cardinal corners without smoothing");
            }
        }
    }

    private static void stairsAndHeadroom() {
        Grid grid = new Grid();
        grid.solid(0, 63, 0).solid(1, 63, 0).solid(1, 64, 0)
                .solid(2, 64, 0).solid(2, 65, 0);
        check(find(grid, p(0, 64, 0), p(2, 66, 0), ToGoSearch.Travel.WALK).complete(), "one-block stairs are reachable");
        grid.solid(0, 66, 0);
        check(!find(grid, p(0, 64, 0), p(2, 66, 0), ToGoSearch.Travel.WALK).complete(),
                "jumping requires overhead clearance at the departure cell");
        Grid cliff = new Grid();
        cliff.solid(0, 63, 0).solid(1, 59, 0);
        check(!find(cliff, p(0, 64, 0), p(1, 60, 0), ToGoSearch.Travel.WALK).complete(),
                "walking does not make a four-block drop");
        Grid floating = new Grid();
        check(find(floating, p(0, 64, 0), p(0, 70, 0), ToGoSearch.Travel.WALK).points().isEmpty(),
                "walking never climbs an unsupported air column");
    }

    private static void voidAndUnknownChunks() {
        Grid islands = new Grid();
        for (int x = 0; x <= 2; x++) islands.solid(x, 63, 0);
        for (int x = 6; x <= 8; x++) islands.solid(x, 63, 0);
        ToGoSearch.Result result = find(islands, p(0, 64, 0), p(8, 64, 0), ToGoSearch.Travel.WALK);
        check(!result.complete(), "separate End islands are not a complete walking route");
        check(result.points().stream().allMatch(point -> point.x() <= 2), "partial End route stops on the supported island");
        Grid unloaded = new Grid();
        for (int x = 0; x < 30; x++) unloaded.solid(x, 63, 0);
        unloaded.loadedMaxX = 15;
        result = find(unloaded, p(0, 64, 0), p(29, 64, 0), ToGoSearch.Travel.WALK);
        check(!result.complete(), "missing chunks do not count as empty terrain");
        check(result.points().stream().allMatch(point -> point.x() <= 15), "route never enters an unloaded chunk");
        ToGoSearch.Point end = result.points().get(result.points().size() - 1);
        unloaded.loadedMaxX = 40;
        check(find(unloaded, end, p(29, 64, 0), ToGoSearch.Travel.WALK).complete(),
                "replanning after chunk load completes the remainder");
        check(find(islands, p(2, 64, 0), p(8, 64, 0), ToGoSearch.Travel.WALK).points().isEmpty(),
                "replanning at an unreachable edge makes no fake progress");
    }

    private static void bridgeAndFlightAreExplicit() {
        Grid grid = new Grid();
        grid.solid(0, 63, 0).solid(4, 63, 0);
        check(find(grid, p(0, 64, 0), p(4, 64, 0), ToGoSearch.Travel.BRIDGE).complete(),
                "explicit bridge mode can route level gaps");
        check(!find(grid, p(0, 64, 0), p(0, 69, 0), ToGoSearch.Travel.BRIDGE).complete(),
                "bridge mode cannot invent vertical towers");
        check(find(grid, p(0, 64, 0), p(0, 69, 0), ToGoSearch.Travel.FLY).complete(),
                "flight permits vertical air travel");
        grid.loadedMaxX = 2;
        ToGoSearch.Result route = find(grid, p(0, 64, 0), p(5, 64, 0), ToGoSearch.Travel.FLY);
        check(!route.complete() && route.points().stream().allMatch(point -> point.x() <= 2),
                "flight also treats unknown terrain as blocked");
        Grid near = new Grid();
        near.solid(0, 63, 0);
        check(!find(near, p(0, 64, 0), p(2, 64, 0), ToGoSearch.Travel.WALK).complete(),
                "being within three blocks is not completion across a void");
    }

    private static void boundedSearch() {
        Grid grid = new Grid();
        ToGoSearch.Result route = ToGoSearch.find(grid, p(0, 64, 0), p(1000000, 64, 0), ToGoSearch.Travel.FLY, 20);
        check(!route.complete() && route.points().size() <= 21, "search respects the node budget");
        check(ToGoSearch.find(grid, p(0, 64, 0), p(0, 64, 0), ToGoSearch.Travel.FLY, 20).complete(),
                "identical start/goal produces one complete point");
    }

    private static void orderedTracker() {
        ToGoRouteTracker tracker = new ToGoRouteTracker(List.of(p(0, 64, 0), p(10, 64, 0), p(10, 64, 10)));
        check(tracker.update(0.5, 64, 0.5, false) == 1, "start waypoint is consumed");
        check(tracker.update(6.0, 64, 0.5, false) == 1, "nearest-node midpoint cannot skip the corner");
        check(tracker.update(10.5, 64, 8.5, false) == 1, "a nearby later leg does not skip an unreached bend");
        check(tracker.update(10.5, 64, 0.5, false) == 2, "corner advances when actually reached");
        check(tracker.update(10.5, 64, 10.5, false) == 3 && tracker.finished(), "last point finishes in order");
        tracker = new ToGoRouteTracker(List.of(p(0, 70, 0)));
        check(tracker.update(0.5, 64, 0.5, true) == 0, "flight arrival also requires matching height");
        check(tracker.update(0.5, 70, 0.5, true) == 1, "flight tracker accepts matching height");
        tracker = new ToGoRouteTracker(List.of(p(-1, -32, -1)));
        check(tracker.update(-0.5, -32, -0.5, false) == 1, "negative coordinates use block centers");
    }

    private static void flightTrackerPreservesTurns() {
        ToGoRouteTracker tracker = new ToGoRouteTracker(List.of(
                p(0, 64, 0), p(1, 64, 0), p(1, 64, 1), p(1, 64, 2)));
        check(tracker.update(0.5D, 64D, 0.5D, true) == 1,
                "flight consumes its start point but not nearby points around a turn");
        check(tracker.update(1.5D, 64D, 0.5D, true) == 2,
                "flight advances through the first planned leg");
        check(tracker.update(1.5D, 64D, 2.5D, true) == 4 && tracker.finished(),
                "flight may advance over multiple collinear points after passing their segments");

        tracker = new ToGoRouteTracker(List.of(p(0, 64, 0), p(0, 65, 0), p(1, 65, 0)));
        check(tracker.update(0.5D, 64D, 0.5D, true) == 1,
                "flight does not skip a vertical route leg while still at its start height");
        check(tracker.update(0.5D, 65D, 0.5D, true) == 2,
                "flight advances after reaching the planned height");
    }

    private static void nativeCoordinates() {
        for (int x : new int[]{-30000000, -16, -1, 0, 1, 30000000}) {
            for (int z : new int[]{-30000000, -1, 0, 123, 30000000}) {
                for (int y : new int[]{-64, 0, 1, 64, 127, 319}) {
                    long packed = ((long) x & 0x3FFFFFFL) << 38
                            | ((long) y & 0xFFFL) << 26 | ((long) z & 0x3FFFFFFL);
                    check(ToGoSearch.unpackNative(packed).equals(p(x, y, z)),
                            "native legacy packing preserves signed x/y/z and correct Y bit offset");
                }
            }
        }
    }

    private static ToGoSearch.Result find(Grid grid, ToGoSearch.Point start, ToGoSearch.Point goal, ToGoSearch.Travel travel) {
        return ToGoSearch.find(grid, start, goal, travel, 2000);
    }

    private static ToGoSearch.Point p(int x, int y, int z) { return new ToGoSearch.Point(x, y, z); }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static final class Grid implements ToGoSearch.Terrain {
        private final Set<ToGoSearch.Point> solids = new HashSet<>();
        private int loadedMaxX = 100;

        private Grid solid(int x, int y, int z) { solids.add(p(x, y, z)); return this; }

        @Override
        public boolean clear(int x, int y, int z) {
            return x >= -100 && x <= loadedMaxX && Math.abs(z) <= 100 && y >= -64 && y < 320
                    && !solids.contains(p(x, y, z)) && !solids.contains(p(x, y + 1, z));
        }

        @Override
        public boolean supported(int x, int y, int z) {
            return clear(x, y, z) && solids.contains(p(x, y - 1, z));
        }
    }
}
