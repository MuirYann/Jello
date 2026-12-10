package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.chat;

import com.mentalfrostbyte.jello.util.client.render.ui.UiScreenLayout;

/** Chat-only logical geometry; the window fits inside the same centered bounds as Maps/Store. */
public record ChatLayout(int x, int y, int width, int height, float scale, int sidebar,
                         int bodyY, int bodyHeight, int conversationX, int conversationWidth) {
    public static ChatLayout fit(int viewportWidth, int viewportHeight) {
        UiScreenLayout.Window bounds = UiScreenLayout.jelloWindow(viewportWidth, viewportHeight);
        // Keep a useful transcript and fixed composer instead of squeezing controls into tiny windows.
        int width = Math.max(600, bounds.width());
        int height = Math.max(390, bounds.height());
        int availableWidth = Math.max(1, Math.min(bounds.width(), viewportWidth - 24));
        int availableHeight = Math.max(1, Math.min(bounds.height(), viewportHeight - 24));
        UiScreenLayout.Fit fit = UiScreenLayout.fit(availableWidth, availableHeight,
                width, height, 0, 0, 0, 0, 0);
        int sidebar = width < 740 ? 188 : 210;
        int conversationX = sidebar + 28;
        return new ChatLayout((viewportWidth - width) / 2, (viewportHeight - height) / 2,
                width, height, fit.scale(), sidebar, 68, height - 102,
                conversationX, width - conversationX - 14);
    }

    public int navigationY() { return 156; }
    public int navigationHeight() { return bodyHeight - navigationY() - 51; }
    public int transcriptY() { return 66; }
    public int transcriptHeight() { return bodyHeight - transcriptY() - 79; }
    public int composerY() { return bodyHeight - 65; }
}
