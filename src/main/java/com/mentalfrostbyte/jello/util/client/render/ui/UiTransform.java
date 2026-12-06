package com.mentalfrostbyte.jello.util.client.render.ui;

/** Immutable affine transform shared by drawing, clipping and pointer hit testing. */
public record UiTransform(double m00, double m10, double m01, double m11, double tx, double ty) {
    public static final UiTransform IDENTITY = new UiTransform(1, 0, 0, 1, 0, 0);
    public record Point(double x, double y) { }

    /** this * other: other is applied first, matching OpenGL matrix composition. */
    public UiTransform multiply(UiTransform other) {
        return new UiTransform(
                m00 * other.m00 + m01 * other.m10, m10 * other.m00 + m11 * other.m10,
                m00 * other.m01 + m01 * other.m11, m10 * other.m01 + m11 * other.m11,
                m00 * other.tx + m01 * other.ty + tx, m10 * other.tx + m11 * other.ty + ty);
    }
    public UiTransform translate(double x, double y) {
        return multiply(new UiTransform(1, 0, 0, 1, x, y));
    }
    public UiTransform scale(double x, double y) {
        return multiply(new UiTransform(x, 0, 0, y, 0, 0));
    }
    public UiTransform rotate(double radians) {
        double c = Math.cos(radians), s = Math.sin(radians);
        return multiply(new UiTransform(c, s, -s, c, 0, 0));
    }
    public double x(double x, double y) { return m00 * x + m01 * y + tx; }
    public double y(double x, double y) { return m10 * x + m11 * y + ty; }
    public Point inverse(double x, double y) {
        double determinant = m00 * m11 - m01 * m10;
        if (!Double.isFinite(determinant) || Math.abs(determinant) < 1.0e-12) {
            return new Point(Double.NaN, Double.NaN);
        }
        double dx = x - tx, dy = y - ty;
        return new Point((m11 * dx - m01 * dy) / determinant, (m00 * dy - m10 * dx) / determinant);
    }
    /** All four corners are necessary for rotation, negative scale and shear. */
    public UiRect bounds(UiRect rectangle) {
        double x0 = x(rectangle.x(), rectangle.y()), y0 = y(rectangle.x(), rectangle.y());
        double x1 = x(rectangle.right(), rectangle.y()), y1 = y(rectangle.right(), rectangle.y());
        double x2 = x(rectangle.right(), rectangle.bottom()), y2 = y(rectangle.right(), rectangle.bottom());
        double x3 = x(rectangle.x(), rectangle.bottom()), y3 = y(rectangle.x(), rectangle.bottom());
        return UiRect.edges(Math.min(Math.min(x0, x1), Math.min(x2, x3)),
                Math.min(Math.min(y0, y1), Math.min(y2, y3)),
                Math.max(Math.max(x0, x1), Math.max(x2, x3)),
                Math.max(Math.max(y0, y1), Math.max(y2, y3)));
    }
    /** Local component coordinates -> parent coordinates, including visual offsets. */
    public static UiTransform component(double x, double y, double width, double height,
                                        double sx, double sy, double offsetX, double offsetY) {
        return new UiTransform(sx, 0, 0, sy,
                x + width * 0.5 + sx * (offsetX - width * 0.5),
                y + height * 0.5 + sy * (offsetY - height * 0.5));
    }
}
