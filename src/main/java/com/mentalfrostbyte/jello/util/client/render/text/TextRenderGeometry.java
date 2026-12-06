package com.mentalfrostbyte.jello.util.client.render.text;

import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;

/** Device-pixel raster scale and origin snapping for text drawn in UI coordinates. */
public final class TextRenderGeometry {
    /** Bounds exceptional DPI/animation transforms before they allocate unbounded rasters. */
    public static final float MAX_RASTER_SCALE = 8.0F;

    private TextRenderGeometry() { }

    /**
     * Returns framebuffer pixels per local text unit after the complete UI affine transform.
     * The largest basis-vector length avoids under-sampling rotated, sheared or anisotropic text.
     */
    public static float rasterScale(double pixelsPerUnit, UiTransform transform) {
        if (transform == null || !Double.isFinite(pixelsPerUnit) || pixelsPerUnit <= 0.0) return 1.0F;
        double xScale = Math.hypot(transform.m00(), transform.m10());
        double yScale = Math.hypot(transform.m01(), transform.m11());
        double effective = pixelsPerUnit * Math.max(xScale, yScale);
        if (!Double.isFinite(effective) || effective <= 0.0) return 1.0F;
        return (float) Math.max(1.0, Math.min(MAX_RASTER_SCALE, effective));
    }

    /**
     * Moves a text origin by the smallest local-space offset that rounds its transformed
     * framebuffer position to a device-pixel center. Singular transforms are left untouched.
     */
    public static UiTransform.Point snapOrigin(double x, double y, double pixelsPerUnit, UiTransform transform) {
        if (transform == null || !Double.isFinite(x) || !Double.isFinite(y)
                || !Double.isFinite(pixelsPerUnit) || pixelsPerUnit <= 0.0) {
            return new UiTransform.Point(x, y);
        }
        double screenX = transform.x(x, y);
        double screenY = transform.y(x, y);
        double snappedX = Math.rint(screenX * pixelsPerUnit) / pixelsPerUnit;
        double snappedY = Math.rint(screenY * pixelsPerUnit) / pixelsPerUnit;
        UiTransform.Point local = transform.inverse(snappedX, snappedY);
        if (!Double.isFinite(local.x()) || !Double.isFinite(local.y())) return new UiTransform.Point(x, y);
        return local;
    }
}
