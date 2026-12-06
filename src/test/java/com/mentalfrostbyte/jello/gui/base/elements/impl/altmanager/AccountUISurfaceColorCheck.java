package com.mentalfrostbyte.jello.gui.base.elements.impl.altmanager;

import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;

/** Pure regression check for selected/hovered AccountUI surface colors; no Minecraft or GL. */
public final class AccountUISurfaceColorCheck {
    private static int assertions;

    private AccountUISurfaceColorCheck() { }

    public static void main(String[] args) {
        boolean originalDarkMode = ClientColors.isDarkMode();
        try {
            checkPalette(false);
            checkPalette(true);
            System.out.println("PASSED: " + assertions + " AccountUI surface color assertions");
        } finally {
            ClientColors.setDarkMode(originalDarkMode);
        }
    }

    private static void checkPalette(boolean darkMode) {
        ClientColors.setDarkMode(darkMode);
        int base = ClientColors.LIGHT_GREYISH_BLUE.getColor();
        int accent = ClientColors.DEEP_TEAL.getColor();
        int idle = AccountUI.cardSurfaceColor(false, false);
        int hovered = AccountUI.cardSurfaceColor(false, true);
        int selected = AccountUI.cardSurfaceColor(true, false);
        int selectedAndHovered = AccountUI.cardSurfaceColor(true, true);

        check(idle == base, "idle row retains the base fill, darkMode=" + darkMode);
        check(hovered != idle, "hover fill differs from idle, darkMode=" + darkMode);
        check(selected != idle, "selected fill differs from idle, darkMode=" + darkMode);
        check(selectedAndHovered == selected, "selection takes precedence over hover, darkMode=" + darkMode);
        check(rgbDistance(selected, accent) < rgbDistance(hovered, accent),
                "selected fill has a stronger accent than hover, darkMode=" + darkMode);
        check(rgbDistance(hovered, accent) < rgbDistance(idle, accent),
                "hover fill has an accent without replacing selection, darkMode=" + darkMode);
        check((idle >>> 24) == 0xFF && (hovered >>> 24) == 0xFF && (selected >>> 24) == 0xFF,
                "surface colors keep their opaque source alpha, darkMode=" + darkMode);
    }

    private static int rgbDistance(int first, int second) {
        int red = ((first >>> 16) & 0xFF) - ((second >>> 16) & 0xFF);
        int green = ((first >>> 8) & 0xFF) - ((second >>> 8) & 0xFF);
        int blue = (first & 0xFF) - (second & 0xFF);
        return red * red + green * green + blue * blue;
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
