package com.mentalfrostbyte.jello.gui.base.elements.impl.critical;

import com.google.gson.JsonObject;
import com.mentalfrostbyte.jello.gui.combined.AnimatedIconPanel;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.util.client.render.DpiScale;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;

public abstract class Screen
        extends CustomGuiScreen {

    public Screen(String var1) {
        super(null, var1, 0, 0, GuiManager.getScreenWidth(), GuiManager.getScreenHeight());
    }

    private boolean shown;

    public int getFPS() {
        return 30;
    }

    /** Screens opt in explicitly; menus without blur never acquire the world effect. */
    protected boolean usesGuiBlur() {
        return false;
    }

    protected float guiBlurRadius() {
        return 20.0F;
    }

    public void onShown() {
        if (this.shown) return;
        this.shown = true;
        if (this.usesGuiBlur()) RenderUtil2.beginGuiBlur(this);
        this.updateGuiBlur();
    }

    public void onRemoved() {
        if (!this.shown) return;
        if (this.usesGuiBlur()) RenderUtil2.endGuiBlur(this);
        this.shown = false;
    }

    /** Runs once per rendered frame, independently of the legacy dimension callback. */
    public void onFrame() {
        this.updateGuiBlur();
    }

    private void updateGuiBlur() {
        if (this.shown && this.usesGuiBlur()) RenderUtil2.updateGuiBlur(this, this.guiBlurRadius());
    }

    /** Paint manual decorations through exactly the transform inherited by child components. */
    protected final void drawContentLayer(Runnable drawing) {
        UiDrawContext context = UiDrawContext.current();
        if (context != null) {
            try (UiDrawContext.Scope ignored = context.push()) {
                context.translate(this.getXA(), this.getYA());
                context.apply(this.getContentTransform());
                drawing.run();
            }
        } else {
            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(this.getXA(), this.getYA(), 0.0F);
                UiTransform transform = this.getContentTransform();
                GL11.glMultMatrixd(new double[]{transform.m00(), transform.m10(), 0, 0,
                        transform.m01(), transform.m11(), 0, 0, 0, 0, 1, 0, transform.tx(), transform.ty(), 0, 1});
                drawing.run();
            } finally {
                GL11.glPopMatrix();
            }
        }
    }

    @Override
    public void loadConfig(JsonObject config) {
        super.loadConfig(config);
        this.setWidthA(GuiManager.getScreenWidth());
        this.setHeightA(GuiManager.getScreenHeight());
        keepPanelsReachable(this);
    }

    private static void keepPanelsReachable(CustomGuiScreen parent) {
        for (CustomGuiScreen child : parent.getChildren()) {
            if (child instanceof AnimatedIconPanel panel && panel.method13214() && panel.field20882) {
                panel.setXA(DpiScale.clampPanelCoordinate(panel.getXA(), panel.getWidthA(), parent.getWidthA(), 96));
                if (!panel.field20883) {
                    panel.setYA(DpiScale.clampPanelCoordinate(panel.getYA(), panel.getHeightA(), parent.getHeightA(), 60));
                }
            }
            keepPanelsReachable(child);
        }
    }

    @Override
    public void keyPressed(int keyCode) {
        if (keyCode == Minecraft.getInstance().gameSettings.keyBindFullscreen.keyCode.getKeyCode()) {
            Minecraft.getInstance().getMainWindow().toggleFullscreen();
            Minecraft.getInstance().gameSettings.fullscreen = Minecraft.getInstance().getMainWindow().isFullscreen();
        }

        super.keyPressed(keyCode);
    }
}
