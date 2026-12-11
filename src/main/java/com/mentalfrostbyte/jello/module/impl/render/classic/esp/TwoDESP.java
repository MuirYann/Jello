package com.mentalfrostbyte.jello.module.impl.render.classic.esp;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DCustom;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.EspProjection;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.EspRenderState;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.EspTargets;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.awt.Color;
import java.util.IdentityHashMap;
import java.util.Map;

public class TwoDESP extends Module {
    private final Map<LivingEntity, EspProjection.Bounds> bounds = new IdentityHashMap<>();
    private final float[] model = new float[16];
    private final float[] projection = new float[16];
    private final int[] viewport = new int[4];

    public TwoDESP() {
        super(ModuleCategory.RENDER, "2D Esp", "Draws projected entity boxes");
        registerSetting(new BooleanSetting("Show Health", "Shows a health bar", true));
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        bounds.clear();
        if (!isEnabled() || mc.world == null || mc.player == null) return;
        // Read matrices once for the entire frame, rather than several driver queries per endpoint.
        GL11.glGetFloatv(GL11.GL_MODELVIEW_MATRIX, model);
        GL11.glGetFloatv(GL11.GL_PROJECTION_MATRIX, projection);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        EspProjection frame = new EspProjection(model, projection, viewport,
                mc.getFramebuffer().framebufferHeight, GuiManager.getRenderScaleFactor());
        Vector3d camera = mc.gameRenderer.getActiveRenderInfo().getPos();
        float partial = mc.timer.renderPartialTicks;
        for (Entity entity : mc.world.getAllEntities()) {
            if (!EspTargets.isSelected(this, entity)) continue;
            AxisAlignedBB box = entity.getBoundingBox().offset(
                    (entity.lastTickPosX - entity.getPosX()) * (1 - partial) - camera.x,
                    (entity.lastTickPosY - entity.getPosY()) * (1 - partial) - camera.y,
                    (entity.lastTickPosZ - entity.getPosZ()) * (1 - partial) - camera.z).grow(0.05);
            EspProjection.Bounds projected = frame.projectBox(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            if (projected != null) bounds.put((LivingEntity) entity, projected);
        }
    }

    @EventTarget
    public void onRender2D(EventRender2DCustom event) {
        if (!isEnabled() || mc.world == null || mc.player == null) { bounds.clear(); return; }
        try (EspRenderState ignored = new EspRenderState()) {
            for (Map.Entry<LivingEntity, EspProjection.Bounds> entry : bounds.entrySet()) {
                LivingEntity entity = entry.getKey();
                if (entity.world != mc.world || !EspTargets.isSelected(this, entity)) continue;
                EspProjection.Bounds box = entry.getValue();
                float left = (float) box.left(), top = (float) box.top();
                float right = (float) box.right(), bottom = (float) box.bottom();
                if (right - left < 2 || bottom - top < 2) continue;
                int color = mc.player.canEntityBeSeen(entity) ? 0xFFFF5555 : 0xFFFFD955;
                outline(left - 1, top - 1, right + 1, bottom + 1, 3, 0xCC000000);
                outline(left, top, right, bottom, 1, color);
                if (getBooleanValueFromSettingName("Show Health")) {
                    float maximum = entity.getMaxHealth();
                    float ratio = maximum > 0 && Float.isFinite(maximum)
                            ? Math.max(0, Math.min(1, entity.getHealth() / maximum)) : 0;
                    if (!Float.isFinite(ratio)) ratio = 0;
                    RenderUtil.drawRect(left - 6, top - 1, left - 2, bottom + 1, 0xCC000000);
                    int health = Color.HSBtoRGB(ratio / 3.0F, 0.85F, 1.0F);
                    RenderUtil.drawRect(left - 5, bottom - (bottom - top) * ratio, left - 3, bottom, health);
                }
            }
        }
    }

    private static void outline(float left, float top, float right, float bottom, float width, int color) {
        RenderUtil.drawRect(left, top, right, top + width, color);
        RenderUtil.drawRect(left, bottom - width, right, bottom, color);
        RenderUtil.drawRect(left, top + width, left + width, bottom - width, color);
        RenderUtil.drawRect(right - width, top + width, right, bottom - width, color);
    }

    @Override
    public void onDisable() {
        bounds.clear();
    }
}
