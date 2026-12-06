package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

/** The two Jello designs share target state but retain their original geometry. */
public enum TargetHudStyle {
    NORMAL("Normal", 210, 62, 40, 8, 11, 56, 0.0F),
    SIMPLE_JELLO("Simple Jello", 180, 47, 35, 5, 5, 48, 4.0F);

    private final String settingName;
    private final int width;
    private final int height;
    private final int avatarSize;
    private final int avatarX;
    private final int avatarY;
    private final int textX;
    private final float radius;

    TargetHudStyle(String settingName, int width, int height, int avatarSize,
                   int avatarX, int avatarY, int textX, float radius) {
        this.settingName = settingName;
        this.width = width;
        this.height = height;
        this.avatarSize = avatarSize;
        this.avatarX = avatarX;
        this.avatarY = avatarY;
        this.textX = textX;
        this.radius = radius;
    }

    /** Missing legacy Mode and the historical Nomal spelling both select Normal. */
    public static TargetHudStyle fromSetting(String value) {
        return value != null && SIMPLE_JELLO.settingName.equalsIgnoreCase(value.trim())
                ? SIMPLE_JELLO : NORMAL;
    }

    public String settingName() { return this.settingName; }
    public int width() { return this.width; }
    public int height() { return this.height; }
    public int avatarSize() { return this.avatarSize; }
    public int avatarX() { return this.avatarX; }
    public int avatarY() { return this.avatarY; }
    public int textX() { return this.textX; }
    public float radius() { return this.radius; }
}
