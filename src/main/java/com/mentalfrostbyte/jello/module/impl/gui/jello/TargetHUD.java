package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.AutoAnchor;
import com.mentalfrostbyte.jello.module.impl.combat.AutoTrap;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.render.HudPositions;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.AbstractClientPlayerEntity;
import net.minecraft.client.gui.AbstractGui;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.EntityRayTraceResult;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

   
                                                                                          
                                                                                             
                                                                        
   
public class TargetHUD extends Module {
    private static final int CARD_W = 210;
    private static final int CARD_H = 62;
    private static final int AVATAR = 40;

    private final List<BurstParticle> particles = new ArrayList<>();
    private final Random random = new Random();

    private LivingEntity target;
    private LivingEntity lastTarget;
    private long lastTargetTime;
    private int lastTargetId = -1;
    private float lastHealthSeen = -1.0F;

    private float presence;
    private float intro;
    private float switchAnim = 1.0F;
    private float shake;
    private float healthRatio = 1.0F;
    private float smoothRatio = 1.0F;
    private long lastFrame;

    private int panelX;
    private int panelY;
    private float cardX;
    private float cardY;
    private float renderScale = 1.0F;
    private boolean hasLayout;
    /** Extra card height used by the 2D trap / anchor progress strip. */
    private int cardExtra;

    private float followScreenX;
    private float followScreenY;
    private boolean followValid;

    private boolean wasMouseDown;
    private boolean dragging;
    private float dragOffsetX;
    private float dragOffsetY;

    public TargetHUD() {
        super(ModuleCategory.GUI, "TargetHUD", "Notification-style target card with avatar and health");
        this.registerSetting(new NumberSetting("Range", "Target search range", 12.0F, 3.0F, 32.0F, 0.5F));
        this.registerSetting(new BooleanSetting("Blur", "Blur the world behind the card", true));
        this.registerSetting(new BooleanSetting("Keep Last", "Keep showing the last target briefly", true));
        this.registerSetting(new BooleanSetting("FollowTarget", "Pin the card to the current target on screen", true));
        this.registerSetting(new NumberSetting("Scale", "TargetHUD scale", 1.0F, 0.75F, 1.6F, 0.05F));
        this.registerSetting(new BooleanSetting("Players Only", "Ignore mobs when picking the nearest target", true));
        this.registerSetting(new BooleanSetting("Crystal Priority", "Prefer the crystal / trap / web target over KillAura", true));
        this.setAvailableOnClassic(false);
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (!this.shouldRender()) {
            return;
        }

        this.updateFollowPosition();
        if (this.getBooleanValueFromSettingName("Blur")) {
            this.layout();
            if (this.hasLayout && this.presence > 0.02F) {
                BlurEngine.drawBlur((int) this.cardX, (int) this.cardY, this.scaledWidth(), this.scaledHeight());
            }
        }
    }

    @EventTarget
    public void onRender2D(EventRender2DOffset event) {
        if (!this.shouldRender()) {
            return;
        }

        this.updateState();
        this.layout();
        LivingEntity shown = this.shownTarget();
        if (!this.hasLayout || this.presence < 0.02F || shown == null) {
            return;
        }

        boolean blur = this.getBooleanValueFromSettingName("Blur") && BlurEngine.frameBuff != null;
        if (blur) {
            RenderUtil.drawSampledBlur((int) this.cardX, (int) this.cardY,
                    this.scaledWidth(), this.scaledHeight());
        }

        GL11.glPushMatrix();
        GL11.glTranslatef(this.cardX, this.cardY, 0.0F);
        GL11.glScalef(this.renderScale, this.renderScale, 1.0F);
        this.drawCard(blur, shown);
        GL11.glPopMatrix();
        this.drawParticles();
        this.drawMoveHint();
    }

    private LivingEntity shownTarget() {
        return this.target != null ? this.target : this.lastTarget;
    }

    private boolean shouldRender() {
        Minecraft mc = Minecraft.getInstance();
        return this.isEnabled() && mc.player != null && mc.world != null && !mc.gameSettings.hideGUI;
    }

    private void updateState() {
        Minecraft mc = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        float delta = this.lastFrame == 0L ? 0.016F : Math.min(0.1F, (now - this.lastFrame) / 1000.0F);
        this.lastFrame = now;

        LivingEntity found = this.resolveTarget();
        if (found != null) {
            if (this.target != found) {
                this.switchAnim = 0.0F;
                this.lastHealthSeen = found.getHealth();
            }
            this.target = found;
            this.lastTarget = found;
            this.lastTargetTime = now;
        } else if (this.target != null && (!this.target.isAlive() || this.target.getDistance(mc.player) > 32.0F)) {
            this.target = null;
        }

        if (this.target == null && this.getBooleanValueFromSettingName("Keep Last")
                && this.lastTarget != null && this.lastTarget.isAlive()
                && now - this.lastTargetTime < 1500L) {
            this.target = this.lastTarget;
        }

                                                                                          
                                                                                             
                                                
        if (this.target == null && this.getBooleanValueFromSettingName("FollowTarget")
                && this.lastTarget != null && this.lastTarget.isAlive()
                && this.lastTarget != mc.player && this.lastTarget.getDistance(mc.player) <= 64.0F) {
            this.target = this.lastTarget;
        }

        if (this.target != null) {
            float health = this.target.getHealth();
            if (this.lastHealthSeen >= 0.0F && health < this.lastHealthSeen - 0.1F) {
                this.shake = 5.0F;
                this.spawnBurst();
            }
            this.lastHealthSeen = health;
            this.healthRatio = Math.max(0.0F, Math.min(1.0F, health / Math.max(1.0F, this.target.getMaxHealth())));
        } else {
            this.lastHealthSeen = -1.0F;
        }

        this.presence += ((this.target != null ? 1.0F : 0.0F) - this.presence) * Math.min(1.0F, delta * 9.0F);
        if (this.presence < 0.01F) {
            this.presence = 0.0F;
        }

        this.intro += (1.0F - this.intro) * Math.min(1.0F, delta * 10.0F);
        this.switchAnim = Math.min(1.0F, this.switchAnim + delta * 5.0F);
        this.shake *= Math.max(0.0F, 1.0F - delta * 10.0F);
        this.smoothRatio += (this.healthRatio - this.smoothRatio) * Math.min(1.0F, delta * 12.0F);

        this.updateParticles(delta);
        this.updateDragging(mc);
    }

    private void updateFollowPosition() {
        this.followValid = false;
        LivingEntity shown = this.shownTarget();
        if (shown == null) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        float partialTicks = mc.timer.renderPartialTicks;
        double targetX = shown.lastTickPosX + (shown.getPosX() - shown.lastTickPosX) * (double) partialTicks;
        double targetY = shown.lastTickPosY + (shown.getPosY() - shown.lastTickPosY) * (double) partialTicks;
        double targetZ = shown.lastTickPosZ + (shown.getPosZ() - shown.lastTickPosZ) * (double) partialTicks;
        double cameraX = mc.gameRenderer.getActiveRenderInfo().getPos().getX();
        double cameraY = mc.gameRenderer.getActiveRenderInfo().getPos().getY();
        double cameraZ = mc.gameRenderer.getActiveRenderInfo().getPos().getZ();

        double[] screen = RenderUtil.worldToScreen(
                targetX - cameraX,
                targetY + (double) shown.getHeight() + 0.35D - cameraY,
                targetZ - cameraZ
        );
        if (screen == null || screen[2] <= 0.0D || screen[2] >= 1.0D) {
            return;
        }

        this.followScreenX = (float) screen[0];
        this.followScreenY = (float) screen[1];
        this.followValid = true;
    }

    private void layout() {
        float[] saved = HudPositions.get("TargetHUD", 50.0F, 78.0F);
        this.panelX = (int) saved[0];
        this.panelY = (int) saved[1];
        this.renderScale = Math.max(0.75F, Math.min(1.6F, this.getNumberValueBySettingName("Scale")));
        this.cardExtra = this.progressHeight(this.shownTarget());

        boolean follow = this.getBooleanValueFromSettingName("FollowTarget")
                && this.followValid
                && this.shownTarget() != null
                && !(Minecraft.getInstance().currentScreen instanceof ChatScreen);
        if (follow) {
            int screenW = Minecraft.getInstance().getMainWindow().getWidth();
            int screenH = Minecraft.getInstance().getMainWindow().getHeight();
            int width = this.scaledWidth();
            int height = this.scaledHeight();
            this.cardX = Math.max(4.0F, Math.min((float) (screenW - width - 4),
                    this.followScreenX - (float) width / 2.0F));
            this.cardY = Math.max(4.0F, Math.min((float) (screenH - height - 4),
                    this.followScreenY - (float) height - 8.0F));
            this.hasLayout = true;
            return;
        }

        float shakeX = this.shake > 0.0F ? (float) Math.sin(System.nanoTime() / 4_000_000.0D) * this.shake : 0.0F;
                                                                                   
                                                                                                  
        float slide = (1.0F - this.switchAnim) * ((float) (CARD_H + this.cardExtra) * this.renderScale + 8.0F);
        this.cardX = this.panelX + shakeX;
                                                                                             
                                                                                
        this.cardY = Math.max(0.0F, this.panelY - slide);
        this.hasLayout = true;
    }

    private int scaledWidth() {
        return Math.round((float) CARD_W * this.renderScale);
    }

    private int scaledHeight() {
        return Math.round((float) (CARD_H + this.cardExtra) * this.renderScale);
    }

    private void drawCard(boolean blur, LivingEntity shown) {
        int alpha = (int) (255.0F * Math.max(0.0F, Math.min(1.0F, this.presence)));
        int x = 0;
        int y = 0;
        int height = CARD_H + this.cardExtra;

        int card = RenderUtil2.applyAlpha(0xF214141F, (float) alpha / 255.0F * (blur ? 0.52F : 0.93F));
        RenderUtil.drawRect2((float) x, (float) y, (float) CARD_W, (float) height, card);
        int border = new Color(1.0F, 1.0F, 1.0F, (float) alpha / 255.0F * 0.075F).getRGB();
        RenderUtil.drawRect2((float) x, (float) y, (float) CARD_W, 1.0F, border);
        RenderUtil.drawRect2((float) x, (float) (y + height - 1), (float) CARD_W, 1.0F, border);

        int avatarX = x + 8;
        int avatarY = y + 11;
        boolean face = false;
        if (shown instanceof AbstractClientPlayerEntity && shown.isAlive()) {
            try {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.color4f(1.0F, 1.0F, 1.0F, (float) alpha / 255.0F);
                Minecraft.getInstance().getTextureManager().bindTexture(((AbstractClientPlayerEntity) shown).getLocationSkin());
                AbstractGui.blit(new MatrixStack(), avatarX, avatarY, AVATAR, AVATAR, 8.0F, 8.0F, 8, 8, 64, 64);
                RenderSystem.disableBlend();
                face = true;
            } catch (Exception ignored) {
                face = false;
            }
        }

        if (!face) {
            RenderUtil.drawRect2((float) avatarX, (float) avatarY, (float) AVATAR, (float) AVATAR,
                    RenderUtil2.applyAlpha(0xFF2B4BFF, (float) alpha / 255.0F));
            String initial = shown.getName().getString().isEmpty()
                    ? "?" : shown.getName().getString().substring(0, 1).toUpperCase();
            RenderUtil.drawString(ResourceRegistry.JelloMediumFont20, (float) (avatarX + 13), (float) (avatarY + 9),
                    initial, RenderUtil2.applyAlpha(0xFFFFFFFF, (float) alpha / 255.0F));
        }

        String name = shown.getName().getString();
        name = name.replaceAll("(?i)\u00a7[0-9a-fk-or]", "");
        int textColor = new Color(1.0F, 1.0F, 1.0F, (float) alpha / 255.0F).getRGB();
        while (name.length() > 1 && ResourceRegistry.JelloLightFont20.getWidth(name) > CARD_W - 64) {
            name = name.substring(0, name.length() - 1);
        }
        RenderUtil.drawString(ResourceRegistry.JelloLightFont20, (float) (x + 56), (float) (y + 9), name, textColor);

        float hp = shown.getHealth();
        float maxHp = Math.max(1.0F, shown.getMaxHealth());
        float crystalDamage = this.crystalDamage(shown);
        String health = crystalDamage > 0.0F
                ? String.format("%.1f", hp) + " HP   " + String.format("%.1f", crystalDamage) + " DMG"
                : String.format("%.1f", hp) + " / " + String.format("%.1f", maxHp) + " HP";
        int desc = new Color(1.0F, 1.0F, 1.0F, (float) alpha / 255.0F * 0.60F).getRGB();
        RenderUtil.drawString(ResourceRegistry.JelloLightFont12, (float) (x + 56), (float) (y + 33), health, desc);

        int barX = x + 56;
        int barY = y + 50;
        int barW = CARD_W - 64;
        RenderUtil.drawRect2((float) barX, (float) barY, (float) barW, 5.0F,
                new Color(0.16F, 0.16F, 0.20F, (float) alpha / 255.0F).getRGB());
        float ratio = Math.max(0.0F, Math.min(1.0F, this.smoothRatio));
        int barColor = ratio > 0.5F ? 0xFF57D98B : ratio > 0.25F ? 0xFFF2C14E : 0xFFE05A5A;
        RenderUtil.drawRect2((float) barX, (float) barY, (float) (barW * ratio), 5.0F,
                RenderUtil2.applyAlpha(barColor, (float) alpha / 255.0F));

        this.drawCombatProgress(alpha, shown);
    }

    /** Height the card needs for the trap / anchor strip; zero when neither module owns this target. */
    private int progressHeight(LivingEntity shown) {
        if (shown == null) {
            return 0;
        }
        AutoTrap trap = AutoTrap.instance;
        if (trap != null && trap.isEnabled() && trap.target == shown && trap.plannedCells() > 0) {
            return 22;
        }
        AutoAnchor anchor = AutoAnchor.instance;
        if (anchor != null && anchor.isEnabled() && anchor.displayTarget == shown) {
            return 22;
        }
        return 0;
    }

    /** 2D strip under the health bar: cage fill for AutoTrap, three-phase meter for AutoAnchor. */
    private void drawCombatProgress(int alpha, LivingEntity shown) {
        if (this.cardExtra <= 0) {
            return;
        }
        float a = (float) alpha / 255.0F;
        int label = new Color(1.0F, 1.0F, 1.0F, a * 0.55F).getRGB();
        int track = new Color(0.16F, 0.16F, 0.20F, a).getRGB();
        int barX = 56;
        int barY = CARD_H + 14;
        int barW = CARD_W - 64;

        AutoTrap trap = AutoTrap.instance;
        if (trap != null && trap.isEnabled() && trap.target == shown) {
            float ratio = Math.max(0.0F, Math.min(1.0F, trap.cageProgress()));
            RenderUtil.drawString(ResourceRegistry.JelloLightFont12, (float) barX, (float) (CARD_H + 3),
                    "TRAP  " + trap.filledCells() + "/" + trap.plannedCells(), label);
            RenderUtil.drawRect2((float) barX, (float) barY, (float) barW, 4.0F, track);
            RenderUtil.drawRect2((float) barX, (float) barY, (float) (barW * ratio), 4.0F,
                    RenderUtil2.applyAlpha(0xFF3EE08A, a));
            return;
        }

        AutoAnchor anchor = AutoAnchor.instance;
        if (anchor != null && anchor.isEnabled() && anchor.displayTarget == shown) {
            int phase = anchor.phase();
            String text = phase == 0 ? "ANCHOR  PLACE"
                    : phase == 1 ? "ANCHOR  " + anchor.currentCharge() + "/"
                    + (anchor.immediateMode() ? 1 : anchor.chargeTarget())
                    : "ANCHOR  BURST";
            RenderUtil.drawString(ResourceRegistry.JelloLightFont12, (float) barX, (float) (CARD_H + 3), text, label);
            for (int segment = 0; segment < 3; segment++) {
                int color = segment <= phase ? RenderUtil2.applyAlpha(0xFF3EE08A, a) : track;
                RenderUtil.drawRect2((float) (barX + segment * 50), (float) barY, 46.0F, 4.0F, color);
            }
        }
    }

    private void drawMoveHint() {
        if (!(Minecraft.getInstance().currentScreen instanceof ChatScreen)) {
            return;
        }

        RenderUtil.drawString(ResourceRegistry.JelloLightFont12,
                (float) this.panelX, (float) (this.panelY + this.scaledHeight() + 3), "Drag TargetHUD",
                RenderUtil2.applyAlpha(0xFFFEFEFE, 0.45F));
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
            HudPositions.set("TargetHUD", x, y);
        }

        if (this.dragging && !down) {
            HudPositions.save();
            this.dragging = false;
        }

        this.wasMouseDown = down;
    }

    /** Target of whichever crystal-family module currently owns one; null when none is active. */
    private LivingEntity crystalTarget(Minecraft mc) {
        PlayerEntity crystal = com.mentalfrostbyte.jello.module.impl.combat.AutoCrystal.instance != null
                && com.mentalfrostbyte.jello.module.impl.combat.AutoCrystal.instance.isEnabled()
                ? com.mentalfrostbyte.jello.module.impl.combat.AutoCrystal.instance.displayTarget : null;
        if (this.alivePlayer(crystal, mc)) {
            return crystal;
        }

        PlayerEntity anchor = com.mentalfrostbyte.jello.module.impl.combat.AutoAnchor.instance != null
                && com.mentalfrostbyte.jello.module.impl.combat.AutoAnchor.instance.isEnabled()
                ? com.mentalfrostbyte.jello.module.impl.combat.AutoAnchor.instance.displayTarget : null;
        if (this.alivePlayer(anchor, mc)) {
            return anchor;
        }

        PlayerEntity trap = com.mentalfrostbyte.jello.module.impl.combat.AutoTrap.instance != null
                && com.mentalfrostbyte.jello.module.impl.combat.AutoTrap.instance.isEnabled()
                ? com.mentalfrostbyte.jello.module.impl.combat.AutoTrap.instance.target : null;
        if (this.alivePlayer(trap, mc)) {
            return trap;
        }

        PlayerEntity web = com.mentalfrostbyte.jello.module.impl.combat.AutoWeb.instance != null
                && com.mentalfrostbyte.jello.module.impl.combat.AutoWeb.instance.isEnabled()
                ? com.mentalfrostbyte.jello.module.impl.combat.AutoWeb.hudTarget : null;
        return this.alivePlayer(web, mc) ? web : null;
    }

    /** Damage the crystal aura expects to deal to this target right now; 0 when it is not the crystal target. */
    private float crystalDamage(LivingEntity shown) {
        if (com.mentalfrostbyte.jello.module.impl.combat.AutoCrystal.instance == null
                || !com.mentalfrostbyte.jello.module.impl.combat.AutoCrystal.instance.isEnabled()
                || com.mentalfrostbyte.jello.module.impl.combat.AutoCrystal.instance.displayTarget != shown) {
            return 0.0F;
        }
        return com.mentalfrostbyte.jello.module.impl.combat.AutoCrystal.instance.lastDamage;
    }

    private boolean alivePlayer(PlayerEntity player, Minecraft mc) {
        return player != null && player.isAlive() && player != mc.player;
    }

    private LivingEntity resolveTarget() {
        Minecraft mc = Minecraft.getInstance();

        if (this.getBooleanValueFromSettingName("Crystal Priority")) {
            LivingEntity crystalTarget = this.crystalTarget(mc);
            if (crystalTarget != null) {
                return crystalTarget;
            }
        }

        if (KillAura.targetEntity instanceof LivingEntity && KillAura.targetEntity.isAlive()
                && KillAura.targetEntity != mc.player) {
            return (LivingEntity) KillAura.targetEntity;
        }

        if (mc.pointedEntity instanceof LivingEntity && mc.pointedEntity.isAlive()
                && mc.pointedEntity != mc.player
                && mc.player.getDistanceSq(mc.pointedEntity) <= 1024.0D) {
            return (LivingEntity) mc.pointedEntity;
        }

        if (mc.objectMouseOver instanceof EntityRayTraceResult) {
            Entity hit = ((EntityRayTraceResult) mc.objectMouseOver).getEntity();
            if (hit instanceof LivingEntity && hit.isAlive() && hit != mc.player) {
                return (LivingEntity) hit;
            }
        }

        float range = this.getNumberValueBySettingName("Range");
        double rangeSq = (double) range * (double) range;
        boolean playersOnly = this.getBooleanValueFromSettingName("Players Only");
        LivingEntity closest = null;
        double closestDistance = rangeSq;

        for (Entity entity : mc.world.getAllEntities()) {
            if (!(entity instanceof LivingEntity) || entity == mc.player || !entity.isAlive()) {
                continue;
            }
            if (playersOnly && !(entity instanceof PlayerEntity)) {
                continue;
            }

            double distance = mc.player.getDistanceSq(entity);
            if (distance < closestDistance) {
                closestDistance = distance;
                closest = (LivingEntity) entity;
            }
        }

        return closest;
    }

    private void spawnBurst() {
        float centerX = this.cardX + this.scaledWidth() / 2.0F;
        float centerY = this.cardY + this.scaledHeight() / 2.0F;
        for (int i = 0; i < 14; i++) {
            double angle = this.random.nextDouble() * Math.PI * 2.0D;
            double speed = 1.2D + this.random.nextDouble() * 3.2D;
            BurstParticle particle = new BurstParticle();
            particle.x = centerX;
            particle.y = centerY;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.life = 1.0F;
            particle.size = 4.0F + this.random.nextFloat() * 6.0F;
            int[] colors = {0xFFFF6B6B, 0xFFFFD166, 0xFFFFFFFF};
            particle.color = colors[this.random.nextInt(colors.length)];
            this.particles.add(particle);
        }
    }

    private void updateParticles(float delta) {
        Iterator<BurstParticle> iterator = this.particles.iterator();
        while (iterator.hasNext()) {
            BurstParticle particle = iterator.next();
            particle.x += particle.vx;
            particle.y += particle.vy;
            particle.vy += 0.16F;
            particle.vx *= 0.94F;
            particle.life -= delta * 2.2F;
            if (particle.life <= 0.0F) {
                iterator.remove();
            }
        }
    }

    private void drawParticles() {
        GL11.glEnable(GL11.GL_BLEND);
        for (BurstParticle particle : this.particles) {
            float alpha = Math.max(0.0F, Math.min(1.0F, particle.life));
            float size = particle.size * (0.5F + alpha * 0.5F);
            RenderUtil.drawImage((float) particle.x - size / 2.0F, (float) particle.y - size / 2.0F, size, size,
                    Resources.particlePNG, RenderUtil2.applyAlpha(particle.color, alpha * 0.9F));
        }
        GL11.glDisable(GL11.GL_BLEND);
    }

    private static class BurstParticle {
        double x;
        double y;
        double vx;
        double vy;
        float life;
        float size;
        int color;
    }
}
