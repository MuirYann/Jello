package com.mentalfrostbyte.jello.util.game.world.pathing;

import java.util.List;

/** Tracks reached waypoints in order; spatially close later bends must not skip a corner. */
public final class ToGoRouteTracker {
    private final List<ToGoSearch.Point> points;
    private int index;

    public ToGoRouteTracker(List<ToGoSearch.Point> points) {
        this.points = points == null ? List.of() : List.copyOf(points);
    }

    public int update(double x, double y, double z, boolean flying) {
        double tolerance = flying ? 0.65D : 0.38D;
        double verticalTolerance = flying ? 0.65D : 0.7D;
        while (this.index < this.points.size()) {
            ToGoSearch.Point point = this.points.get(this.index);
            double dx = point.x() + 0.5D - x;
            double dz = point.z() + 0.5D - z;
            boolean inStartCell = this.index == 0
                    && (int) Math.floor(x) == point.x() && (int) Math.floor(z) == point.z()
                    && Math.abs(point.y() - y) <= (flying ? 1.5D : 0.7D);
            boolean close = dx * dx + dz * dz <= tolerance * tolerance
                    && Math.abs(point.y() - y) <= verticalTolerance;
            if (!inStartCell && !close && !passedWaypoint(this.index, x, y, z, tolerance, verticalTolerance)) {
                break;
            }
            this.index++;
        }
        return this.index;
    }

    private boolean passedWaypoint(int waypoint, double x, double y, double z,
                                   double horizontalTolerance, double verticalTolerance) {
        if (waypoint <= 0) {
            return false;
        }
        ToGoSearch.Point from = this.points.get(waypoint - 1);
        ToGoSearch.Point to = this.points.get(waypoint);
        double sx = to.x() - from.x();
        double sy = to.y() - from.y();
        double sz = to.z() - from.z();
        double lengthSquared = sx * sx + sy * sy + sz * sz;
        if (lengthSquared == 0.0D) {
            return false;
        }

        double rx = x - (from.x() + 0.5D);
        double ry = y - from.y();
        double rz = z - (from.z() + 0.5D);
        double progress = (rx * sx + ry * sy + rz * sz) / lengthSquared;
        if (progress < 1.0D) {
            return false;
        }

        double offX = rx - sx * progress;
        double offY = ry - sy * progress;
        double offZ = rz - sz * progress;
        return offX * offX + offZ * offZ <= horizontalTolerance * horizontalTolerance
                && Math.abs(offY) <= verticalTolerance;
    }

    public int index() {
        return this.index;
    }

    public boolean finished() {
        return this.index >= this.points.size();
    }
}
