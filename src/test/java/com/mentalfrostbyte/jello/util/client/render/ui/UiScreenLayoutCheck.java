package com.mentalfrostbyte.jello.util.client.render.ui;

/** Standalone viewport fit, title alignment and opening-animation coordinate regressions. */
public final class UiScreenLayoutCheck {
    private static int assertions;

    public static void main(String[] args) {
        int[][] windows = {{320, 240}, {800, 600}, {1280, 720}, {1920, 1080}, {2560, 1600}, {1000, 300}};
        float[] dpis = {1.0F, 1.5F, 1.75F, 2.0F};
        for (int[] window : windows) {
            for (float dpi : dpis) {
                int width = (int) Math.ceil(window[0] / dpi);
                int height = (int) Math.ceil(window[1] / dpi);
                UiScreenLayout.Fit fit = UiScreenLayout.fit(width, height, 1060, 467, 20, 80, 20, 25, 20);
                check(fit.scale() > 0 && fit.scale() <= 1, "finite bounded fit at " + width + "x" + height);
                UiTransform keyboard = UiTransform.component(fit.x(), fit.y(), 1060, 467,
                        fit.scale(), fit.scale(), 0, 0);
                UiRect visual = keyboard.bounds(new UiRect(-20, -80, 1100, 572));
                check(visual.x() >= 19 && visual.right() <= width - 19, "keyboard shadow/title fits viewport width");
                check(visual.y() >= 19 && visual.bottom() <= height - 19, "keyboard shadow/title fits viewport height");
                near(width * 0.5, visual.x() + visual.width() * 0.5, 1.0, "visual group centered horizontally");
                near(height * 0.5, visual.y() + visual.height() * 0.5, 1.0, "asymmetric title inset centered vertically");
                near(keyboard.x(0, 0), keyboard.x(0, -70), 0.00001, "title follows keyboard visual left edge");

                for (float progress : new float[]{0, .05F, .25F, .5F, .75F, 1}) {
                    UiTransform content = UiScreenLayout.openingTransform(width, height, progress);
                    near(width * .5, content.x(width * .5, height * .5), .0001, "opening preserves center x");
                    near(height * .5, content.y(width * .5, height * .5), .0001, "opening preserves center y");
                    UiTransform keyTransform = content.multiply(keyboard);
                    double screenX = keyTransform.x(153, 92), screenY = keyTransform.y(153, 92);
                    UiTransform.Point local = keyTransform.inverse(screenX, screenY);
                    near(153, local.x(), .0001, "pointer inversion follows fitted animated keyboard x");
                    near(92, local.y(), .0001, "pointer inversion follows fitted animated keyboard y");
                    UiTransform.Point popoverAnchor = content.inverse(screenX, screenY);
                    near(screenX, content.x(popoverAnchor.x(), popoverAnchor.y()), .0001, "popover matches key screen x");
                    near(screenY, content.y(popoverAnchor.x(), popoverAnchor.y()), .0001, "popover matches key screen y");
                }
            }
        }
        for (boolean closing : new boolean[]{false, true}) {
            for (float progress : new float[]{0, .1F, .5F, .9F, 1}) {
                UiTransform modal = UiScreenLayout.modalTransform(1200, 800, progress, closing);
                UiTransform card = modal.translate(350, 100);
                double x = card.x(30, 80), y = card.y(30, 80);
                UiTransform.Point local = card.inverse(x, y);
                near(30, local.x(), .0001, "modal search pointer x follows content only");
                near(80, local.y(), .0001, "modal search pointer y follows content only");
                UiTransform.Point outside = modal.inverse(modal.x(349, 100), modal.y(349, 100));
                check(outside.x() < 350, "modal outside-click test uses inverse animated card coordinates");
                if (closing) near(.8F + .2F * (2 * progress - progress * progress), modal.m00(), .000001,
                        "closing modal preserves its quadratic content curve");
            }
        }
        UiScreenLayout.Fit large = UiScreenLayout.fit(1920, 1080, 1060, 467, 20, 80, 20, 25, 20);
        near(1, large.scale(), 0, "large viewport uses full keyboard size instead of fixed 40 percent");
        UiTransform settled = UiScreenLayout.openingTransform(1200, 800, 1);
        near(1, settled.m00(), .000001, "settled contents are one-to-one");
        near(0, settled.tx(), .000001, "settled contents have no animation offset");
        System.out.println("PASSED: " + assertions + " screen layout assertions");
    }

    private static void near(double expected, double actual, double tolerance, String message) {
        check(Double.isFinite(actual) && Math.abs(expected - actual) <= tolerance,
                message + ": " + actual + " != " + expected);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
