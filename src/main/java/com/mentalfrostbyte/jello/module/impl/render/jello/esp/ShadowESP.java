package com.mentalfrostbyte.jello.module.impl.render.jello.esp;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRenderEntity;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRenderNameTag;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.EspRenderBuffers;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.EspRenderState;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.EspTargets;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.RenderShapeMode;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.world.PositionUtil;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;

public class ShadowESP extends Module {
    private static RenderState currentRenderMode = RenderState.DEFAULT;
    private final EspRenderBuffers renderBuffer = new EspRenderBuffers(mc.getRenderTypeBuffers(), this::applyPassState,
            () -> parseSettingValueToIntBySettingName("Color"));
    private List<Entity> frameEntities;
    private int framebuffer;

    public ShadowESP() {
        super(ModuleCategory.RENDER, "Shadow", "Draws a line arround entities");
        this.registerSetting(new ColorSetting("Color", "The tracers color", ClientColors.LIGHT_GREYISH_BLUE.getColor()));
    }

    @EventTarget
    public void onRenderEntity(EventRenderEntity event) {
        if (currentRenderMode != RenderState.DEFAULT) event.setRender(false);
    }

    @EventTarget
    public void onNametagRender(EventRenderNameTag event) {
        if (currentRenderMode != RenderState.DEFAULT) event.cancelled = true;
    }

    @EventTarget
    public void onRender(EventRender3D event) {
        if (!isEnabled() || mc.player == null || mc.world == null) return;
        frameEntities = new ArrayList<>();
        for (Entity entity : mc.world.getAllEntities()) if (isValid(entity)) frameEntities.add(entity);
        if (frameEntities.isEmpty()) { frameEntities = null; return; }
        framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        try (EspRenderState ignored = new EspRenderState()) {
            boolean stencil = false;
            try {
                setup();
                RenderUtil.beginStencilWrite();
                stencil = true;
                applyRenderMode(RenderState.PRE_RENDER);
                RenderUtil.configureStencilTest(RenderShapeMode.OUTLINE);
                // The original soft shadow sprite and model outline remain separate passes.
                renderShadowSprites();
                applyRenderMode(RenderState.OUTLINE);
            } finally {
                currentRenderMode = RenderState.DEFAULT;
                renderBuffer.discard();
                if (stencil) RenderUtil.endStencilWrite();
            }
        } finally {
            frameEntities = null;
            currentRenderMode = RenderState.DEFAULT;
        }
    }

    public void renderShadowSprites() {
        int color = RenderUtil.applyAlpha(parseSettingValueToIntBySettingName("Color"), 0.8F);
        for (Entity entity : frameEntities) {
            Vector3d relative = PositionUtil.getRelativePosition(entity);
            GL11.glPushMatrix();
            try {
                RenderSystem.disableDepthTest();
                GL11.glDisable(GL11.GL_DEPTH_TEST);
                RenderSystem.depthMask(false);
                GL11.glDepthMask(false);
                GL11.glAlphaFunc(GL11.GL_ALWAYS, 0.0F);
                GL11.glTranslated(relative.x, relative.y, relative.z);
                GL11.glTranslatef(0.0F, entity.getHeight() + 0.1F, 0.0F);
                GL11.glRotatef(mc.gameRenderer.getActiveRenderInfo().getYaw(), 0.0F, -1.0F, 0.0F);
                GL11.glScalef(-0.11F, -0.11F, -0.11F);
                RenderUtil.drawImage2(-entity.getWidth() * 22.0F, -entity.getHeight() * 5.5F,
                        entity.getWidth() * 44.0F, entity.getHeight() * 21.0F, Resources.shadowPNG, color, false);
                Resources.shoutIconPNG.bind();
            } finally {
                GL11.glPopMatrix();
            }
        }
    }

    public void applyRenderMode(RenderState renderState) {
        currentRenderMode = renderState;
        try {
            applyPassState();
            Vector3d cameraPos = mc.gameRenderer.getActiveRenderInfo().getPos();
            for (Entity entity : frameEntities) {
                boolean previousShadowState = mc.gameSettings.entityShadows;
                int fireTimer = entity.getFireTimer();
                boolean burning = entity.getFlag(0);
                GL11.glPushMatrix();
                try {
                    mc.gameSettings.entityShadows = false;
                    // setFire takes seconds and cannot reduce a running timer. These are ticks.
                    entity.forceFireTicks(0);
                    entity.setFlag(0, false);
                    RenderSystem.disableLighting();
                    RenderSystem.color4f(0.0F, 0.0F, 1.0F, 0.5F);
                    RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA,
                            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                            GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
                    RenderSystem.enableBlend();
                    renderEntity(entity, cameraPos.x, cameraPos.y, cameraPos.z, mc.timer.renderPartialTicks,
                            new MatrixStack(), renderBuffer);
                    // No geometry may survive a change of entity, material or stencil pass.
                    renderBuffer.finish();
                } finally {
                    renderBuffer.discard();
                    entity.forceFireTicks(fireTimer);
                    entity.setFlag(0, burning);
                    mc.gameSettings.entityShadows = previousShadowState;
                    GL11.glPopMatrix();
                }
            }
        } finally {
            currentRenderMode = RenderState.DEFAULT;
        }
    }

    private void applyPassState() {
        if (currentRenderMode == RenderState.DEFAULT) return;
        boolean mask = currentRenderMode == RenderState.PRE_RENDER;
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        GL20.glUseProgram(0);
        for (int unit = 0; unit < 3; unit++) {
            RenderSystem.activeTexture(GL13.GL_TEXTURE0 + unit);
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            RenderSystem.disableTexture();
            GL11.glDisable(GL11.GL_TEXTURE_2D);
        }
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        RenderSystem.disableLighting();
        RenderSystem.disableFog();
        RenderSystem.disableAlphaTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        org.lwjgl.opengl.GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        // Raw stencil utilities and native RenderTypes both touch these writes. Set the
        // driver as well as Minecraft's cache; cached setters alone may otherwise skip them.
        RenderSystem.colorMask(!mask, !mask, !mask, !mask);
        GL11.glColorMask(!mask, !mask, !mask, !mask);
        RenderSystem.depthMask(false);
        GL11.glDepthMask(false);
        RenderSystem.disableDepthTest();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        RenderSystem.depthFunc(GL11.GL_ALWAYS);
        GL11.glDepthFunc(GL11.GL_ALWAYS);
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        GL11.glStencilMask(mask ? 1 : 0);
        GL11.glStencilFunc(mask ? GL11.GL_NEVER : GL11.GL_NOTEQUAL, 1, 1);
        GL11.glStencilOp(mask ? GL11.GL_REPLACE : GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, mask ? GL11.GL_FILL : GL11.GL_LINE);
        if (mask) GL11.glDisable(GL11.GL_POLYGON_OFFSET_LINE);
        else GL11.glEnable(GL11.GL_POLYGON_OFFSET_LINE);
        GL11.glLineWidth(mask ? 1.0F : 2.0F);
        int color = parseSettingValueToIntBySettingName("Color");
        GL11.glLightModelfv(GL11.GL_LIGHT_MODEL_AMBIENT, new float[]{(color >> 16 & 255) / 255.0F,
                (color >> 8 & 255) / 255.0F, (color & 255) / 255.0F, (color >>> 24) / 255.0F});
    }

    public void renderEntity(Entity entity, double offsetX, double offsetY, double offsetZ, float partialTicks,
                             MatrixStack matrixStack, IRenderTypeBuffer typeBuffer) {
        double x = MathHelper.lerp(partialTicks, entity.lastTickPosX, entity.getPosX());
        double y = MathHelper.lerp(partialTicks, entity.lastTickPosY, entity.getPosY());
        double z = MathHelper.lerp(partialTicks, entity.lastTickPosZ, entity.getPosZ());
        float yaw = MathHelper.lerp(partialTicks, entity.prevRotationYaw, entity.rotationYaw);
        mc.worldRenderer.renderManager.renderEntityStatic(entity, x - offsetX, y - offsetY, z - offsetZ,
                yaw, partialTicks, matrixStack, typeBuffer, 238);
    }

    public boolean isValid(Entity entity) {
        return EspTargets.isSelected(this, entity);
    }

    public void setup() {
        GL11.glPointSize(3.0F);
        GL11.glEnable(GL11.GL_POINT_SMOOTH);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        RenderSystem.enableBlend();
        RenderSystem.disableLighting();
        RenderSystem.enableAlphaTest();
        RenderSystem.disableTexture();
        RenderSystem.disableColorMaterial();
        RenderSystem.disableDepthTest();
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        mc.gameRenderer.lightmapTexture.enableLightmap();
    }

    private enum RenderState { DEFAULT, PRE_RENDER, OUTLINE }
}
