package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.render.HudPositions;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

public class InventoryHUD extends Module {

    private static final int COLS = 9;
    private static final int ROWS = 3;
    private static final int CELL = 18;
    private static final int PITCH = 19;
    private static final int PAD = 4;
    private static final int ARMOR_GAP = 4;

    private static final int COLOR_BG = 0xF214141F;
    private static final int COLOR_CELL = 0xFFFFFFFF;
    private static final int COLOR_ACCENT = 0xFF3FA9C6;

    private float presence;
    private long lastFrame;
    private int panelX;
    private int panelY;
    private float renderScale = 1.0F;
    private int cardWidth = 178;
    private int cardHeight = 83;

    private boolean dragging;
    private boolean wasMouseDown;
    private float dragOffsetX;
    private float dragOffsetY;

    public InventoryHUD() {
        super(ModuleCategory.GUI, "InventoryHUD", "Blurred inventory card with armor and offhand");
        this.registerSetting(new BooleanSetting("Blur", "Blur the world behind the card", true));
        this.registerSetting(new NumberSetting<Float>("Scale", "Inventory card scale", 1.0F, 0.7F, 1.6F, 0.05F));
        this.registerSetting(new BooleanSetting("Armor", "Show the four armor slots", true));
        this.registerSetting(new BooleanSetting("Offhand", "Show the offhand slot", true));
        this.registerSetting(new BooleanSetting("Durability", "Show a durability bar under damaged items", true));
        this.setAvailableOnClassic(false);
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (!this.shouldRender()) {
            return;
        }
        this.layout();
        if (!this.getBooleanValueFromSettingName("Blur") || this.presence <= 0.02F) {
            return;
        }
        BlurEngine.drawBlur(this.panelX, this.panelY, this.scaledWidth(), this.scaledHeight());
    }

    @EventTarget
    public void onRender2D(EventRender2DOffset event) {
        if (!this.shouldRender()) {
            return;
        }

        this.updateState();
        this.layout();
        if (this.presence < 0.02F) {
            return;
        }

        boolean blur = this.getBooleanValueFromSettingName("Blur") && BlurEngine.frameBuff != null;
        if (blur) {
            RenderUtil.drawSampledBlur(this.panelX, this.panelY, this.scaledWidth(), this.scaledHeight());
        }

        GL11.glPushMatrix();
        GL11.glTranslatef((float) this.panelX, (float) this.panelY, 0.0F);
        GL11.glScalef(this.renderScale, this.renderScale, 1.0F);
        this.drawCard(blur);
        GL11.glPopMatrix();

        this.drawMoveHint();
    }

    private void drawCard(boolean blur) {
        float alpha = this.presence;
        PlayerEntity player = Minecraft.getInstance().player;

        RenderUtil.drawRect2(0.0F, 0.0F, (float) this.cardWidth, (float) this.cardHeight,
                RenderUtil2.applyAlpha(COLOR_BG, alpha * (blur ? 0.52F : 0.93F)));
        RenderUtil.drawRect2(0.0F, 0.0F, (float) this.cardWidth, 1.0F,
                RenderUtil2.applyAlpha(0xFFFFFF, alpha * 0.09F));
        RenderUtil.drawRect2(0.0F, (float) (this.cardHeight - 1), (float) this.cardWidth, 1.0F,
                RenderUtil2.applyAlpha(0xFFFFFF, alpha * 0.09F));
        RenderUtil.drawRect2((float) PAD, 0.0F, (float) (this.cardWidth - PAD * 2), 1.0F,
                RenderUtil2.applyAlpha(COLOR_ACCENT, alpha * 0.75F));

        int gridTop = PAD + (this.getBooleanValueFromSettingName("Armor") ? PITCH : 0);
        int gridLeft = PAD;

        for (int slot = 0; slot < COLS * ROWS; slot++) {
            int column = slot % COLS;
            int row = slot / COLS;
            int x = gridLeft + column * PITCH;
            int y = gridTop + row * PITCH;
            RenderUtil.drawRect2((float) x, (float) y, (float) CELL, (float) CELL,
                    RenderUtil2.applyAlpha(COLOR_CELL, alpha * 0.05F));
            this.drawStack(player.inventory.getStackInSlot(9 + slot), x, y, alpha);
        }

        if (this.getBooleanValueFromSettingName("Armor")) {
            int row = PAD;
            for (int i = 0; i < 4; i++) {
                int x = gridLeft + i * PITCH;
                RenderUtil.drawRect2((float) x, (float) row, (float) CELL, (float) CELL,
                        RenderUtil2.applyAlpha(COLOR_CELL, alpha * 0.05F));
                this.drawStack(player.inventory.armorInventory.get(3 - i), x, row, alpha);
            }

            if (this.getBooleanValueFromSettingName("Offhand")) {
                int x = gridLeft + COLS * PITCH - 1 - CELL;
                RenderUtil.drawRect2((float) x, (float) row, (float) CELL, (float) CELL,
                        RenderUtil2.applyAlpha(COLOR_CELL, alpha * 0.05F));
                this.drawStack(player.inventory.offHandInventory.get(0), x, row, alpha);
                RenderUtil.drawRect2((float) x, (float) row, 1.0F, (float) CELL,
                        RenderUtil2.applyAlpha(COLOR_ACCENT, alpha * 0.55F));
            }
        }
    }

    private void drawStack(ItemStack stack, int x, int y, float alpha) {
        if (stack == null || stack.isEmpty()) {
            return;
        }

        RenderUtil.renderItem(stack, x + 1, y + 1, 16, 16);

        if (stack.getCount() > 1) {
            String count = Integer.toString(stack.getCount());
            float textWidth = (float) SigmaFont.width(count, 9);
            SigmaFont.draw(count, (float) x + CELL - 2.0F - textWidth, (float) y + CELL - 9.0F, 9,
                    RenderUtil2.applyAlpha(0xFFFFFFFF, alpha));
        }

        if (this.getBooleanValueFromSettingName("Durability") && stack.isDamageable() && stack.getDamage() > 0) {
            float ratio = Math.max(0.0F, Math.min(1.0F,
                    (float) (stack.getMaxDamage() - stack.getDamage()) / (float) Math.max(1, stack.getMaxDamage())));
            int color = ratio > 0.5F ? 0xFF57D98B : ratio > 0.25F ? 0xFFF2C14E : 0xFFE05A5A;
            RenderUtil.drawRect2((float) x + 1.0F, (float) y + CELL - 3.0F, 16.0F, 2.0F,
                    RenderUtil2.applyAlpha(0x000000, alpha * 0.30F));
            RenderUtil.drawRect2((float) x + 1.0F, (float) y + CELL - 3.0F, 16.0F * ratio, 2.0F,
                    RenderUtil2.applyAlpha(color, alpha));
        }
    }

    private void drawCrispString(String text, float x, float y, float alpha) {
        SigmaFont.draw(text, x, y, 9, RenderUtil2.applyAlpha(0xFFFFFFFF, alpha));
    }

    private boolean shouldRender() {
        Minecraft mc = Minecraft.getInstance();
        return this.isEnabled() && mc.player != null && mc.world != null && !mc.gameSettings.hideGUI;
    }

    private void updateState() {
        long now = System.currentTimeMillis();
        float delta = this.lastFrame == 0L ? 0.016F : Math.min(0.1F, (now - this.lastFrame) / 1000.0F);
        this.lastFrame = now;

        this.presence += (1.0F - this.presence) * Math.min(1.0F, delta * 9.0F);
        this.updateDragging(Minecraft.getInstance());
    }

    private void layout() {
        float[] saved = HudPositions.get("InventoryHUD", 40.0F, 120.0F);
        this.panelX = (int) saved[0];
        this.panelY = (int) saved[1];
        this.renderScale = Math.max(0.7F, Math.min(1.6F, this.getNumberValueBySettingName("Scale")));

        this.cardWidth = COLS * PITCH - 1 + PAD * 2;
        boolean armor = this.getBooleanValueFromSettingName("Armor");
        int consultRow = armor ? PITCH : 0;
        this.cardHeight = PAD + consultRow + ROWS * PITCH - 1 + PAD;
    }

    private int scaledWidth() {
        return Math.round((float) this.cardWidth * this.renderScale);
    }

    private int scaledHeight() {
        return Math.round((float) this.cardHeight * this.renderScale);
    }

    private void drawMoveHint() {
        if (!(Minecraft.getInstance().currentScreen instanceof ChatScreen)) {
            return;
        }
        this.drawCrispString("Drag InventoryHUD", (float) this.panelX,
                (float) (this.panelY + this.scaledHeight() + 3), 0.45F);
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
            HudPositions.set("InventoryHUD", x, y);
        }

        if (this.dragging && !down) {
            HudPositions.save();
            this.dragging = false;
        }

        this.wasMouseDown = down;
    }
}
