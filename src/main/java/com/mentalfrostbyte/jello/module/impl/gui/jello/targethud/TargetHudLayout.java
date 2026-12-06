package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

/** Pure HUD-coordinate layout shared by both Jello card designs. */
public final class TargetHudLayout {
    private static final int GAP = 6;

    private final int viewportWidth;
    private final int viewportHeight;
    private final int columns;
    private final int width;
    private final int height;
    private final float scale;
    private final int cardWidth;
    private final int cardHeight;
    private final boolean multi;

    private TargetHudLayout(int viewportWidth, int viewportHeight, int columns, int width,
                            int height, float scale, TargetHudStyle style, boolean multi) {
        this.viewportWidth = Math.max(0, viewportWidth);
        this.viewportHeight = Math.max(0, viewportHeight);
        this.columns = columns;
        this.width = width;
        this.height = height;
        this.scale = scale;
        this.cardWidth = style.width();
        this.cardHeight = style.height();
        this.multi = multi;
    }

    /** Retains the original Simple Jello layout contract for existing callers. */
    public static TargetHudLayout calculate(int viewportWidth, int viewportHeight,
                                            float requestedScale, boolean multi,
                                            int highestSlot, int singleExtra) {
        return calculate(viewportWidth, viewportHeight, requestedScale, multi, highestSlot,
                singleExtra, TargetHudStyle.SIMPLE_JELLO);
    }

    public static TargetHudLayout calculate(int viewportWidth, int viewportHeight,
                                            float requestedScale, boolean multi,
                                            int highestSlot, int singleExtra, TargetHudStyle style) {
        TargetHudStyle design = style == null ? TargetHudStyle.NORMAL : style;
        int safeWidth = Math.max(0, viewportWidth);
        int safeHeight = Math.max(0, viewportHeight);
        float userScale = sanitizeScale(requestedScale);

        // Decide at the requested scale before fitting, so narrow screens use one column.
        boolean twoColumns = multi && safeWidth >= (design.width() * 2 + GAP) * userScale;
        int columns = twoColumns ? 2 : 1;
        int safeSlot = Math.max(-1, Math.min(TargetHudModel.MAX_TARGETS - 1, highestSlot));
        int rows = multi && safeSlot >= 0 ? safeSlot / columns + 1 : 1;
        int width = multi && safeSlot >= 1 && columns == 2
                ? design.width() * 2 + GAP : design.width();
        int height;
        if (multi) {
            // Each row reserves its progress area, avoiding motion as combat phases change.
            height = rows * (design.height() + TargetHudModel.PROGRESS_HEIGHT + GAP) - GAP;
        } else {
            int extra = Math.max(0, Math.min(TargetHudModel.PROGRESS_HEIGHT, singleExtra));
            height = design.height() + extra;
        }

        float fitted = userScale;
        if (safeWidth <= 0 || safeHeight <= 0 || width <= 0 || height <= 0) {
            fitted = 0.0F;
        } else {
            fitted = Math.min(fitted, safeWidth / (float) width);
            fitted = Math.min(fitted, safeHeight / (float) height);
            if (!Float.isFinite(fitted) || fitted < 0.0F) {
                fitted = 0.0F;
            }
        }
        return new TargetHudLayout(safeWidth, safeHeight, columns, width, height, fitted, design, multi);
    }

    public int columns() { return this.columns; }
    public int width() { return this.width; }
    public int height() { return this.height; }
    public float scale() { return this.scale; }

    public int scaledWidth() {
        return boundedCeil(this.width * this.scale, this.viewportWidth);
    }

    public int scaledHeight() {
        return boundedCeil(this.height * this.scale, this.viewportHeight);
    }

    public float x(int slot, int panelX) {
        int safeSlot = Math.max(0, Math.min(TargetHudModel.MAX_TARGETS - 1, slot));
        int column = this.multi ? safeSlot % this.columns : 0;
        return panelX + column * (this.cardWidth + GAP) * this.scale;
    }

    public float y(int slot, int panelY) {
        int safeSlot = Math.max(0, Math.min(TargetHudModel.MAX_TARGETS - 1, slot));
        int row = this.multi ? safeSlot / this.columns : 0;
        return panelY + row * (this.cardHeight + TargetHudModel.PROGRESS_HEIGHT + GAP) * this.scale;
    }

    public int clampX(float saved) {
        return clampPosition(saved, Math.max(0, this.viewportWidth - this.scaledWidth()));
    }

    public int clampY(float saved) {
        return clampPosition(saved, Math.max(0, this.viewportHeight - this.scaledHeight()));
    }

    /** Clamp a projected anchor using exactly the same HUD units as fixed positioning. */
    public int followX(float screenX) {
        return this.clampX(screenX - this.scaledWidth() / 2.0F);
    }

    public int followY(float screenY) {
        return this.clampY(screenY - this.scaledHeight() - 8.0F);
    }

    private static float sanitizeScale(float requestedScale) {
        if (Float.isNaN(requestedScale)) {
            return 1.0F;
        }
        if (requestedScale == Float.POSITIVE_INFINITY) {
            return 1.6F;
        }
        if (requestedScale == Float.NEGATIVE_INFINITY) {
            return 0.75F;
        }
        return Math.max(0.75F, Math.min(1.6F, requestedScale));
    }

    private static int boundedCeil(float value, int bound) {
        if (!Float.isFinite(value) || value <= 0.0F || bound <= 0) {
            return 0;
        }
        return Math.min(bound, (int) Math.ceil(value));
    }

    private static int clampPosition(float saved, int max) {
        if (!Float.isFinite(saved) || saved <= 0.0F) {
            return 0;
        }
        if (saved >= max) {
            return max;
        }
        return (int) saved;
    }
}
