package com.mentalfrostbyte.jello.gui.impl.jello.ingame.options;

import com.mentalfrostbyte.jello.util.client.render.ui.UiRect;

/** One local geometry source for the animated waypoint drop target and its native sprite. */
final class WaypointTrashTarget {
    static final int IMAGE_WIDTH = 22, IMAGE_HEIGHT = 26;
    private WaypointTrashTarget() { }

    static UiRect bounds(int width, int height, float progress) {
        float p = Float.isFinite(progress) ? Math.max(0, Math.min(1, progress)) : 0;
        double slide = Math.round((1 - p) * (1 - p) * 30);
        return new UiRect(10 - slide, Math.max(0, height - 50), 40, 40);
    }

    static UiRect icon(UiRect target) {
        return new UiRect(target.x() + (target.width() - IMAGE_WIDTH) / 2,
                target.y() + (target.height() - IMAGE_HEIGHT) / 2, IMAGE_WIDTH, IMAGE_HEIGHT);
    }

    static boolean contains(int width, int height, float progress, double localX, double localY) {
        return progress > 0 && bounds(width, height, progress)
                .intersect(new UiRect(0, 0, width, height)).contains(localX, localY);
    }
}
