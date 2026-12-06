package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import org.apache.logging.log4j.LogManager;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import java.util.function.Consumer;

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

    /** Runs the vanilla hand renderer once; only its submitted vertex batches are replayed. */
    public static void renderHands(IRenderTypeBuffer.Impl vanilla, Consumer<IRenderTypeBuffer.Impl> drawHands) {
        HandOutline m = instance;
        if (m == null || !m.isEnabled() || m.failed) {
            drawHands.accept(vanilla);
            return;
        }
        m.checkWorld();
        IRenderTypeBuffer.Impl recording;
        try {
            // Never include leftover world geometry in the hand capture.
            vanilla.finish();
            recording = m.renderer.beginRecording(mc.getRenderTypeBuffers());
        } catch (RuntimeException e) {
            m.fail(e);
            drawHands.accept(vanilla);
            return;
        }
        try {
            // Animation/Forge hooks, pose changes and item submission happen exactly once.
            drawHands.accept(recording);
            recording.finish();
        } catch (RuntimeException | Error e) {
            m.renderer.discardRecording();
            throw e;
        }
        try {
            m.renderer.capture(mc.getFramebuffer());
        } catch (RuntimeException e) {
            m.fail(e);
        } finally {
            m.renderer.discardRecording();
        }
    }

    public static void render(boolean visible) {
        HandOutline m = instance;
        if (m == null) return;
        if (!visible || !m.isEnabled() || m.failed) {
            m.renderer.resetTrail();
            return;
        }
        m.checkWorld();
        try {
            m.renderer.draw(mc.getFramebuffer(), m);
        } catch (RuntimeException e) {
            m.fail(e);
        }
    }

    private void checkWorld() {
        if (world != mc.world) {
            world = mc.world;
            renderer.resetTrail();
        }
    }

    private void fail(RuntimeException e) {
        failed = true;
        renderer.close();
        LogManager.getLogger(HandOutline.class).error("HandOutline rendering failed; toggle the module to retry", e);
    }

    @Override
    public void onDisable() {
        renderer.close();
        world = null;
        failed = false;
    }
}
