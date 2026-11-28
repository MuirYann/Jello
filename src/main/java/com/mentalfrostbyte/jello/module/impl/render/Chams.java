package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.RenderShapeMode;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.AtlasTexture;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MobEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * Zio-style entity chams: a stencil-masked flat fill plus an optional model
 * wireframe, both rendered with depth testing disabled.
 */
public class Chams extends Module {
    private final BooleanSetting playersSetting;
    private final BooleanSetting animalsSetting;
    private final BooleanSetting hostilesSetting;
    private final BooleanSetting selfSetting;
    private final ModeSetting modeSetting;
    private final ColorSetting fillSetting;
    private final ColorSetting outlineSetting;
    private final NumberSetting<Float> lineWidthSetting;
    private final NumberSetting<Float> rangeSetting;

    private IRenderTypeBuffer.Impl renderBuffer;

    public Chams() {
        super(ModuleCategory.RENDER, "Chams", "Wallhack on entities");
        this.registerSetting(this.playersSetting = new BooleanSetting("Players", "Render other players", true));
        this.registerSetting(this.animalsSetting = new BooleanSetting("Animals", "Render passive animals", false));
        this.registerSetting(this.hostilesSetting = new BooleanSetting("Hostiles", "Render hostile mobs", false));
        this.registerSetting(this.selfSetting = new BooleanSetting("Self", "Render your own model", false));
        this.registerSetting(this.modeSetting = new ModeSetting("Mode", "Fill, outline, or both", 2, "Fill", "Outline", "Both"));
        this.registerSetting(this.fillSetting = new ColorSetting("Fill Color", "The chams fill color", 0x7000BFFF, true));
        this.registerSetting(this.outlineSetting = new ColorSetting("Outline Color", "The chams outline color", 0xFF00BFFF));
        this.registerSetting(this.lineWidthSetting = new NumberSetting<>("Line Width", "Outline width", 1.5F, 0.5F, 4.0F, 0.5F));
        this.registerSetting(this.rangeSetting = new NumberSetting<>("Range", "Maximum entity distance", 128.0F, 16.0F, 512.0F, 16.0F));
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null) {
            return;
        }

        IRenderTypeBuffer.Impl buffer = this.getRenderBuffer();
        int fillColor = this.fillSetting.getCurrentValue();
        int outlineColor = this.outlineSetting.getCurrentValue();
        String mode = this.modeSetting.getCurrentValue();
        boolean drawFill = mode.equals("Fill") || mode.equals("Both");
        boolean drawOutline = mode.equals("Outline") || mode.equals("Both");

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glPushMatrix();
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableLighting();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        if (drawFill) {
            this.renderFill(buffer, fillColor);
        }

        if (drawOutline) {
            this.renderOutline(buffer, outlineColor);
        }

        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableDepthTest();
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glPopMatrix();
        GL11.glPopAttrib();
    }

    private void renderFill(IRenderTypeBuffer.Impl buffer, int color) {
        RenderUtil.beginStencilWrite();
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        this.renderModels(buffer);
        this.flush(buffer);

        RenderUtil.configureStencilTest(RenderShapeMode.FILLED);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(0.0, 1.0, 0.0, 1.0, -1.0, 1.0);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        GL11.glColor4f(red, green, blue, alpha);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex3f(0.0F, 0.0F, 0.0F);
        GL11.glVertex3f(1.0F, 0.0F, 0.0F);
        GL11.glVertex3f(1.0F, 1.0F, 0.0F);
        GL11.glVertex3f(0.0F, 1.0F, 0.0F);
        GL11.glEnd();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDepthMask(true);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();

        RenderUtil.endStencilWrite();
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void renderOutline(IRenderTypeBuffer.Impl buffer, int color) {
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_LINE);
        GL11.glLineWidth(this.lineWidthSetting.getCurrentValue());
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        GL11.glColor4f(red, green, blue, alpha);

        this.renderModels(buffer);
        this.flush(buffer);

        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void renderModels(IRenderTypeBuffer.Impl buffer) {
        double cameraX = mc.gameRenderer.getActiveRenderInfo().getPos().getX();
        double cameraY = mc.gameRenderer.getActiveRenderInfo().getPos().getY();
        double cameraZ = mc.gameRenderer.getActiveRenderInfo().getPos().getZ();
        float partialTicks = mc.timer.renderPartialTicks;

        for (Entity entity : mc.world.getAllEntities()) {
            if (!this.isValid(entity)) {
                continue;
            }

            MatrixStack matrixStack = new MatrixStack();
            boolean previousShadows = mc.gameSettings.entityShadows;
            int fireTimer = entity.getFireTimer();
            boolean burning = entity.getFlag(0);
            entity.setFire(0);
            entity.setFlag(0, false);
            mc.gameSettings.entityShadows = false;

            double interpolatedX = MathHelper.lerp(partialTicks, entity.lastTickPosX, entity.getPosX());
            double interpolatedY = MathHelper.lerp(partialTicks, entity.lastTickPosY, entity.getPosY());
            double interpolatedZ = MathHelper.lerp(partialTicks, entity.lastTickPosZ, entity.getPosZ());
            float interpolatedYaw = MathHelper.lerp(partialTicks, entity.prevRotationYaw, entity.rotationYaw);

            GlStateManager.pushMatrix();
            mc.worldRenderer.renderManager.renderEntityStatic(
                    entity,
                    interpolatedX - cameraX,
                    interpolatedY - cameraY,
                    interpolatedZ - cameraZ,
                    interpolatedYaw,
                    partialTicks,
                    matrixStack,
                    buffer,
                    238
            );
            GlStateManager.popMatrix();

            entity.setFire(fireTimer);
            entity.setFlag(0, burning);
            mc.gameSettings.entityShadows = previousShadows;
        }
    }

    private void flush(IRenderTypeBuffer.Impl buffer) {
        buffer.finish(RenderType.getEntitySolid(AtlasTexture.LOCATION_BLOCKS_TEXTURE));
        buffer.finish(RenderType.getEntityCutout(AtlasTexture.LOCATION_BLOCKS_TEXTURE));
        buffer.finish(RenderType.getEntityCutoutNoCull(AtlasTexture.LOCATION_BLOCKS_TEXTURE));
        buffer.finish(RenderType.getEntitySmoothCutout(AtlasTexture.LOCATION_BLOCKS_TEXTURE));
        buffer.finish(RenderType.getLines());
        buffer.finish();
    }

    private IRenderTypeBuffer.Impl getRenderBuffer() {
        if (this.renderBuffer == null) {
            this.renderBuffer = IRenderTypeBuffer.getImpl(mc.getRenderTypeBuffers().fixedBuffers, new BufferBuilder(256));
        }
        return this.renderBuffer;
    }

    private boolean isValid(Entity entity) {
        if (!(entity instanceof LivingEntity) || !entity.isAlive() || entity.isInvisible()) {
            return false;
        }
        if (entity == mc.player) {
            return this.selfSetting.getCurrentValue();
        }
        if (mc.player != null && entity.getDistance(mc.player) > this.rangeSetting.getCurrentValue()) {
            return false;
        }
        if (entity instanceof PlayerEntity) {
            return this.playersSetting.getCurrentValue()
                    && !(entity instanceof ClientPlayerEntity)
                    && !Client.getInstance().botManager.isBot(entity);
        }
        if (entity instanceof AnimalEntity) {
            return this.animalsSetting.getCurrentValue();
        }
        if (entity instanceof MobEntity) {
            return this.hostilesSetting.getCurrentValue();
        }
        return false;
    }
}
