package com.mentalfrostbyte.jello.gui.base.elements.impl.image.types;

/** Pixel layout for a row-major image sprite sheet. */
public final class SpriteSheetLayout {
    private final int framesPerRow;
    private final int frameWidth;
    private final int frameHeight;
    private final int totalFrames;

    private SpriteSheetLayout(int framesPerRow, int frameWidth, int frameHeight, int totalFrames) {
        this.framesPerRow = framesPerRow;
        this.frameWidth = frameWidth;
        this.frameHeight = frameHeight;
        this.totalFrames = totalFrames;
    }

    public static SpriteSheetLayout of(int imageWidth, int imageHeight, int frameWidth, int frameHeight, int totalFrames) {
        if (imageWidth <= 0 || imageHeight <= 0 || frameWidth <= 0 || frameHeight <= 0 || totalFrames <= 0) {
            throw new IllegalArgumentException("Sprite sheet dimensions and frame count must be positive");
        }
        int columns = imageWidth / frameWidth;
        int rows = imageHeight / frameHeight;
        if (columns <= 0 || rows <= 0 || totalFrames > (long) columns * rows) {
            throw new IllegalArgumentException("Sprite sheet does not contain the requested frames");
        }
        return new SpriteSheetLayout(columns, frameWidth, frameHeight, totalFrames);
    }

    public int sourceX(int frameIndex) {
        return Math.floorMod(frameIndex, this.framesPerRow) * this.frameWidth;
    }

    public int sourceY(int frameIndex) {
        return Math.floorDiv(frameIndex, this.framesPerRow) * this.frameHeight;
    }

    public int getFrameWidth() { return this.frameWidth; }
    public int getFrameHeight() { return this.frameHeight; }
    public int getTotalFrames() { return this.totalFrames; }
}
