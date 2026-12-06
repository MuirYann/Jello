package com.mentalfrostbyte.jello.gui.base.elements.impl.image.types;

public final class SpriteSheetLayoutCheck {
    private static int assertions;

    private SpriteSheetLayoutCheck() { }

    public static void main(String[] args) {
        SpriteSheetLayout checkbox = SpriteSheetLayout.of(32, 18, 16, 18, 2);
        check(checkbox.getTotalFrames() == 2, "checkbox frame count");
        check(checkbox.sourceX(0) == 0 && checkbox.sourceY(0) == 0, "unchecked frame source");
        check(checkbox.sourceX(1) == 16 && checkbox.sourceY(1) == 0, "checked frame source");
        check(checkbox.getFrameWidth() == 16 && checkbox.getFrameHeight() == 18, "checkbox crop size");

        SpriteSheetLayout rows = SpriteSheetLayout.of(48, 36, 16, 18, 6);
        check(rows.sourceX(2) == 32 && rows.sourceY(2) == 0, "last frame on first row");
        check(rows.sourceX(3) == 0 && rows.sourceY(3) == 18, "first frame on second row");
        check(rows.sourceX(5) == 32 && rows.sourceY(5) == 18, "last frame on second row");

        expectInvalid(() -> SpriteSheetLayout.of(32, 18, 40, 18, 20), "zero-column atlas rejected");
        expectInvalid(() -> SpriteSheetLayout.of(32, 18, 16, 18, 3), "too many frames rejected");
        expectInvalid(() -> SpriteSheetLayout.of(32, 18, 0, 18, 1), "zero frame size rejected");
        System.out.println("PASSED: " + assertions + " sprite-sheet layout assertions");
    }

    private static void expectInvalid(Runnable action, String message) {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (IllegalArgumentException expected) {
            assertions++;
        }
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
