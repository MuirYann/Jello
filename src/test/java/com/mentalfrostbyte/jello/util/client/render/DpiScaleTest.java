package com.mentalfrostbyte.jello.util.client.render;

/**
 * Standalone regression checks; no Minecraft, OpenGL or test framework is required.
 * Run this class with its main method after compiling it together with DpiScale.
 */
public final class DpiScaleTest {
    private static int assertions;

    private DpiScaleTest() {
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        testSupportedScalesAndDimensions();
        testUnsupportedScales();
        testDefaultMouseCompatibility();
        testResizedWindows();
        testRestoredPanelBounds();
        testCompactDropdownBounds();
        System.out.println("PASSED: " + assertions + " DPI coordinate assertions");
    }

    private static void testSupportedScalesAndDimensions() {
        int[] percentages = {100, 150, 175, 200};
        int[] widths = {2560, 1707, 1463, 1280};
        int[] heights = {1600, 1067, 915, 800};
        for (int index = 0; index < percentages.length; index++) {
            int percentage = percentages[index];
            float scale = DpiScale.multiplier(percentage);
            check(scale == percentage / 100.0F, "supported percentage " + percentage);
            check(DpiScale.logicalSize(2560, scale) == widths[index], "2560px width at " + percentage);
            check(DpiScale.logicalSize(1600, scale) == heights[index], "1600px height at " + percentage);
            check(DpiScale.logicalMouse(-100, 2560, scale) == 0, "left clamp at " + percentage);
            check(DpiScale.logicalMouse(3000, 2560, scale) == (int) (2560 / scale), "right clamp at " + percentage);
            for (int logicalX = 0; logicalX < widths[index] - 1; logicalX += 13) {
                double windowX = logicalX * (double) scale + 0.1;
                int mouseX = DpiScale.logicalMouse(windowX, 2560, scale);
                check(mouseX == logicalX, "render/input round trip at " + percentage + "/" + logicalX);
                for (float nativeScale : new float[]{1.0F, 1.25F, 1.5F, 2.0F}) {
                    double renderPixel = mouseX * (double) scale * nativeScale;
                    double pointerPixel = windowX * nativeScale;
                    check(pointerPixel >= renderPixel && pointerPixel - renderPixel < scale * nativeScale,
                            "framebuffer/input alignment at " + percentage + "/" + nativeScale);
                }
            }
        }
    }

    private static void testUnsupportedScales() {
        for (int invalid : new int[]{-1, 0, 125, 149, 151, 176, 201, Integer.MAX_VALUE}) {
            check(DpiScale.normalize(invalid) == 100, "invalid percentage falls back to 100: " + invalid);
            check(DpiScale.multiplier(invalid) == 1.0F, "invalid percentage uses default coordinates: " + invalid);
        }
    }

    private static void testDefaultMouseCompatibility() {
        for (int x = 0; x < 2560; x++) {
            check(DpiScale.logicalMouse(x + 0.75, 2560, 1.0F) == x, "100% pointer compatibility at " + x);
        }
        check(DpiScale.logicalSize(0, 2.0F) == 1, "minimized window avoids zero dimensions");
    }

    private static void testRestoredPanelBounds() {
        check(DpiScale.clampPanelCoordinate(2300, 200, 1280, 96) == 1184,
                "100%-to-200% saved panel keeps 96px of its title reachable");
        check(DpiScale.clampPanelCoordinate(1200, 350, 800, 60) == 740,
                "saved panel keeps 60px of its title vertically reachable");
        check(DpiScale.clampPanelCoordinate(500, 200, 1280, 96) == 500,
                "normal panel position is preserved");
        check(DpiScale.clampPanelCoordinate(1280, 350, 1600, 60) == 1280,
                "valid saved header position remains unchanged at 100%");
        check(DpiScale.clampPanelCoordinate(-200, 200, 1280, 96) == 0,
                "negative saved positions recover their title");
        check(DpiScale.clampPanelCoordinate(100, 200, 48, 96) == 0,
                "oversized panel uses all available title space");
        check(DpiScale.clampPanelCoordinate(100, 16, 100, 96) == 84,
                "small panels remain completely visible");
    }

    private static void testCompactDropdownBounds() {
        check(DpiScale.dropdownRowHeight(276, 24, 4, 32) == 32,
                "1200x600 at 200% retains full-sized selectable DPI rows");
        check(DpiScale.dropdownRowHeight(105, 24, 4, 32) == 16,
                "320x240 at 200% fits all DPI choices within the logical panel");
        for (int availableHeight = 6; availableHeight <= 480; availableHeight++) {
            int labelHeight = availableHeight >= 32 ? 24 : 0;
            int rowHeight = DpiScale.dropdownRowHeight(availableHeight, labelHeight, 4, 32);
            check(rowHeight >= 1 && rowHeight <= 32, "bounded DPI row height at " + availableHeight);
            check(labelHeight + 5 * rowHeight + 1 <= availableHeight,
                    "header and all four DPI choices fit at " + availableHeight);
        }
    }

    private static void testResizedWindows() {
        for (int windowSize : new int[]{1, 319, 320, 600, 768, 1080, 1366, 2560}) {
            for (int percentage : new int[]{100, 150, 175, 200}) {
                float scale = DpiScale.multiplier(percentage);
                int logicalSize = DpiScale.logicalSize(windowSize, scale);
                check(logicalSize * (double) scale >= windowSize,
                        "logical viewport covers resized window at " + windowSize + "/" + percentage);
                check((logicalSize - 1) * (double) scale < windowSize,
                        "logical viewport rounds up by less than one unit at " + windowSize + "/" + percentage);
                int lastPixel = DpiScale.logicalMouse(windowSize - 0.01, windowSize, scale);
                check(lastPixel >= 0 && lastPixel < logicalSize,
                        "last visible pointer remains in viewport at " + windowSize + "/" + percentage);
            }
        }
    }
}
