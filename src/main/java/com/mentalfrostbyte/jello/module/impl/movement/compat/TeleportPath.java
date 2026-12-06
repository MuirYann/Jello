package com.mentalfrostbyte.jello.module.impl.movement.compat;

import java.util.ArrayList;
import java.util.List;

/** Finite, bounded straight-line steps for the retained Jello click teleport frontend. */
public final class TeleportPath {
    private TeleportPath() {
    }

    public record Point(double x, double y, double z) {
    }

    /** Excludes the origin and includes the exact destination, including sub-step distances. */
    public static List<Point> steps(Point from, Point to, double maximumStep) {
        double dx = to.x() - from.x();
        double dy = to.y() - from.y();
        double dz = to.z() - from.z();
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!Double.isFinite(distance) || !Double.isFinite(maximumStep) || maximumStep <= 0.0) {
            throw new IllegalArgumentException("Teleport path must be finite with a positive step");
        }
        int count = Math.max(1, (int) Math.ceil(distance / maximumStep));
        if (count > 2048) {
            throw new IllegalArgumentException("Teleport path exceeds the local step budget");
        }
        List<Point> result = new ArrayList<>(count);
        for (int step = 1; step <= count; step++) {
            double fraction = (double) step / count;
            result.add(step == count ? to : new Point(from.x() + dx * fraction,
                    from.y() + dy * fraction, from.z() + dz * fraction));
        }
        return result;
    }
}
