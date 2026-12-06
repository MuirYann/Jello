package com.mentalfrostbyte.jello.util.client.render.ui;

/** A logical rectangle. Bounds are half-open, just like framebuffer scissors. */
public record UiRect(double x, double y, double width, double height) {
    public static UiRect edges(double left, double top, double right, double bottom) {
        return new UiRect(left, top, Math.max(0.0, right - left), Math.max(0.0, bottom - top));
    }

    public double right() { return x + width; }
    public double bottom() { return y + height; }
    public boolean isEmpty() {
        return !(width > 0.0 && height > 0.0) || !Double.isFinite(x) || !Double.isFinite(y)
                || !Double.isFinite(right()) || !Double.isFinite(bottom());
    }
    public boolean contains(double px, double py) {
        return !isEmpty() && px >= x && py >= y && px < right() && py < bottom();
    }
    public UiRect intersect(UiRect other) {
        return edges(Math.max(x, other.x), Math.max(y, other.y),
                Math.min(right(), other.right()), Math.min(bottom(), other.bottom()));
    }
}
