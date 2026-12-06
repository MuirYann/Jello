package com.mentalfrostbyte.jello.gui.base.elements.impl.maps;

import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;

/** Shared map projection in component-local coordinates, independent of DPI and parent transforms. */
public record MapViewport(double width, double height, int radius, double centerX, double centerZ) {
    public double unitsPerBlock() {
        return Math.max(width, height) / ((radius - 1) * 32.0);
    }

    public double chunksPerUnit() {
        return 1.0 / (unitsPerBlock() * 16.0);
    }

    public UiTransform.Point worldToLocal(double x, double z) {
        // Match the map texture's existing one-block marker offset.
        return new UiTransform.Point(width * 0.5 + (x - centerX + 1.0) * unitsPerBlock(),
                height * 0.5 + (z - centerZ + 1.0) * unitsPerBlock());
    }

    public UiTransform.Point localToWorld(double x, double y) {
        return new UiTransform.Point(centerX + (x - width * 0.5) / unitsPerBlock() - 1.0,
                centerZ + (y - height * 0.5) / unitsPerBlock() - 1.0);
    }
}
