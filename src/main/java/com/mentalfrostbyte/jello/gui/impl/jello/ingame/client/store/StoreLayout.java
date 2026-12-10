package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store;

import com.mentalfrostbyte.jello.util.client.render.ui.UiScreenLayout;

/** Logical-pixel geometry shared by painting, clipped hit testing and the Jello Maps window. */
public record StoreLayout(int x, int y, int width, int height, int sidebar, int padding,
                          int contentX, int contentWidth, int feedY, int feedHeight) {
    public static StoreLayout fit(int viewportWidth, int viewportHeight) {
        UiScreenLayout.Window window = UiScreenLayout.jelloWindow(viewportWidth, viewportHeight);
        int width = window.width(), height = window.height();
        int sidebar = width < 620 ? Math.min(64, width / 4) : 152;
        int padding = width < 700 ? 16 : 22;
        int contentX = sidebar + padding;
        int contentWidth = Math.max(1, width - sidebar - padding * 2);
        int feedY = Math.min(contentWidth < 470 ? 206 : 170, Math.max(0, height - 40));
        return new StoreLayout(window.x(), window.y(), width, height, sidebar, padding,
                contentX, contentWidth, feedY, Math.max(1, height - feedY - 18));
    }
    /** Keep discovery compact enough to show a shelf in the standard Maps-sized window. */
    public int heroHeight() { return Math.max(174, Math.min(220, Math.round(contentWidth * 9F / 16F))); }
    public boolean iconSidebar() { return sidebar <= 64; }
    public boolean compact() { return contentWidth < 500; }
    public static float clampScroll(float value, float content, float viewport) {
        return Math.max(0, Math.min(value, Math.max(0, content - viewport)));
    }
}
