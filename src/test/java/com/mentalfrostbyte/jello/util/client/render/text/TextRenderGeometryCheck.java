package com.mentalfrostbyte.jello.util.client.render.text;

import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;

/** CPU-only regression checks for device-scale text rasterization and pixel snapping. */
public final class TextRenderGeometryCheck {
    private static int checks;

    private TextRenderGeometryCheck() { }

    public static void main(String[] args) {
        scaleUsesDpiAndComponentTransform();
        scaleHandlesRotationAndAnisotropy();
        scaleHasMemorySafetyBounds();
        snappingUsesTransformedFramebufferOrigin();
        singularTransformDoesNotProduceNonFiniteCoordinates();
        preservesMixedScriptLayoutMetrics();
        System.out.println("TextRenderGeometryCheck: " + checks + " checks passed");
    }

    private static void scaleUsesDpiAndComponentTransform() {
        UiTransform transform = UiTransform.IDENTITY.translate(30, 20).scale(1.25, 0.75);
        near(1.875, TextRenderGeometry.rasterScale(1.5, transform), "DPI x component scale");
        near(1.0, TextRenderGeometry.rasterScale(.75, UiTransform.IDENTITY), "never undersample below one pixel");
    }

    private static void scaleHandlesRotationAndAnisotropy() {
        UiTransform rotated = UiTransform.IDENTITY.rotate(Math.PI / 4);
        near(2.0, TextRenderGeometry.rasterScale(2.0, rotated), "rotation preserves device scale");
        UiTransform sheared = new UiTransform(1, 0, 1, 2, 0, 0);
        near(2.0 * Math.sqrt(5.0), TextRenderGeometry.rasterScale(1.0, sheared), "largest sheared basis prevents undersampling");
    }

    private static void scaleHasMemorySafetyBounds() {
        near(TextRenderGeometry.MAX_RASTER_SCALE,
                TextRenderGeometry.rasterScale(100.0, UiTransform.IDENTITY), "raster scale is bounded");
        near(1.0, TextRenderGeometry.rasterScale(Double.NaN, UiTransform.IDENTITY), "invalid scale fallback");
    }

    private static void snappingUsesTransformedFramebufferOrigin() {
        UiTransform transform = UiTransform.IDENTITY.translate(10.25, 7.75).scale(1.5, 1.25);
        double ppu = 1.5;
        UiTransform.Point original = new UiTransform.Point(3.2, 4.4);
        UiTransform.Point snapped = TextRenderGeometry.snapOrigin(original.x(), original.y(), ppu, transform);
        double pixelX = transform.x(snapped.x(), snapped.y()) * ppu;
        double pixelY = transform.y(snapped.x(), snapped.y()) * ppu;
        near(Math.rint(pixelX), pixelX, "snapped framebuffer x");
        near(Math.rint(pixelY), pixelY, "snapped framebuffer y");
        double originalScreenX = transform.x(original.x(), original.y()) * ppu;
        double originalScreenY = transform.y(original.x(), original.y()) * ppu;
        check(Math.abs(pixelX - originalScreenX) <= .5 + 1e-9, "pixel snapping moves no more than half a pixel x");
        check(Math.abs(pixelY - originalScreenY) <= .5 + 1e-9, "pixel snapping moves no more than half a pixel y");
    }

    private static void singularTransformDoesNotProduceNonFiniteCoordinates() {
        UiTransform singular = UiTransform.IDENTITY.scale(0, 1);
        UiTransform.Point point = TextRenderGeometry.snapOrigin(2.25, 4.5, 2.0, singular);
        near(2.25, point.x(), "singular x remains unchanged");
        near(4.5, point.y(), "singular y remains unchanged");
    }

    private static void preservesMixedScriptLayoutMetrics() {
        FontSpec spec = FontSpec.of(FontSpec.fallbackFont().deriveFont(16.0F));
        TextLayout latin = TextLayouts.layout(spec, "Sigma 123");
        TextLayout mixed = TextLayouts.layout(spec, "Sigma 世界");
        check(latin.getAdvance() > 0 && mixed.getAdvance() > latin.getAdvance(), "mixed scripts retain shaped advance");
        check(mixed.getHeight() > 0 && mixed.getText().equals("Sigma 世界"), "mixed-script layout remains intact");
    }

    private static void near(double expected, double actual, String label) {
        check(Math.abs(expected - actual) <= 1.0e-5, label + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        ++checks;
        if (!condition) throw new AssertionError(message);
    }
}
