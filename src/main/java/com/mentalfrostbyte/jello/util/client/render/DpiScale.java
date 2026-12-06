package com.mentalfrostbyte.jello.util.client.render;

/** Coordinate conversions shared by Jello layout, input and rendering. */
public final class DpiScale {
    private DpiScale() {
    }

    public static int normalize(int percent) {
        return percent == 150 || percent == 175 || percent == 200 ? percent : 100;
    }

    public static float multiplier(int percent) {
        return normalize(percent) / 100.0F;
    }

    public static int logicalSize(int windowSize, float multiplier) {
        return Math.max(1, (int) Math.ceil(windowSize / (double) multiplier));
    }

    public static int clampPanelCoordinate(int coordinate, int panelSize, int viewportSize, int minimumVisible) {
        int visibleSize = Math.min(Math.max(1, panelSize), Math.max(1, minimumVisible));
        int lastReachablePosition = Math.max(0, viewportSize - visibleSize);
        return Math.max(0, Math.min(coordinate, lastReachablePosition));
    }

    public static int dropdownRowHeight(int availableHeight, int labelHeight, int optionCount, int preferredHeight) {
        // Reserve space for the header, every option and the dropdown's bottom pixel.
        return Math.max(1, Math.min(preferredHeight, (availableHeight - labelHeight - 1) / (optionCount + 1)));
    }

    public static int logicalMouse(double coordinate, int windowSize, float multiplier) {
        double clamped = Math.max(0.0, Math.min(windowSize, coordinate));
        return (int) Math.floor(clamped / multiplier);
    }
}
