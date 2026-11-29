package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import org.apache.logging.log4j.LogManager;

public final class HandOutline extends Module {
    private static HandOutline instance;
    private final HandOutlineRenderer renderer = new HandOutlineRenderer();
    private Object world;
    private boolean failed;
    final ColorSetting primary = new ColorSetting("Color", "Primary outline color", -3105793);
    final ColorSetting secondary = new ColorSetting("Second color", "Secondary outline color", -6559745);
    final NumberSetting<Float> opacity = new NumberSetting<>("Opacity", "Opacity", 100f, 0f, 100f, 5f);
    final NumberSetting<Float> outline = new NumberSetting<>("Outline", "Outline", 2f, 0f, 8f, 0.5f);
    final NumberSetting<Float> glow = new NumberSetting<>("Glow", "Glow", 125f, 0f, 200f, 5f);
    final NumberSetting<Float> fill = new NumberSetting<>("Fill", "Fill", 35f, 0f, 200f, 5f);
    final NumberSetting<Float> padding = new NumberSetting<>("Padding", "Padding", 16f, 0f, 20f, 1f);
    final NumberSetting<Float> smoothing = new NumberSetting<>("Smoothing", "Smoothing", 30f, 0f, 32f, 0.5f);
    final NumberSetting<Float> speed = new NumberSetting<>("Speed", "Speed", 1f, 0.1f, 5f, 0.05f);
    final NumberSetting<Float> fade = new NumberSetting<>("Trail fade", "Trail fade", 91f, 55f, 98f, 1f);
    final NumberSetting<Float> intensity = new NumberSetting<>("Trail intensity", "Trail intensity", 85f, 10f, 150f, 1f);
    final BooleanSetting outlineOnly = new BooleanSetting("Outline only", "Hide the inner fill", false);
    final BooleanSetting trail = new BooleanSetting("Trail", "Leave a fading trail", true);
    final BooleanSetting lightning = new BooleanSetting("Lightning outline", "Draw lightning along the silhouette", false);

    public HandOutline() {
        super(ModuleCategory.RENDER, "HandOutline", "Outlines your first-person hands and held items");
        registerSetting(primary, secondary, opacity, outline, glow, fill, padding, smoothing, speed,
                fade, intensity, outlineOnly, trail, lightning);
        instance = this;
    }

    public static void render(boolean visible) {
        HandOutline m = instance;
        if (m == null || !m.isEnabled() || m.failed) return;
        if (!visible || m.world != mc.world) {
            m.world = mc.world;
            m.renderer.resetTrail();
        }
        if (!visible) return;
        try {
            mc.getRenderTypeBuffers().getBufferSource().finish();
            m.renderer.draw(mc.getFramebuffer(), m);
        } catch (RuntimeException e) {
            m.renderer.close();
            m.failed = true;
            LogManager.getLogger(HandOutline.class).error("HandOutline rendering failed", e);
        }
    }

    @Override
    public void onDisable() {
        renderer.close();
        world = null;
        failed = false;
    }
}
