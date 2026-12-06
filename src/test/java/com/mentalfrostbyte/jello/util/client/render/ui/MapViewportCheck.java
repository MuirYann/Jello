package com.mentalfrostbyte.jello.util.client.render.ui;

import com.mentalfrostbyte.jello.gui.base.elements.impl.maps.MapViewport;

/** Projection and drag checks which do not initialize Minecraft or OpenGL. */
public final class MapViewportCheck {
    private static int assertions;

    public static void main(String[] args) {
        for (int[] size : new int[][]{{590, 550}, {360, 600}, {851, 551}}) {
            for (int radius : new int[]{3, 8, 33}) {
                MapViewport viewport = new MapViewport(size[0], size[1], radius, -152.5, 248.25);
                double blockScale = Math.max(size[0], size[1]) / (32.0 * (radius - 1));
                UiTransform.Point center = viewport.worldToLocal(-153.5, 247.25);
                near(center.x(), size[0] / 2.0, "texture center x");
                near(center.y(), size[1] / 2.0, "texture center z");
                UiTransform.Point east = viewport.worldToLocal(-137.5, 247.25);
                near(east.x() - center.x(), 16.0 * blockScale, "one chunk east");
                near(east.y(), center.y(), "east does not change z");
                UiTransform.Point south = viewport.localToWorld(center.x(), center.y() + 16.0 * blockScale);
                near(south.x(), -153.5, "south does not change x");
                near(south.y(), 263.25, "positive screen y is south");

                for (double dpi : new double[]{1.0, 1.5, 1.75, 2.0}) {
                    UiTransform parent = UiTransform.IDENTITY.scale(dpi, dpi).translate(63, 42)
                            .rotate(0.13).scale(0.8, 1.1);
                    UiTransform map = parent.multiply(UiTransform.component(260, 65, size[0], size[1],
                            0.9, 1.05, 12, -8));
                    for (double[] block : new double[][]{{-160, 240}, {-1, -17}, {0, 0}, {-128.25, 256.5}}) {
                        UiTransform.Point local = viewport.worldToLocal(block[0], block[1]);
                        UiTransform.Point pointer = map.inverse(map.x(local.x(), local.y()), map.y(local.x(), local.y()));
                        UiTransform.Point clicked = viewport.localToWorld(pointer.x(), pointer.y());
                        near(clicked.x(), block[0], "transformed click x");
                        near(clicked.y(), block[1], "transformed click z");
                    }
                    double dragX = map.x(140, 110) - map.x(100, 90);
                    double dragY = map.y(140, 110) - map.y(100, 90);
                    UiTransform.Point before = map.inverse(map.x(100, 90), map.y(100, 90));
                    UiTransform.Point after = map.inverse(map.x(100, 90) + dragX, map.y(100, 90) + dragY);
                    double chunkDeltaX = (after.x() - before.x()) * viewport.chunksPerUnit();
                    double chunkDeltaZ = (after.y() - before.y()) * viewport.chunksPerUnit();
                    near(chunkDeltaX * 16.0 * blockScale, 40.0, "drag follows x pointer distance");
                    near(chunkDeltaZ * 16.0 * blockScale, 20.0, "drag follows y pointer distance");
                    MapViewport dragged = new MapViewport(size[0], size[1], radius,
                            viewport.centerX() - chunkDeltaX * 16.0, viewport.centerZ() - chunkDeltaZ * 16.0);
                    UiTransform.Point oldPin = viewport.worldToLocal(-160, 240);
                    UiTransform.Point newPin = dragged.worldToLocal(-160, 240);
                    near(newPin.x() - oldPin.x(), 40.0, "pan moves marker with cursor x");
                    near(newPin.y() - oldPin.y(), 20.0, "pan moves marker with cursor y");
                }
            }
        }
        System.out.println("PASSED: " + assertions + " map viewport assertions");
    }

    private static void near(double actual, double expected, String label) {
        assertions++;
        if (!Double.isFinite(actual) || Math.abs(actual - expected) > 1.0e-7) {
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
        }
    }
}
