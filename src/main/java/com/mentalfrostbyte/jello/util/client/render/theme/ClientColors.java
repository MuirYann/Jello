package com.mentalfrostbyte.jello.util.client.render.theme;

public enum ClientColors {
    DEEP_TEAL(-16711423),
    DARK_BLUE_GREY(-16723258),
    DARK_GREEN(-15698006),
    DARK_SLATE_GREY(-9581017),
    GREYISH_BLUE(-11231458),
    LIGHT_GREYISH_BLUE(-65794),
    DARK_PURPLE(-14163205),
    DARK_NAVY_BLUE(-16548724),
    MID_GREY(-6710887),
    DULL_GREEN(-12303292),
    PALE_YELLOW(-43691),
    DARK_OLIVE(-7864320),
    PALE_ORANGE(-21931),
    DARK_MAROON(-7846912),
    VERY_LIGHT_GREY(-171),
    DARK_MAUVE(-7829504),
    PALE_YELLOW_GREEN(-43521),
    PALE_RED(-7864184),
    BRIGHT_PINK(-16724271);

    private static volatile boolean darkMode = false;
    private final int color;

    ClientColors(int color) {
        this.color = color;
    }

                                                                  
    public static void setDarkMode(boolean enabled) {
        darkMode = enabled;
    }

    public static boolean isDarkMode() {
        return darkMode;
    }

       
                                                                                        
                                                                                           
                                                                       
       
    public static int resolve(int color) {
        switch (color) {
            case 0xFF010101:
            case 0xFFF1F2F5:
                return darkMode ? 0xFFF1F2F5 : 0xFF010101;
            case 0xFFFEFEFE:
            case 0xFF14161A:
                return darkMode ? 0xFF14161A : 0xFFFEFEFE;
            case 0xFF6DCE27:
            case 0xFF2A2E36:
                return darkMode ? 0xFF2A2E36 : 0xFF6DCE27;
            case 0xFF549F1E:
            case 0xFFB3B9C4:
                return darkMode ? 0xFFB3B9C4 : 0xFF549F1E;
            case 0xFF999999:
            case 0xFFB0B6C0:
                return darkMode ? 0xFFB0B6C0 : 0xFF999999;
            case 0xFFFFFF55:
            case 0xFF23262C:
                return darkMode ? 0xFF23262C : 0xFFFFFF55;
            case 0xFF037C8C:
            case 0xFF101720:
                return darkMode ? 0xFF101720 : 0xFF037C8C;
            case 0xFF00D2C6:
            case 0xFF1A1F26:
                return darkMode ? 0xFF1A1F26 : 0xFF00D2C6;
            default:
                return color;
        }
    }

    public int getColor() {
        if (!darkMode) {
            return this.color;
        }

                                                                                     
                                                                                           
                                                                      
        return switch (this) {
            case DEEP_TEAL -> 0xFFF1F2F5;
            case LIGHT_GREYISH_BLUE -> 0xFF14161A;
            case DARK_SLATE_GREY -> 0xFF2A2E36;
            case GREYISH_BLUE -> 0xFFB3B9C4;
            case MID_GREY -> 0xFFB0B6C0;
            case VERY_LIGHT_GREY -> 0xFF23262C;
            case DARK_NAVY_BLUE -> 0xFF101720;
            case DARK_BLUE_GREY -> 0xFF1A1F26;
            default -> this.color;
        };
    }
}
