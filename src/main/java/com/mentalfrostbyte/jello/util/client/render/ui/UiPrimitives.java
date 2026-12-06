package com.mentalfrostbyte.jello.util.client.render.ui;

/** Explicit xywh drawing API. Every color inherits the current context opacity once. */
public final class UiPrimitives {
    private UiPrimitives() { }
    public static void rect(float x, float y, float width, float height, int color) {
        roundedRect(x, y, width, height, 0, color);
    }
    public static void roundedRect(float x, float y, float width, float height, float radius, int color) {
        roundedRect(x, y, width, height, radius, color, 0, 0);
    }
    public static void roundedRect(float x, float y, float width, float height, float radius,
                                   int fillColor, float borderWidth, int borderColor) {
        UiDrawContext context = UiDrawContext.current();
        if (context != null && context.isClippedOut()) return;
        if (com.mentalfrostbyte.jello.util.game.render.RenderUtil.stencilOpInProgress) {
            UiShapeRenderer.mask(x, y, width, height, radius);
        } else {
            UiShapeRenderer.rectangle(x, y, width, height, radius,
                    UiDrawContext.applyOpacity(fillColor), borderWidth, UiDrawContext.applyOpacity(borderColor));
        }
    }
    public static void stroke(float x, float y, float width, float height, float radius, float thickness, int color) {
        roundedRect(x, y, width, height, radius, 0, thickness, color);
    }
    public static void shadow(float x, float y, float width, float height, float radius,
                              float sigma, float spread, int color) {
        UiDrawContext context = UiDrawContext.current();
        if (context != null && context.isClippedOut()) return;
        UiShapeRenderer.shadow(x, y, width, height, radius, sigma, spread, UiDrawContext.applyOpacity(color));
    }
}
