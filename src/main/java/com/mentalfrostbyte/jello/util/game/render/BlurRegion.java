package com.mentalfrostbyte.jello.util.game.render;

/** Pixel coverage belongs to one scene and only to the last completed blur. */
final class BlurRegion {
    int left;
    int top;
    int right;
    int bottom;

    void invalidate() {
        left = top = right = bottom = 0;
    }

    boolean set(int x, int y, int width, int height, int framebufferWidth, int framebufferHeight) {
        left = (int) Math.max(0L, Math.min((long) framebufferWidth, x));
        top = (int) Math.max(0L, Math.min((long) framebufferHeight, y));
        right = (int) Math.max(0L, Math.min((long) framebufferWidth, (long) x + width));
        bottom = (int) Math.max(0L, Math.min((long) framebufferHeight, (long) y + height));
        if (width <= 0 || height <= 0 || right <= left || bottom <= top) {
            invalidate();
            return false;
        }
        return true;
    }

    boolean covers(int x, int y, int width, int height) {
        return right > left && bottom > top && width > 0 && height > 0
                && x >= left && y >= top
                && (long) x + width <= right && (long) y + height <= bottom;
    }

    int firstPassTop(int radius) {
        return Math.max(0, top - radius);
    }

    int firstPassBottom(int radius, int framebufferHeight) {
        return (int) Math.min(framebufferHeight, (long) bottom + radius);
    }
}
