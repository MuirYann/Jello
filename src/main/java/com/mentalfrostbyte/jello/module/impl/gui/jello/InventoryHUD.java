package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.util.client.render.HudPositions;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.HudWetness;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.optifine.render.GlAlphaState;
import net.optifine.render.GlBlendState;
import net.optifine.render.GlCullState;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.newdawn.slick.opengl.TextureImpl;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;

import java.util.ArrayList;
import java.util.List;

public class InventoryHUD extends Module {
    private static final int COLS = 9;
    private static final int ROWS = 3;
    private static final int CELL = 18;
    private static final int PITCH = 19;
    private static final int PAD = 4;
    private static final int ARMOR_GAP = 4;
    private static final int CARD_WIDTH = COLS * PITCH - 1 + PAD * 2;

    private int panelX;
    private int panelY;
    private float renderScale = 1.0F;
    private int cardHeight;
    private int gridTop;
    private boolean showArmor;
    private boolean showOffhand;
    private boolean showDurability;
    private boolean framePrepared;
    private boolean blurPrepared;
    private boolean dragging;
    private boolean wasMouseDown;
    private float dragOffsetX;
    private float dragOffsetY;

    public InventoryHUD() {
        super(ModuleCategory.GUI, "InventoryHUD", "Blurred inventory card with armor and offhand");
        this.registerSetting(new BooleanSetting("Blur", "Blur the world behind the card", true));
        this.registerSetting(new NumberSetting<Float>("Scale", "Inventory card scale", 1.3F, 0.8F, 2.4F, 0.05F));
        this.registerSetting(new BooleanSetting("Armor", "Show the four armor slots", true));
        this.registerSetting(new BooleanSetting("Offhand", "Show the offhand slot", true));
        this.registerSetting(new BooleanSetting("Durability", "Show a durability bar under damaged items", true));
        this.setAvailableOnClassic(false);
    }

    @Override
    public void onDisable() {
        this.finishDragging();
        this.framePrepared = false;
        this.blurPrepared = false;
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

        // Prepare before BlurEngine's lowest-priority listener, including this frame's drag.
        this.prepareLayout();
        this.framePrepared = true;
        this.blurPrepared = this.getBooleanValueFromSettingName("Blur")
                && Client.getInstance().guiManager.getHqIngameBlur();
        if (this.blurPrepared) {
            BlurEngine.drawBlur(this.panelX, this.panelY, this.scaledWidth(), this.scaledHeight());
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
            // The 3D event can be skipped (for example while rendering a custom hand).
            // Do not sample the previous frame's blur in that case.
            this.prepareLayout();
        }

        try (HudRenderState ignored = new HudRenderState()) {
            prepareOverlay();
            boolean blurred = useBlur && BlurEngine.frameBuff != null
                    && RenderUtil.drawSampledBlur(this.panelX, this.panelY, this.scaledWidth(), this.scaledHeight());
            prepareOverlay();
            RenderSystem.pushMatrix();
            try {
                // The Jello event already uses window coordinates, independently of GUI scale.
                // Keep Z intact and move items inside the overlay projection's near plane.
                RenderSystem.translatef(this.panelX, this.panelY, -300.0F);
                RenderSystem.scalef(this.renderScale, this.renderScale, 1.0F);
                this.drawCard(Minecraft.getInstance().player, blurred);
            } finally {
                RenderSystem.popMatrix();
            }
            this.drawMoveHint();
        }
    }

    private void drawCard(PlayerEntity player, boolean blurred) {
        RenderUtil.drawRect2(0.0F, 0.0F, CARD_WIDTH, this.cardHeight,
                RenderUtil2.applyAlpha(0x14141F, blurred ? 0.52F : 0.93F));
        RenderUtil.drawRect2(0.0F, 0.0F, CARD_WIDTH, 1.0F, 0x17FFFFFF);
        RenderUtil.drawRect2(0.0F, this.cardHeight - 1.0F, CARD_WIDTH, 1.0F, 0x17FFFFFF);
        HudWetness.draw(0.0F, 0.0F, CARD_WIDTH, this.cardHeight, 8.0F, 0x1A9E20, 1.0F);

        List<Slot> slots = new ArrayList<>(COLS * ROWS + 5);
        for (int slot = 0; slot < COLS * ROWS; slot++) {
            slots.add(new Slot(player.inventory.getStackInSlot(9 + slot),
                    PAD + slot % COLS * PITCH, this.gridTop + slot / COLS * PITCH));
        }
        if (this.showArmor) {
            for (int i = 0; i < 4; i++) {
                slots.add(new Slot(player.inventory.armorInventory.get(3 - i), PAD + i * PITCH, PAD));
            }
        }
        if (this.showOffhand) {
            slots.add(new Slot(player.getHeldItemOffhand(), CARD_WIDTH - PAD - CELL, PAD));
        }

        // Paint every cell first, then every model, then every overlay. Model depth/glint
        // must never hide a later slot background or a previously painted item count.
        for (Slot slot : slots) {
            RenderUtil.drawRect2(slot.x, slot.y, CELL, CELL, 0x0DFFFFFF);
        }

        ItemRenderer renderer = Minecraft.getInstance().getItemRenderer();
        float previousZ = renderer.zLevel;
        try {
            renderer.zLevel = 0.0F;
            TextureImpl.unbind();
            GlStateManager.bindTexture(0);
            RenderHelper.setupGui3DDiffuseLighting();
            for (Slot slot : slots) {
                if (!slot.stack.isEmpty()) {
                    RenderSystem.enableTexture();
                    RenderSystem.enableDepthTest();
                    RenderSystem.depthMask(true);
                    RenderSystem.depthFunc(GL11.GL_LEQUAL);
                    RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
                    renderer.renderItemAndEffectIntoGUI(player, slot.stack, slot.x + 1, slot.y + 1);
                }
            }
        } finally {
            renderer.zLevel = previousZ;
            prepareOverlay();
        }
        for (Slot slot : slots) {
            this.drawStackOverlay(slot);
        }
    }

    private void drawStackOverlay(Slot slot) {
        ItemStack stack = slot.stack;
        if (stack.isEmpty()) {
            return;
        }
        boolean damaged = this.showDurability && stack.isDamageable()
                && stack.getMaxDamage() > 0 && stack.getDamage() > 0;
        if (damaged) {
            float ratio = Math.max(0.0F, Math.min(1.0F,
                    (stack.getMaxDamage() - (float) stack.getDamage()) / stack.getMaxDamage()));
            int color = ratio > 0.5F ? 0xFF57D98B : ratio > 0.25F ? 0xFFF2C14E : 0xFFE05A5A;
            RenderUtil.drawRect2(slot.x + 1.0F, slot.y + CELL - 3.0F, 16.0F, 2.0F, 0x73000000);
            if (ratio > 0.0F) {
                RenderUtil.drawRect2(slot.x + 1.0F, slot.y + CELL - 3.0F, 16.0F * ratio, 2.0F, color);
            }
        }
        if (stack.getCount() > 1) {
            String count = Integer.toString(stack.getCount());
            float x = slot.x + CELL - 1.0F - SigmaFont.width(count, 9);
            float bottom = slot.y + CELL - (damaged ? 4.0F : 1.0F);
            prepareOverlay();
            SigmaFont.drawBottomAligned(count, x + 0.5F, bottom + 0.5F, 9, 0xCC000000);
            SigmaFont.drawBottomAligned(count, x, bottom, 9, 0xFFFFFFFF);
        }
    }

    private static void prepareOverlay() {
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableLighting();
        RenderSystem.disableColorMaterial();
        RenderSystem.disableRescaleNormal();
        RenderSystem.disableCull();
        // Cells and borders use alpha below the vanilla 0.1 alpha-test threshold.
        RenderSystem.disableAlphaTest();
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        RenderSystem.enableBlend();
        GL11.glEnable(GL11.GL_BLEND);
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableTexture();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private boolean shouldRender() {
        Minecraft client = Minecraft.getInstance();
        return this.isEnabled() && client.player != null && client.world != null
                && !client.gameSettings.hideGUI && GuiManager.getHudWidth() > 0
                && GuiManager.getHudHeight() > 0;
    }

    private void prepareLayout() {
        Minecraft client = Minecraft.getInstance();
        this.showArmor = this.getBooleanValueFromSettingName("Armor");
        this.showOffhand = this.getBooleanValueFromSettingName("Offhand");
        this.showDurability = this.getBooleanValueFromSettingName("Durability");
        this.gridTop = PAD + (this.showArmor || this.showOffhand ? CELL + ARMOR_GAP : 0);
        this.cardHeight = this.gridTop + ROWS * PITCH - 1 + PAD;
        float scale = this.getNumberValueBySettingName("Scale");
        this.renderScale = Float.isFinite(scale) ? Math.max(0.8F, Math.min(2.4F, scale)) : 1.3F;
        this.renderScale = Math.min(this.renderScale, Math.min(
                GuiManager.getHudWidth() / (float) CARD_WIDTH,
                GuiManager.getHudHeight() / (float) this.cardHeight));
        float[] saved = HudPositions.get("InventoryHUD", 40.0F, 120.0F);
        this.panelX = clampPosition(saved[0], GuiManager.getHudWidth() - this.scaledWidth());
        this.panelY = clampPosition(saved[1], GuiManager.getHudHeight() - this.scaledHeight());
        this.updateDragging(client);
    }

    private static int clampPosition(float position, int maximum) {
        return Math.max(0, Math.min(Float.isFinite(position) ? Math.round(position) : 0, Math.max(0, maximum)));
    }

    private int scaledWidth() {
        return (int) Math.ceil(CARD_WIDTH * this.renderScale);
    }

    private int scaledHeight() {
        return (int) Math.ceil(this.cardHeight * this.renderScale);
    }

    private void drawMoveHint() {
        if (Minecraft.getInstance().currentScreen instanceof ChatScreen) {
            prepareOverlay();
            SigmaFont.draw("Drag InventoryHUD", this.panelX, this.panelY + this.scaledHeight() + 3.0F,
                    9, 0x73FFFFFF);
        }
    }

    private void updateDragging(Minecraft client) {
        if (!(client.currentScreen instanceof ChatScreen)) {
            this.finishDragging();
            return;
        }
        double mouseX = GuiManager.getHudMouseX();
        double mouseY = GuiManager.getHudMouseY();
        boolean down = GLFW.glfwGetMouseButton(client.getMainWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT)
                == GLFW.GLFW_PRESS;
        if (down && !this.wasMouseDown && mouseX >= this.panelX && mouseX < this.panelX + this.scaledWidth()
                && mouseY >= this.panelY && mouseY < this.panelY + this.scaledHeight()) {
            this.dragging = true;
            this.dragOffsetX = (float) mouseX - this.panelX;
            this.dragOffsetY = (float) mouseY - this.panelY;
        }
        if (this.dragging && down) {
            this.panelX = clampPosition((float) mouseX - this.dragOffsetX,
                    GuiManager.getHudWidth() - this.scaledWidth());
            this.panelY = clampPosition((float) mouseY - this.dragOffsetY,
                    GuiManager.getHudHeight() - this.scaledHeight());
            HudPositions.set("InventoryHUD", this.panelX, this.panelY);
        }
        if (!down) {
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

    private record Slot(ItemStack stack, int x, int y) {
    }

    /** Restore both GL and Minecraft's state cache before the next HUD listener. */
    private static final class HudRenderState implements AutoCloseable {
        private final GlAlphaState alpha = new GlAlphaState(GL11.glIsEnabled(GL11.GL_ALPHA_TEST),
                GL11.glGetInteger(GL11.GL_ALPHA_TEST_FUNC), GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF));
        private final GlBlendState blend = new GlBlendState(GL11.glIsEnabled(GL11.GL_BLEND),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA));
        private final GlCullState cull = new GlCullState(GL11.glIsEnabled(GL11.GL_CULL_FACE),
                GL11.glGetInteger(GL11.GL_CULL_FACE_MODE));
        private final boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        private final boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        private final int depthFunction = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        private final boolean lighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
        private final boolean colorMaterial = GL11.glIsEnabled(GL11.GL_COLOR_MATERIAL);
        private final boolean rescaleNormal = GL11.glIsEnabled(GL12.GL_RESCALE_NORMAL);
        private final int shade = GL11.glGetInteger(GL11.GL_SHADE_MODEL);
        private final int matrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        private final int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        private final int[] textures = new int[3];
        private final boolean[] textured = new boolean[3];
        private final float[] color = new float[4];
        private final int[] viewport = new int[4];
        private final int[] scissor = new int[4];
        private final boolean scissorEnabled = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);

        private HudRenderState() {
            GL11.glGetFloatv(GL11.GL_CURRENT_COLOR, this.color);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, this.viewport);
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, this.scissor);
            // Force the actual active unit to agree with Minecraft's cached unit.
            RenderSystem.activeTexture(this.activeTexture == GL13.GL_TEXTURE0 ? GL13.GL_TEXTURE1 : GL13.GL_TEXTURE0);
            for (int i = 0; i < this.textures.length; i++) {
                RenderSystem.activeTexture(GL13.GL_TEXTURE0 + i);
                this.textures[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                this.textured[i] = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
            }
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPushMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPushMatrix();
        }

        @Override
        public void close() {
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glMatrixMode(this.matrixMode);
            GlStateManager.setAlphaState(this.alpha);
            GlStateManager.setBlendState(this.blend);
            GlStateManager.setCullState(this.cull);
            if (this.depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(this.depthMask);
            RenderSystem.depthFunc(this.depthFunction);
            if (this.lighting) RenderSystem.enableLighting(); else RenderSystem.disableLighting();
            if (this.colorMaterial) RenderSystem.enableColorMaterial(); else RenderSystem.disableColorMaterial();
            if (this.rescaleNormal) RenderSystem.enableRescaleNormal(); else RenderSystem.disableRescaleNormal();
            RenderSystem.shadeModel(this.shade);
            RenderSystem.viewport(this.viewport[0], this.viewport[1], this.viewport[2], this.viewport[3]);
            if (this.scissorEnabled) {
                RenderSystem.enableScissor(this.scissor[0], this.scissor[1], this.scissor[2], this.scissor[3]);
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
            } else {
                RenderSystem.disableScissor();
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
            }
            GL11.glScissor(this.scissor[0], this.scissor[1], this.scissor[2], this.scissor[3]);
            for (int i = 0; i < this.textures.length; i++) {
                RenderSystem.activeTexture(GL13.GL_TEXTURE0 + i);
                if (this.textured[i]) RenderSystem.enableTexture(); else RenderSystem.disableTexture();
                GlStateManager.bindTexture(this.textures[i]);
                // SigmaFont/Slick also binds textures directly, outside Minecraft's cache.
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, this.textures[i]);
            }
            RenderSystem.activeTexture(this.activeTexture);
            TextureImpl.unbind();
            RenderSystem.clearCurrentColor();
            RenderSystem.color4f(this.color[0], this.color[1], this.color[2], this.color[3]);
        }
    }
}
