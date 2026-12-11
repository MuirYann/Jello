package com.mentalfrostbyte.jello.module.impl.render.jello.esp.util;

/** Projects an interpolated box using one camera snapshot, clipping edges at the near/far planes. */
public final class EspProjection {
    private static final int[][] EDGES = {{0,1},{0,2},{0,4},{1,3},{1,5},{2,3},{2,6},{3,7},{4,5},{4,6},{5,7},{6,7}};
    private final float[] model;
    private final float[] projection;
    private final int[] viewport;
    private final int framebufferHeight;
    private final float scale;

    public EspProjection(float[] model, float[] projection, int[] viewport, int framebufferHeight, float scale) {
        if (model.length != 16 || projection.length != 16 || viewport.length != 4
                || framebufferHeight <= 0 || viewport[2] <= 0 || viewport[3] <= 0 || !Float.isFinite(scale) || scale <= 0)
            throw new IllegalArgumentException("Invalid ESP projection frame");
        this.model = model.clone();
        this.projection = projection.clone();
        this.viewport = viewport.clone();
        this.framebufferHeight = framebufferHeight;
        this.scale = scale;
    }

    public Bounds projectBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double[][] corners = new double[8][];
        for (int i = 0; i < 8; i++) {
            corners[i] = transform(projection, transform(model, new double[]{
                    (i & 1) == 0 ? minX : maxX, (i & 2) == 0 ? minY : maxY, (i & 4) == 0 ? minZ : maxZ, 1}));
            for (double coordinate : corners[i]) if (!Double.isFinite(coordinate)) return null;
        }
        double left = Double.POSITIVE_INFINITY, top = left;
        double right = Double.NEGATIVE_INFINITY, bottom = right;
        for (int[] edge : EDGES) {
            double[] a = corners[edge[0]], b = corners[edge[1]];
            double from = 0, to = 1;
            // Homogeneous clipping avoids huge mirrored boxes when an entity crosses the camera.
            for (int plane = 0; plane < 3; plane++) {
                double start = plane == 0 ? a[3] + a[2] : plane == 1 ? a[3] - a[2] : a[3] - 1.0e-5;
                double end = plane == 0 ? b[3] + b[2] : plane == 1 ? b[3] - b[2] : b[3] - 1.0e-5;
                if (start < 0 && end < 0) { from = 1; to = 0; break; }
                if (start < 0) from = Math.max(from, start / (start - end));
                else if (end < 0) to = Math.min(to, start / (start - end));
            }
            if (from > to) continue;
            for (double t : new double[]{from, to}) {
                double w = a[3] + (b[3] - a[3]) * t;
                double x = viewport[0] + ((a[0] + (b[0] - a[0]) * t) / w + 1) * viewport[2] * 0.5;
                double y = framebufferHeight - viewport[1] - ((a[1] + (b[1] - a[1]) * t) / w + 1) * viewport[3] * 0.5;
                left = Math.min(left, x); right = Math.max(right, x);
                top = Math.min(top, y); bottom = Math.max(bottom, y);
            }
        }
        left = Math.max(viewport[0], left);
        right = Math.min(viewport[0] + viewport[2], right);
        top = Math.max(framebufferHeight - viewport[1] - viewport[3], top);
        bottom = Math.min(framebufferHeight - viewport[1], bottom);
        if (!(right > left && bottom > top)) return null;
        return new Bounds(left / scale, top / scale, right / scale, bottom / scale);
    }

    private static double[] transform(float[] m, double[] v) {
        double[] out = new double[4];
        for (int row = 0; row < 4; row++)
            out[row] = m[row] * v[0] + m[row + 4] * v[1] + m[row + 8] * v[2] + m[row + 12] * v[3];
        return out;
    }

    public record Bounds(double left, double top, double right, double bottom) { }
}
