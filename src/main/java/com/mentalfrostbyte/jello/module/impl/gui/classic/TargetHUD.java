package com.mentalfrostbyte.jello.module.impl.gui.classic;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.client.render.HudPositions;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.play.NetworkPlayerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.EntityRayTraceResult;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

public class TargetHUD extends Module {

    private static final int CARD_W = 168;
    private static final int CARD_H = 36;

    private static final int COLOR_BG = 0xE60B0E13;
    private static final int COLOR_BORDER = 0x33FFFFFF;
    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_VALUE = 0xFFBFCAD3;
    private static final int COLOR_TRACK = 0x30FFFFFF;

    private LivingEntity target;
    private LivingEntity lastTarget;
    private long lastTargetTime;
    private float healthRatio = 1.0F;
    private float smoothRatio = 1.0F;
    private float presence;
    private long lastFrame;

    private int panelX;
    private int panelY;
    private float renderScale = 1.0F;

    private boolean dragging;
    private boolean wasMouseDown;
    private float dragOffsetX;
    private float dragOffsetY;

    public TargetHUD() {
        super(ModuleCategory.GUI, "TargetHUD", "Classic target card: name, health, armor and ping");
        this.registerSetting(new NumberSetting<Float>("Range", "Target search range", 12.0F, 3.0F, 32.0F, 0.5F));
        this.registerSetting(new BooleanSetting("Keep Last", "Keep the last target on screen briefly", true));
        this.registerSetting(new NumberSetting<Float>("Scale", "Card scale", 1.0F, 0.7F, 1.6F, 0.05F));
        this.registerSetting(new BooleanSetting("Blur", "Blur the world behind the card", false));
        this.registerSetting(new BooleanSetting("Players Only", "Ignore mobs when picking the nearest target", true));
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (!this.shouldRender()) {
            return;
        }
        if (!this.getBooleanValueFromSettingName("Blur")) {
            return;
        }
        this.layout();
        BlurEngine.drawBlur(this.panelX, this.panelY, this.scaledWidth(), this.scaledHeight());
    }

    @EventTarget
    public void onRender2D(EventRender2DOffset event) {
        if (!this.shouldRender()) {
            return;
        }

        this.updateState();
        this.layout();
        LivingEntity shown = this.target;
        if (shown == null || this.presence < 0.02F) {
            return;
        }

        boolean blur = this.getBooleanValueFromSettingName("Blur") && BlurEngine.frameBuff != null;
        if (blur) {
            RenderUtil.drawSampledBlur(this.panelX, this.panelY, this.scaledWidth(), this.scaledHeight());
        }

        GL11.glPushMatrix();
        GL11.glTranslatef((float) this.panelX, (float) this.panelY, 0.0F);
        GL11.glScalef(this.renderScale, this.renderScale, 1.0F);
        this.drawCard(blur, shown);
        GL11.glPopMatrix();

        this.drawMoveHint();
    }

    private void drawCard(boolean blur, LivingEntity shown) {
        float alpha = this.presence;

        RenderUtil.drawRect2(0.0F, 0.0F, (float) CARD_W, (float) CARD_H,
                RenderUtil2.applyAlpha(COLOR_BG, alpha * (blur ? 0.55F : 0.9F)));
        RenderUtil.drawRect2(0.0F, 0.0F, (float) CARD_W, 1.0F, RenderUtil2.applyAlpha(0xFFFFFF, alpha * 0.09F));
        RenderUtil.drawRect2(0.0F, (float) (CARD_H - 1), (float) CARD_W, 1.0F,
                RenderUtil2.applyAlpha(0xFFFFFF, alpha * 0.09F));

        String name = shown.getName().getString().replaceAll("(?i)\u00a7[0-9a-fk-or]", "");
        while (name.length() > 1 && Resources.bold18.getWidth(name) > CARD_W - 58) {
            name = name.substring(0, name.length() - 1);
        }
        RenderUtil.drawString(Resources.bold18, 8.0F, 5.0F, name, RenderUtil2.applyAlpha(COLOR_TITLE, alpha));

        String hp = String.format("%.1f", shown.getHealth());
        RenderUtil.drawString(Resources.regular15, (float) (CARD_W - 8 - Resources.regular15.getWidth(hp)), 7.0F,
                hp, RenderUtil2.applyAlpha(this.healthColor(), alpha));

        String info = "ARM " + shown.getTotalArmorValue() + "  PING " + this.ping(shown)
                + "  DIST " + String.format("%.1f", Minecraft.getInstance().player.getDistance(shown));
        RenderUtil.drawString(Resources.regular12, 8.0F, 22.0F, info, RenderUtil2.applyAlpha(COLOR_VALUE, alpha * 0.85F));

        int barX = 8;
        int barY = CARD_H - 8;
        int barW = CARD_W - 16;
        RenderUtil.drawRect2((float) barX, (float) barY, (float) barW, 3.0F,
                RenderUtil2.applyAlpha(0xFFFFFF, alpha * 0.18F));
        float ratio = Math.max(0.0F, Math.min(1.0F, this.smoothRatio));
        RenderUtil.drawRect2((float) barX, (float) barY, (float) (barW * ratio), 3.0F,
                RenderUtil2.applyAlpha(this.healthColor(), alpha));
    }

    private int healthColor() {
        float ratio = Math.max(0.0F, Math.min(1.0F, this.smoothRatio));
        return ratio > 0.5F ? 0xFF6EE787 : ratio > 0.25F ? 0xFFF2C14E : 0xFFE05A5A;
    }

    private int ping(LivingEntity entity) {
        if (!(entity instanceof PlayerEntity) || Minecraft.getInstance().getConnection() == null) {
            return 0;
        }
        NetworkPlayerInfo info = Minecraft.getInstance().getConnection().getPlayerInfo(entity.getUniqueID());
        return info == null ? 0 : info.getResponseTime();
    }

    private boolean shouldRender() {
        Minecraft mc = Minecraft.getInstance();
        return this.isEnabled()
                && Client.getInstance().clientMode == ClientMode.CLASSIC
                && mc.player != null
                && mc.world != null
                && !mc.gameSettings.hideGUI;
    }

    private void updateState() {
        Minecraft mc = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        float delta = this.lastFrame == 0L ? 0.016F : Math.min(0.1F, (now - this.lastFrame) / 1000.0F);
        this.lastFrame = now;

        LivingEntity found = this.resolveTarget(mc);
        if (found != null) {
            this.target = found;
            this.lastTarget = found;
            this.lastTargetTime = now;
        } else if (this.target != null && (!this.target.isAlive() || this.target.getDistance(mc.player) > 32.0F)) {
            this.target = null;
        }

        if (this.target == null && this.getBooleanValueFromSettingName("Keep Last")
                && this.lastTarget != null && this.lastTarget.isAlive() && now - this.lastTargetTime < 1500L) {
            this.target = this.lastTarget;
        }

        if (this.target != null) {
            this.healthRatio = Math.max(0.0F, Math.min(1.0F, this.target.getHealth() / Math.max(1.0F, this.target.getMaxHealth())));
        }

        this.presence += ((this.target != null ? 1.0F : 0.0F) - this.presence) * Math.min(1.0F, delta * 9.0F);
        if (this.presence < 0.01F) {
            this.presence = 0.0F;
        }
        this.smoothRatio += (this.healthRatio - this.smoothRatio) * Math.min(1.0F, delta * 12.0F);

        this.updateDragging(mc);
    }

    private void layout() {
        float[] saved = HudPositions.get("ClassicTargetHUD", 40.0F, 74.0F);
        this.panelX = (int) saved[0];
        this.panelY = (int) saved[1];
        this.renderScale = Math.max(0.7F, Math.min(1.6F, this.getNumberValueBySettingName("Scale")));
    }

    private int scaledWidth() {
        return Math.round((float) CARD_W * this.renderScale);
    }

    private int scaledHeight() {
        return Math.round((float) CARD_H * this.renderScale);
    }

    private LivingEntity resolveTarget(Minecraft mc) {
        if (KillAura.targetEntity instanceof LivingEntity && KillAura.targetEntity.isAlive()
                && KillAura.targetEntity != mc.player) {
            return (LivingEntity) KillAura.targetEntity;
        }

        if (mc.pointedEntity instanceof LivingEntity && mc.pointedEntity.isAlive() && mc.pointedEntity != mc.player) {
            return (LivingEntity) mc.pointedEntity;
        }

        if (mc.objectMouseOver instanceof EntityRayTraceResult) {
            Entity hit = ((EntityRayTraceResult) mc.objectMouseOver).getEntity();
            if (hit instanceof LivingEntity && hit.isAlive() && hit != mc.player) {
                return (LivingEntity) hit;
            }
        }

        float range = this.getNumberValueBySettingName("Range");
        double closestSq = (double) range * (double) range;
        boolean playersOnly = this.getBooleanValueFromSettingName("Players Only");
        LivingEntity closest = null;

        for (Entity entity : mc.world.getAllEntities()) {
            if (!(entity instanceof LivingEntity) || entity == mc.player || !entity.isAlive()) {
                continue;
            }
            if (playersOnly && !(entity instanceof PlayerEntity)) {
                continue;
            }
            double distance = mc.player.getDistanceSq(entity);
            if (distance < closestSq) {
                closestSq = distance;
                closest = (LivingEntity) entity;
            }
        }
        return closest;
    }

    private void drawMoveHint() {
        if (!(Minecraft.getInstance().currentScreen instanceof ChatScreen)) {
            return;
        }
        RenderUtil.drawString(Resources.regular12, (float) this.panelX, (float) (this.panelY + this.scaledHeight() + 3),
                "Drag TargetHUD", RenderUtil2.applyAlpha(0xFFFEFEFE, 0.45F));
    }

    private void updateDragging(Minecraft mc) {
        if (!(mc.currentScreen instanceof ChatScreen)) {
            this.dragging = false;
            this.wasMouseDown = false;
            return;
        }

        double mouseX = mc.mouseHelper.getMouseX();
        double mouseY = mc.mouseHelper.getMouseY();
        boolean down = GLFW.glfwGetMouseButton(mc.getMainWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;

        if (down && !this.wasMouseDown
                && mouseX >= this.panelX && mouseX <= this.panelX + this.scaledWidth()
                && mouseY >= this.panelY && mouseY <= this.panelY + this.scaledHeight()) {
            this.dragging = true;
            this.dragOffsetX = (float) mouseX - this.panelX;
            this.dragOffsetY = (float) mouseY - this.panelY;
        }

        if (this.dragging && down) {
            int x = Math.max(0, Math.min((int) (mouseX - this.dragOffsetX),
                    mc.getMainWindow().getWidth() - this.scaledWidth()));
            int y = Math.max(0, Math.min((int) (mouseY - this.dragOffsetY),
                    mc.getMainWindow().getHeight() - this.scaledHeight()));
            HudPositions.set("ClassicTargetHUD", x, y);
        }

        if (this.dragging && !down) {
            HudPositions.save();
            this.dragging = false;
        }

        this.wasMouseDown = down;
    }
}
