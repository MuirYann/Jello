package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.AutoAnchor;
import com.mentalfrostbyte.jello.module.impl.combat.AutoCrystal;
import com.mentalfrostbyte.jello.module.impl.combat.AutoTrap;
import com.mentalfrostbyte.jello.module.impl.combat.AutoWeb;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.impl.combat.killaura.TimedEntity;
import com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.NormalJelloRenderer;
import com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.SimpleJelloRenderer;
import com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudStyle;
import com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudLayout;
import com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudModel;
import com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudMotion;
import com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudMotion.Entry;
import com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudModel.Card;
import com.mentalfrostbyte.jello.module.impl.gui.jello.targethud.TargetHudModel.Target;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.render.HudPositions;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.HudWetness;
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
import org.newdawn.slick.TrueTypeFont;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public class TargetHUD extends Module {
    private static final int CARD_W = TargetHudModel.CARD_WIDTH;
    private static final int CARD_H = TargetHudModel.CARD_HEIGHT;
    private static final int PROGRESS_H = TargetHudModel.PROGRESS_HEIGHT;
    private static final int MAX_TARGETS = TargetHudModel.MAX_TARGETS;
    private static final int TEXT_X = 48;
    private static final double MAX_DISTANCE_SQ = 32.0D * 32.0D;

    // Slots, health and animation state belong to each entity, not the primary target.
    private final TargetHudModel<LivingEntity> model = new TargetHudModel<>();
    private final TargetHudMotion<LivingEntity> motion = new TargetHudMotion<>();
    private float frameShake;
    private final List<BurstParticle> particles = new ArrayList<>();
    private final Random random = new Random();
    private TargetHudLayout grid;
    private TargetHudStyle frameStyle = TargetHudStyle.NORMAL;
    private boolean followValid;
    private int followX;
    private int followY;
    private int panelX;
    private int panelY;
    private boolean framePrepared;
    private boolean blurPrepared;
    private boolean wasMouseDown;
    private boolean dragging;
    private float dragOffsetX;
    private float dragOffsetY;

    public TargetHUD() {
        super(ModuleCategory.GUI, "TargetHUD", "Normal and Simple Jello target cards with health and combat progress");
        // Missing Mode belongs to the original notification card; explicit Simple Jello is retained.
        // ModeSetting also normalizes an old unsupported Nomal value to the Normal default.
        this.registerSetting(new ModeSetting("Mode", "Target HUD design", 0, "Normal", "Simple Jello"));
        this.registerSetting(new BooleanSetting("Multi Show", "Show up to six targets in a fixed 2D grid", false));
        this.registerSetting(new NumberSetting<>("Range", "Crosshair and nearby target search range", 12.0F, 3.0F, 32.0F, 0.5F));
        this.registerSetting(new BooleanSetting("Blur", "Use Jello Blur behind each card", true));
        this.registerSetting(new BooleanSetting("Keep Last", "Keep showing lost targets briefly", true));
        this.registerSetting(new NumberSetting<>("Scale", "TargetHUD scale", 1.0F, 0.75F, 1.6F, 0.05F));
        this.registerSetting(new BooleanSetting("Players Only", "Ignore mobs when picking nearby targets", true));
        this.registerSetting(new BooleanSetting("Crystal Priority", "Prefer the crystal / trap / web target over KillAura", true));
        this.registerSetting(new BooleanSetting("FollowTarget", "Pin the Normal single-target card to its target", true));
        this.setAvailableOnClassic(false);
    }

    @Override
    public void onDisable() {
        this.finishDragging();
        this.resetCards();
    }

    @EventTarget
    public void onWorldLoad(EventLoadWorld event) {
        this.finishDragging();
        this.resetCards();
    }

    @EventTarget
    @HighestPriority
    public void onRender3D(EventRender3D event) {
        this.framePrepared = false;
        this.blurPrepared = false;
        if (!this.shouldRender()) {
            this.finishDragging();
            return;
        }

        // Project FollowTarget only while the world matrices are still active.
        this.prepareFrame(true);
        this.framePrepared = true;
        this.blurPrepared = this.getBooleanValueFromSettingName("Blur")
                && Client.getInstance().guiManager.getHqIngameBlur();
        if (this.blurPrepared) {
            for (Entry<LivingEntity> entry : this.motion.entries()) {
                if (entry.presence() > 0.02F) {
                    BlurEngine.drawBlur((int) Math.floor(this.cardX(entry)), (int) Math.floor(this.cardY(entry)),
                            (int) Math.ceil(this.frameStyle.width() * this.grid.scale()) + 1,
                            (int) Math.ceil((this.frameStyle.height() + entry.card().extra()) * this.grid.scale()) + 1);
                }
            }
        }
    }

    @EventTarget
    @HighestPriority
    public void onRender2D(EventRender2DOffset event) {
        boolean prepared = this.framePrepared;
        boolean useBlur = this.blurPrepared;
        this.framePrepared = false;
        this.blurPrepared = false;
        if (!this.shouldRender()) {
            this.finishDragging();
            return;
        }
        if (!prepared) {
            // Do not sample a stale scene when the corresponding 3D event was skipped.
            this.prepareFrame(false);
        }

        Minecraft mc = Minecraft.getInstance();
        try (UiDrawContext context = UiDrawContext.begin(mc.getMainWindow().getFramebufferWidth(),
                mc.getMainWindow().getFramebufferHeight(), GuiManager.getRenderScaleFactor())) {
            prepareOverlay();
            for (Entry<LivingEntity> entry : this.motion.entries()) {
                if (entry.presence() <= 0.02F) {
                    continue;
                }
                try (UiDrawContext.Scope ignored = context.push()) {
                    context.translate(this.cardX(entry), this.cardY(entry));
                    context.scale(this.grid.scale(), this.grid.scale());
                    // All layers, including the sampled blur, inherit presence exactly once.
                    context.multiplyOpacity(entry.presence());
                    this.drawCard(entry.card(), useBlur && BlurEngine.frameBuff != null);
                }
            }
            this.drawParticles();
            this.drawMoveHint();
        }
    }

    private boolean shouldRender() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.world == null) {
            this.resetCards();
            return false;
        }
        return this.isEnabled() && !mc.gameSettings.hideGUI
                && GuiManager.getHudWidth() > 0 && GuiManager.getHudHeight() > 0;
    }

    private void prepareFrame(boolean projectFollow) {
        Minecraft mc = Minecraft.getInstance();
        this.frameStyle = TargetHudStyle.fromSetting(this.getStringSettingValueByName("Mode"));
        this.followValid = false;
        boolean multi = this.getBooleanValueFromSettingName("Multi Show");
        List<LivingEntity> found = this.resolveTargets(mc, multi);
        // Wait for retained real targets to finish fading before introducing a chat preview.
        if (found.isEmpty() && mc.currentScreen instanceof ChatScreen
                && this.model.cards().stream().noneMatch(card -> card.entity() != mc.player)) {
            found.add(mc.player);
        }

        List<Target<LivingEntity>> snapshots = new ArrayList<>();
        Set<UUID> active = new HashSet<>();
        for (LivingEntity entity : found) {
            if (active.add(entity.getUniqueID())) {
                snapshots.add(this.snapshot(entity, true, mc));
            }
        }
        for (Card<LivingEntity> card : this.model.cards()) {
            LivingEntity entity = card.entity();
            if (!active.contains(card.id()) && entity != mc.player && this.presentInWorld(entity, mc)) {
                snapshots.add(this.snapshot(entity, false, mc));
            }
        }
        long now = System.nanoTime();
        float delta = this.model.update(snapshots, multi, this.getBooleanValueFromSettingName("Keep Last"), now);
        this.frameShake = (float) Math.sin(now / 4_000_000.0D);
        this.layout(multi);
        this.motion.update(this.model.cards(), this.grid, this.frameStyle, multi, delta);
        this.updateParticles(delta);
        if (projectFollow) {
            this.updateFollowPosition(mc, multi);
        }
        this.updateDragging(mc);
        for (Card<LivingEntity> card : this.model.cards()) {
            if (card.damaged()) {
                this.spawnBurst(card);
            }
        }
    }

    private Target<LivingEntity> snapshot(LivingEntity entity, boolean active, Minecraft mc) {
        boolean preview = entity == mc.player;
        return new Target<>(entity.getUniqueID(), entity, entity.getHealth(), entity.getMaxHealth(),
                this.progressHeight(entity), active,
                !preview && entity.isAlive() && mc.player.getDistanceSq(entity) <= MAX_DISTANCE_SQ, preview);
    }

    private void layout(boolean multi) {
        int highestSlot = 0;
        int singleExtra = 0;
        for (Card<LivingEntity> card : this.model.cards()) {
            highestSlot = Math.max(highestSlot, card.slot());
            singleExtra = Math.max(singleExtra, card.extra());
        }
        this.grid = TargetHudLayout.calculate(GuiManager.getHudWidth(), GuiManager.getHudHeight(),
                this.getNumberValueBySettingName("Scale"), multi, highestSlot, singleExtra, this.frameStyle);
        float[] saved = HudPositions.get("TargetHUD", 50.0F, 78.0F);
        this.panelX = this.grid.clampX(saved[0]);
        this.panelY = this.grid.clampY(saved[1]);
    }

    private void updateFollowPosition(Minecraft mc, boolean multi) {
        if (this.frameStyle != TargetHudStyle.NORMAL || multi
                || !this.getBooleanValueFromSettingName("FollowTarget")
                || mc.currentScreen instanceof ChatScreen || this.model.cards().isEmpty()) {
            return;
        }
        LivingEntity shown = this.model.cards().iterator().next().entity();
        if (shown == mc.player) {
            return;
        }
        float partial = mc.getRenderPartialTicks();
        double x = shown.lastTickPosX + (shown.getPosX() - shown.lastTickPosX) * partial;
        double y = shown.lastTickPosY + (shown.getPosY() - shown.lastTickPosY) * partial;
        double z = shown.lastTickPosZ + (shown.getPosZ() - shown.lastTickPosZ) * partial;
        net.minecraft.util.math.vector.Vector3d camera = mc.gameRenderer.getActiveRenderInfo().getPos();
        // worldToScreen already returns GuiManager HUD coordinates, including DPI scaling.
        double[] screen = RenderUtil.worldToScreen(x - camera.x,
                y + shown.getHeight() + 0.35D - camera.y, z - camera.z);
        if (screen == null || !Double.isFinite(screen[0]) || !Double.isFinite(screen[1])
                || screen[2] <= 0.0D || screen[2] >= 1.0D) {
            return;
        }
        this.followX = this.grid.followX((float) screen[0]);
        this.followY = this.grid.followY((float) screen[1]);
        this.followValid = true;
    }

    private float cardX(Entry<LivingEntity> entry) {
        float x = this.followValid ? this.followX : this.panelX + entry.x();
        if (this.frameStyle == TargetHudStyle.NORMAL && !this.followValid) {
            x += this.frameShake * entry.card().shake() * this.grid.scale();
        }
        // Slide offsets may cross the viewport edge; clipping them here cancels Side In/Out.
        return x;
    }

    private float cardY(Entry<LivingEntity> entry) {
        if (this.followValid) {
            return this.followY;
        }
        float y = this.panelY + entry.y();
        if (this.frameStyle == TargetHudStyle.NORMAL && !this.getBooleanValueFromSettingName("Multi Show")) {
            y -= (1.0F - entry.card().switchIntro())
                    * ((this.frameStyle.height() + entry.card().extra()) * this.grid.scale() + 8.0F);
        }
        return Math.max(0.0F, y);
    }

    private void drawCard(Card<LivingEntity> card, boolean useBlur) {
        if (this.frameStyle == TargetHudStyle.NORMAL) {
            NormalJelloRenderer.drawPanel(card.extra(), useBlur);
        } else {
            SimpleJelloRenderer.drawPanel(card.smoothRatio(), card.extra(), useBlur);
        }
        // The context supplies presence and scale once; foreground remains dry and readable.
        HudWetness.draw(0.0F, 0.0F, this.frameStyle.width(), this.frameStyle.height() + card.extra(),
                this.frameStyle.radius(), card.id().hashCode(), 1.0F);
        prepareOverlay();
        this.drawAvatar(card.entity());
        if (this.frameStyle == TargetHudStyle.NORMAL) {
            this.drawNormalContents(card);
        } else {
            this.drawSimpleContents(card);
        }
        this.drawCombatProgress(card.entity(), card.extra());
    }

    private void drawSimpleContents(Card<LivingEntity> card) {
        LivingEntity shown = card.entity();
        float intro = 1.0F - (float) Math.pow(1.0F - card.intro(), 3.0D);
        float slide = (1.0F - intro) * 7.0F;
        float textAlpha = 0.35F + 0.65F * intro;
        String name = this.displayName(shown);
        float textWidth = CARD_W - TEXT_X - slide - 6.0F;
        RenderUtil.drawString(ResourceRegistry.JelloLightFont14, TEXT_X + slide, 8.0F,
                fitText(ResourceRegistry.JelloLightFont14, name, textWidth),
                RenderUtil2.applyAlpha(0xFFF7F9FC, textAlpha));
        float damage = this.crystalDamage(shown);
        String health = damage > 0.0F
                ? String.format(Locale.ROOT, "%.1f HP  %.1f DMG", card.health(), damage)
                : String.format(Locale.ROOT, "Health %.1f / %.1f", card.health(), card.maxHealth());
        RenderUtil.drawString(ResourceRegistry.JelloLightFont12, TEXT_X + slide, 26.0F,
                fitText(ResourceRegistry.JelloLightFont12, health, textWidth),
                RenderUtil2.applyAlpha(0xFFF7F9FC, textAlpha));
    }

    private void drawNormalContents(Card<LivingEntity> card) {
        LivingEntity shown = card.entity();
        int textX = TargetHudStyle.NORMAL.textX();
        float textWidth = TargetHudStyle.NORMAL.width() - 64.0F;
        RenderUtil.drawString(ResourceRegistry.JelloLightFont20, textX, 9.0F,
                fitText(ResourceRegistry.JelloLightFont20, this.displayName(shown), textWidth), 0xFFFFFFFF);
        float damage = this.crystalDamage(shown);
        String health = damage > 0.0F
                ? String.format(Locale.ROOT, "%.1f HP   %.1f DMG", card.health(), damage)
                : String.format(Locale.ROOT, "%.1f / %.1f HP", card.health(), card.maxHealth());
        RenderUtil.drawString(ResourceRegistry.JelloLightFont12, textX, 33.0F,
                fitText(ResourceRegistry.JelloLightFont12, health, textWidth), 0x99FFFFFF);
        NormalJelloRenderer.drawHealth(card.smoothRatio());
    }

    private String displayName(LivingEntity entity) {
        return entity.getName().getString().replaceAll("(?i)\u00a7[0-9a-fk-or]", "");
    }

    private static String fitText(TrueTypeFont font, String text, float width) {
        if (font.getWidth(text) <= width) {
            return text;
        }
        String ellipsis = "\u2026";
        while (!text.isEmpty() && font.getWidth(text + ellipsis) > width) {
            text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
        }
        return font.getWidth(ellipsis) <= width ? text + ellipsis : "";
    }

    private void drawAvatar(LivingEntity shown) {
        if (this.frameStyle == TargetHudStyle.SIMPLE_JELLO) {
            SimpleJelloRenderer.drawAvatar(() -> this.drawAvatarContents(shown));
        } else {
            this.drawAvatarContents(shown);
        }
    }

    private void drawAvatarContents(LivingEntity shown) {
        int x = this.frameStyle.avatarX();
        int y = this.frameStyle.avatarY();
        int size = this.frameStyle.avatarSize();
        if (shown instanceof AbstractClientPlayerEntity) {
            try {
                // Native Minecraft blits do not apply UiDrawContext opacity themselves.
                RenderSystem.color4f(1.0F, 1.0F, 1.0F, UiDrawContext.applyOpacity(1.0F));
                Minecraft.getInstance().getTextureManager().bindTexture(((AbstractClientPlayerEntity) shown).getLocationSkin());
                MatrixStack matrices = new MatrixStack();
                AbstractGui.blit(matrices, x, y, size, size, 8.0F, 8.0F, 8, 8, 64, 64);
                if (this.frameStyle == TargetHudStyle.SIMPLE_JELLO) {
                    AbstractGui.blit(matrices, x, y, size, size, 40.0F, 8.0F, 8, 8, 64, 64);
                }
                prepareOverlay();
                return;
            } catch (Exception ignored) {
                // Nonstandard NPC skins still receive the readable initial fallback.
                prepareOverlay();
            }
        }
        RenderUtil.drawRect2(x, y, size, size, 0xFF2B4BFF);
        String name = this.displayName(shown);
        String initial = name.isEmpty() ? "?"
                : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
        TrueTypeFont font = ResourceRegistry.JelloMediumFont20;
        RenderUtil.drawString(font, x + (size - font.getWidth(initial)) / 2.0F,
                y + (size - font.getHeight(initial)) / 2.0F, initial, 0xFFFFFFFF);
    }

    private int progressHeight(LivingEntity shown) {
        AutoTrap trap = AutoTrap.instance;
        if (trap != null && trap.isEnabled() && trap.target == shown && trap.plannedCells() > 0) {
            return PROGRESS_H;
        }
        AutoAnchor anchor = AutoAnchor.instance;
        return anchor != null && anchor.isEnabled() && anchor.displayTarget == shown ? PROGRESS_H : 0;
    }

    private void drawCombatProgress(LivingEntity shown, int extra) {
        if (extra <= 0) {
            return;
        }
        boolean normal = this.frameStyle == TargetHudStyle.NORMAL;
        int label = normal ? 0x8CFFFFFF : 0xA6FFFFFF;
        int track = 0xFF292932;
        int barX = this.frameStyle.textX();
        int labelY = this.frameStyle.height() + (normal ? 6 : 3);
        int barY = this.frameStyle.height() + (normal ? 21 : 19);
        int barW = this.frameStyle.width() - barX - (normal ? 8 : 6);
        float barHeight = normal ? 4.0F : 3.0F;
        AutoTrap trap = AutoTrap.instance;
        if (trap != null && trap.isEnabled() && trap.target == shown && trap.plannedCells() > 0) {
            float ratio = Math.max(0.0F, Math.min(1.0F, trap.cageProgress()));
            RenderUtil.drawString(ResourceRegistry.JelloLightFont12, barX, labelY,
                    "TRAP  " + trap.filledCells() + "/" + trap.plannedCells(), label);
            RenderUtil.drawRect2(barX, barY, barW, barHeight, track);
            RenderUtil.drawRect2(barX, barY, barW * ratio, barHeight, 0xFF3EE08A);
            return;
        }
        AutoAnchor anchor = AutoAnchor.instance;
        if (anchor != null && anchor.isEnabled() && anchor.displayTarget == shown) {
            int phase = anchor.phase();
            String text = phase == 0 ? "ANCHOR  PLACE"
                    : phase == 1 ? "ANCHOR  " + anchor.currentCharge() + "/"
                    + (anchor.immediateMode() ? 1 : anchor.chargeTarget()) : "ANCHOR  BURST";
            RenderUtil.drawString(ResourceRegistry.JelloLightFont12, barX, labelY, text, label);
            float segmentWidth = (barW - 8.0F) / 3.0F;
            for (int segment = 0; segment < 3; segment++) {
                RenderUtil.drawRect2(barX + segment * (segmentWidth + 4.0F), barY, segmentWidth, barHeight,
                        segment <= phase ? 0xFF3EE08A : track);
            }
        }
    }

    private void drawMoveHint() {
        if (Minecraft.getInstance().currentScreen instanceof ChatScreen) {
            float y = this.panelY + this.grid.scaledHeight() + 3.0F;
            if (y + 14.0F > GuiManager.getHudHeight()) {
                y = Math.max(0.0F, this.panelY - 16.0F);
            }
            RenderUtil.drawString(ResourceRegistry.JelloLightFont12, this.panelX, y,
                    "Drag TargetHUD", 0x73FEFEFE);
        }
    }

    private void updateDragging(Minecraft mc) {
        if (!(mc.currentScreen instanceof ChatScreen)) {
            this.finishDragging();
            return;
        }
        double mouseX = GuiManager.getHudMouseX();
        double mouseY = GuiManager.getHudMouseY();
        boolean down = GLFW.glfwGetMouseButton(mc.getMainWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        if (down && !this.wasMouseDown && !this.model.cards().isEmpty()
                && mouseX >= this.panelX && mouseX <= this.panelX + this.grid.scaledWidth()
                && mouseY >= this.panelY && mouseY <= this.panelY + this.grid.scaledHeight()) {
            this.dragging = true;
            this.dragOffsetX = (float) mouseX - this.panelX;
            this.dragOffsetY = (float) mouseY - this.panelY;
        }
        if (this.dragging && down) {
            this.panelX = this.grid.clampX((float) mouseX - this.dragOffsetX);
            this.panelY = this.grid.clampY((float) mouseY - this.dragOffsetY);
            HudPositions.set("TargetHUD", this.panelX, this.panelY);
        }
        if (this.dragging && !down) {
            this.finishDragging();
        }
        this.wasMouseDown = down;
    }

    private void finishDragging() {
        if (this.dragging) {
            HudPositions.save();
        }
        this.dragging = false;
        this.wasMouseDown = false;
    }

    private List<LivingEntity> resolveTargets(Minecraft mc, boolean multi) {
        List<LivingEntity> result = new ArrayList<>();
        List<LivingEntity> nearby = null;
        this.addTarget(result, this.resolvePriorityTarget(mc), mc);
        if (result.isEmpty()) {
            nearby = this.nearbyTargets(mc, multi ? MAX_TARGETS : 1, Set.of());
            if (!nearby.isEmpty()) this.addTarget(result, nearby.get(0), mc);
        }
        if (!multi) {
            return result;
        }
        this.addTarget(result, AutoCrystal.instance != null && AutoCrystal.instance.isEnabled()
                ? AutoCrystal.instance.displayTarget : null, mc);
        this.addTarget(result, AutoAnchor.instance != null && AutoAnchor.instance.isEnabled()
                ? AutoAnchor.instance.displayTarget : null, mc);
        this.addTarget(result, AutoTrap.instance != null && AutoTrap.instance.isEnabled()
                ? AutoTrap.instance.target : null, mc);
        this.addTarget(result, AutoWeb.instance != null && AutoWeb.instance.isEnabled() ? AutoWeb.hudTarget : null, mc);
        KillAura aura = this.aura();
        if (aura != null && aura.isEnabled()) {
            for (TimedEntity target : KillAura.getTargets(aura)) {
                if (target != null && target.getEntity() instanceof LivingEntity) {
                    this.addTarget(result, (LivingEntity) target.getEntity(), mc);
                }
            }
        }
        int remaining = (multi ? MAX_TARGETS : 1) - result.size();
        if (remaining <= 0) {
            return result;
        }
        if (nearby == null) {
            Set<UUID> selected = new HashSet<>();
            for (LivingEntity entity : result) selected.add(entity.getUniqueID());
            nearby = this.nearbyTargets(mc, remaining, selected);
        }
        for (LivingEntity entity : nearby) {
            this.addTarget(result, entity, mc);
            if (result.size() >= MAX_TARGETS) break;
        }
        return result;
    }

    private List<LivingEntity> nearbyTargets(Minecraft mc, int limit, Set<UUID> selected) {
        Comparator<LivingEntity> nearest = Comparator.comparingDouble((LivingEntity entity) -> mc.player.getDistanceSq(entity))
                .thenComparing(Entity::getUniqueID);
        List<LivingEntity> nearby = new ArrayList<>(limit);
        for (Entity entity : mc.world.getAllEntities()) {
            if (!this.validSearchTarget(entity, mc) || selected.contains(entity.getUniqueID())) continue;
            LivingEntity candidate = (LivingEntity) entity;
            // Keep only the nearest distinct UUIDs; sorting every loaded entity each frame is unnecessary.
            LivingEntity duplicate = null;
            for (LivingEntity kept : nearby) {
                if (kept.getUniqueID().equals(candidate.getUniqueID())) {
                    duplicate = kept;
                    break;
                }
            }
            if (duplicate != null) {
                if (nearest.compare(candidate, duplicate) >= 0) continue;
                nearby.remove(duplicate);
            }
            int index = 0;
            while (index < nearby.size() && nearest.compare(nearby.get(index), candidate) <= 0) index++;
            if (index < limit) {
                nearby.add(index, candidate);
                if (nearby.size() > limit) nearby.remove(limit);
            }
        }
        return nearby;
    }

    private void addTarget(List<LivingEntity> targets, LivingEntity entity, Minecraft mc) {
        if (targets.size() < MAX_TARGETS && this.validTarget(entity, mc)
                && targets.stream().noneMatch(target -> target.getUniqueID().equals(entity.getUniqueID()))) {
            targets.add(entity);
        }
    }

    private boolean presentInWorld(Entity entity, Minecraft mc) {
        return entity != null && entity.world == mc.world && mc.world.getEntityByID(entity.getEntityId()) == entity;
    }

    private boolean validTarget(Entity entity, Minecraft mc) {
        return entity instanceof LivingEntity && entity.isAlive() && entity != mc.player
                && this.presentInWorld(entity, mc) && mc.player.getDistanceSq(entity) <= MAX_DISTANCE_SQ;
    }

    private boolean validSearchTarget(Entity entity, Minecraft mc) {
        float range = this.getNumberValueBySettingName("Range");
        range = Float.isFinite(range) ? Math.max(3.0F, Math.min(32.0F, range)) : 12.0F;
        return this.validTarget(entity, mc)
                && (!this.getBooleanValueFromSettingName("Players Only") || entity instanceof PlayerEntity)
                && mc.player.getDistanceSq(entity) <= (double) range * range
                && (Client.getInstance().botManager == null || !Client.getInstance().botManager.isBot(entity));
    }

    private KillAura aura() {
        return (KillAura) Client.getInstance().moduleManager.getModuleByClass(KillAura.class);
    }

    private LivingEntity crystalTarget(Minecraft mc) {
        LivingEntity[] combatTargets = {
                AutoCrystal.instance != null && AutoCrystal.instance.isEnabled() ? AutoCrystal.instance.displayTarget : null,
                AutoAnchor.instance != null && AutoAnchor.instance.isEnabled() ? AutoAnchor.instance.displayTarget : null,
                AutoTrap.instance != null && AutoTrap.instance.isEnabled() ? AutoTrap.instance.target : null,
                AutoWeb.instance != null && AutoWeb.instance.isEnabled() ? AutoWeb.hudTarget : null
        };
        for (LivingEntity entity : combatTargets) {
            if (this.validTarget(entity, mc)) {
                return entity;
            }
        }
        return null;
    }

    private float crystalDamage(LivingEntity shown) {
        float damage = AutoCrystal.instance != null && AutoCrystal.instance.isEnabled()
                && AutoCrystal.instance.displayTarget == shown ? AutoCrystal.instance.lastDamage : 0.0F;
        return Float.isFinite(damage) && damage > 0.0F ? damage : 0.0F;
    }

    private LivingEntity resolvePriorityTarget(Minecraft mc) {
        if (this.getBooleanValueFromSettingName("Crystal Priority")) {
            LivingEntity crystal = this.crystalTarget(mc);
            if (crystal != null) {
                return crystal;
            }
        }
        KillAura aura = this.aura();
        if (aura != null && aura.isEnabled() && this.validTarget(KillAura.targetEntity, mc)) {
            return (LivingEntity) KillAura.targetEntity;
        }
        if (this.validSearchTarget(mc.pointedEntity, mc)) {
            return (LivingEntity) mc.pointedEntity;
        }
        if (mc.objectMouseOver instanceof EntityRayTraceResult) {
            Entity hit = ((EntityRayTraceResult) mc.objectMouseOver).getEntity();
            if (this.validSearchTarget(hit, mc)) {
                return (LivingEntity) hit;
            }
        }
        // Priority changes ordering; combat module targets remain available in either order.
        LivingEntity crystal = this.crystalTarget(mc);
        if (crystal != null) {
            return crystal;
        }
        return null;
    }

    private void resetCards() {
        this.model.clear();
        this.motion.clear();
        this.particles.clear();
        this.grid = null;
        this.followValid = false;
        this.framePrepared = false;
        this.blurPrepared = false;
    }

    private void spawnBurst(Card<LivingEntity> card) {
        boolean normal = this.frameStyle == TargetHudStyle.NORMAL;
        for (int i = 0; i < (normal ? 18 : 12); i++) {
            double angle = this.random.nextDouble() * Math.PI * 2.0D;
            double speed = normal ? 54.0D + this.random.nextDouble() * 144.0D
                    : 36.0D + this.random.nextDouble() * 64.0D;
            BurstParticle particle = new BurstParticle();
            particle.card = card;
            particle.x = normal ? this.frameStyle.width() / 2.0D
                    : this.frameStyle.avatarX() + this.frameStyle.avatarSize() / 2.0D;
            particle.y = normal ? (this.frameStyle.height() + card.extra()) / 2.0D
                    : this.frameStyle.avatarY() + this.frameStyle.avatarSize() / 2.0D;
            particle.vx = Math.cos(angle) * speed;
            particle.vy = Math.sin(angle) * speed;
            particle.life = 1.0F;
            particle.size = normal ? 8.0F + this.random.nextFloat() * 8.0F
                    : 3.0F + this.random.nextFloat() * 4.0F;
            int[] colors = {0xFFFF6B6B, 0xFFFFD166, 0xFFFFFFFF};
            particle.color = colors[this.random.nextInt(colors.length)];
            this.particles.add(particle);
        }
    }

    private void updateParticles(float delta) {
        Iterator<BurstParticle> iterator = this.particles.iterator();
        while (iterator.hasNext()) {
            BurstParticle particle = iterator.next();
            particle.x += particle.vx * delta;
            particle.y += particle.vy * delta;
            particle.vy += 100.0D * delta;
            particle.vx *= Math.max(0.0F, 1.0F - delta * 3.0F);
            particle.life -= delta * 1.7F;
            if (particle.life <= 0.0F || this.motion.entry(particle.card) == null) {
                iterator.remove();
            }
        }
    }

    private void drawParticles() {
        prepareOverlay();
        for (BurstParticle particle : this.particles) {
            Entry<LivingEntity> entry = this.motion.entry(particle.card);
            if (entry == null || entry.presence() <= 0.02F) continue;
            float alpha = Math.max(0.0F, Math.min(1.0F, particle.life)) * entry.presence();
            float size = particle.size * (0.5F + alpha * 0.5F) * this.grid.scale();
            RenderUtil.drawImage(this.cardX(entry) + (float) particle.x * this.grid.scale() - size / 2.0F,
                    this.cardY(entry) + (float) particle.y * this.grid.scale() - size / 2.0F, size, size,
                    Resources.particlePNG, RenderUtil2.applyAlpha(particle.color, alpha * 0.9F));
        }
    }

    private static void prepareOverlay() {
        SimpleJelloRenderer.prepareOverlay();
    }

    private static class BurstParticle {
        Card<LivingEntity> card;
        double x;
        double y;
        double vx;
        double vy;
        float life;
        float size;
        int color;
    }
}
