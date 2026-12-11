package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRenderNameTag;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.EspRenderBuffers;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.EspRenderState;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MobEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;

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
    private EspRenderBuffers renderBuffer;
    private Pass pass = Pass.MASK;
    private int framebuffer;
    private boolean renderingModels;

    @EventTarget
    public void onRenderNameTag(EventRenderNameTag event) {
        if (renderingModels) event.cancelled = true;
    }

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
        if (!isEnabled() || mc.player == null || mc.world == null) return;
        List<Entity> entities = new ArrayList<>();
        for (Entity entity : mc.world.getAllEntities()) if (isValid(entity)) entities.add(entity);
        if (entities.isEmpty()) return;
        EspRenderBuffers buffer = getRenderBuffer();
        framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        String mode = modeSetting.getCurrentValue();
        try (EspRenderState ignored = new EspRenderState()) {
            boolean stencil = false;
            try {
                pass = Pass.MASK;
                RenderUtil.beginStencilWrite();
                stencil = true;
                renderModels(entities, buffer);
                if (!mode.equals("Outline")) {
                    pass = Pass.FILL;
                    renderFill(fillSetting.getCurrentValue());
                }
                if (!mode.equals("Fill")) {
                    pass = Pass.OUTLINE;
                    renderModels(entities, buffer);
                }
            } finally {
                buffer.discard();
                if (stencil) RenderUtil.endStencilWrite();
            }
        }
    }

    private void renderFill(int color) {
        applyPassState();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(0, 1, 0, 1, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        try {
            GL11.glLoadIdentity();
            GL11.glColor4f((color >> 16 & 255) / 255.0F, (color >> 8 & 255) / 255.0F,
                    (color & 255) / 255.0F, (color >>> 24) / 255.0F);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glVertex2f(0, 0);
            GL11.glVertex2f(1, 0);
            GL11.glVertex2f(1, 1);
            GL11.glVertex2f(0, 1);
            GL11.glEnd();
        } finally {
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
        }
    }

    private void applyPassState() {
        // Material setup occurs when buffers flush, not when models are queued.
        // Reapply after every material, including skin/armour changes mid-entity.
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
        RenderSystem.disableCull();
        RenderSystem.disableAlphaTest();
        RenderSystem.disableDepthTest();
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        RenderSystem.depthMask(false);
        GL11.glDepthMask(false);
        RenderSystem.enableBlend();
        GL11.glEnable(GL11.GL_BLEND);
        RenderSystem.defaultBlendFunc();
        org.lwjgl.opengl.GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        boolean mask = pass == Pass.MASK;
        RenderSystem.colorMask(!mask, !mask, !mask, !mask);
        GL11.glColorMask(!mask, !mask, !mask, !mask);
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        GL11.glStencilMask(mask ? 1 : 0);
        GL11.glStencilFunc(mask ? GL11.GL_ALWAYS : pass == Pass.FILL ? GL11.GL_EQUAL : GL11.GL_NOTEQUAL, 1, 1);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, mask ? GL11.GL_REPLACE : GL11.GL_KEEP);
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, pass == Pass.OUTLINE ? GL11.GL_LINE : GL11.GL_FILL);
        GL11.glLineWidth(lineWidthSetting.getCurrentValue());
        RenderSystem.color4f(1, 1, 1, 1);
        GL11.glColor4f(1, 1, 1, 1);
    }

    private void renderModels(List<Entity> entities, EspRenderBuffers buffer) {
        Vector3d camera = mc.gameRenderer.getActiveRenderInfo().getPos();
        for (Entity entity : entities) {
            boolean previousShadows = mc.gameSettings.entityShadows;
            int fireTimer = entity.getFireTimer();
            boolean burning = entity.getFlag(0);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPushMatrix();
            try {
                entity.forceFireTicks(0);
                entity.setFlag(0, false);
                mc.gameSettings.entityShadows = false;
                applyPassState();
                renderingModels = true;
                renderEntity(entity, camera, mc.timer.renderPartialTicks, buffer);
                buffer.finish();
            } finally {
                renderingModels = false;
                entity.forceFireTicks(fireTimer);
                entity.setFlag(0, burning);
                mc.gameSettings.entityShadows = previousShadows;
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glPopMatrix();
                buffer.discard();
            }
        }
    }

    protected void renderEntity(Entity entity, Vector3d camera, float partialTicks, IRenderTypeBuffer buffer) {
        mc.worldRenderer.renderManager.renderEntityStatic(entity,
                MathHelper.lerp(partialTicks, entity.lastTickPosX, entity.getPosX()) - camera.x,
                MathHelper.lerp(partialTicks, entity.lastTickPosY, entity.getPosY()) - camera.y,
                MathHelper.lerp(partialTicks, entity.lastTickPosZ, entity.getPosZ()) - camera.z,
                MathHelper.lerp(partialTicks, entity.prevRotationYaw, entity.rotationYaw),
                partialTicks, new MatrixStack(), buffer, 238);
    }

    protected EspRenderBuffers getRenderBuffer() {
        if (renderBuffer == null) {
            renderBuffer = new EspRenderBuffers(mc.getRenderTypeBuffers(), this::applyPassState,
                    () -> pass == Pass.OUTLINE ? outlineSetting.getCurrentValue() : 0xFFFFFFFF);
        }
        return renderBuffer;
    }

    protected boolean isValid(Entity entity) {
        if (!(entity instanceof LivingEntity) || !entity.isAlive() || entity.isInvisible()) return false;
        if (entity == mc.player) return selfSetting.getCurrentValue();
        if (entity.getDistance(mc.player) > rangeSetting.getCurrentValue()) return false;
        if (entity instanceof PlayerEntity) return playersSetting.getCurrentValue()
                && !(entity instanceof ClientPlayerEntity) && !Client.getInstance().botManager.isBot(entity);
        if (entity instanceof AnimalEntity) return animalsSetting.getCurrentValue();
        return entity instanceof MobEntity && hostilesSetting.getCurrentValue();
    }

    private enum Pass { MASK, FILL, OUTLINE }
}
