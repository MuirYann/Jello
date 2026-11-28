package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DCustom;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import net.minecraft.client.MainWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.world.GameType;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

   
                                                                                           
                                                                                          
                                                                                        
                                                                                             
                                   
   
public class HotbarHUD extends Module {
    private static final int PANEL_W = 182;
    private static final int PANEL_H = 40;
    private static final int SLOT = 19;
    private static final int SLOT_STEP = 19;
    private static final int PAD = 4;
    private static final int STATS_H = 13;

    private static final int COLOR_TEXT = 0xFF17191D;
    private static final int COLOR_MUTED = 0xFF626A74;
    private static final int COLOR_HEALTH = 0xFFD84A4A;
    private static final int COLOR_ABSORPTION = 0xFFE0A030;
    private static final int METRIC_FONT_SIZE = 10;
    private static final int ITEM_NAME_FONT_SIZE = 11;

    private static HotbarHUD instance;

    private int panelX;
    private int panelY;
    private int uiScale = 1;
    private boolean hasLayout;

    private float smoothHealth = -1.0F;
    private long lastFrameTime;

    public HotbarHUD() {
        super(ModuleCategory.GUI, "Hotbar", "Flat modern hotbar with a clean health and experience strip");
        this.registerSetting(new BooleanSetting("Blur", "Use the real blurred world behind the hotbar", true));
        this.registerSetting(new BooleanSetting("Values", "Show compact numeric values", true));
        this.registerSetting(new NumberSetting<Float>("Opacity", "Hotbar background opacity", 0.68F, 0.15F, 1.0F, 0.01F));
        this.setAvailableOnClassic(false);
        this.enabled = true;
        instance = this;
    }

    public static boolean shouldReplaceVanilla() {
        HotbarHUD module = instance;
        if (module == null || !module.isEnabled()) {
            return false;
        }

        Minecraft mc = Minecraft.getInstance();
        return mc.player != null
                && mc.world != null
                && !mc.gameSettings.hideGUI
                && mc.playerController != null
                && mc.playerController.getCurrentGameType() != GameType.SPECTATOR;
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (!this.shouldRender()) {
            return;
        }

        this.layout();
        if (!this.hasLayout || !this.getBooleanValueFromSettingName("Blur")) {
            return;
        }

        if (!Client.getInstance().guiManager.getHqIngameBlur()) {
            Client.getInstance().guiManager.setHqIngameBlur(true);
        }
                                                                                         
                                                                                            
                                                                                   
        BlurEngine.drawBlur(this.panelX, this.panelY, PANEL_W * this.uiScale, PANEL_H * this.uiScale);
    }

    @EventTarget
    public void onRender2DCustom(EventRender2DCustom event) {
        if (!this.shouldRender()) {
            return;
        }

        this.layout();
        if (!this.hasLayout) {
            return;
        }

        if (this.getBooleanValueFromSettingName("Blur") && BlurEngine.frameBuff != null) {
            RenderUtil.drawSampledBlur(this.panelX, this.panelY,
                    PANEL_W * this.uiScale, PANEL_H * this.uiScale);
        }

        this.updateHealthAnimation();

                                                                                                
                                                                                               
                                                                               
        GL11.glPushMatrix();
        GL11.glTranslatef((float) this.panelX, (float) this.panelY, 0.0F);
        GL11.glScalef((float) this.uiScale, (float) this.uiScale, 1.0F);
        this.drawPanel();
        this.drawStats();
        this.drawBars();
        this.drawHotbar();
        this.drawSelectedItemName();
        GL11.glPopMatrix();
    }

    private boolean shouldRender() {
        Minecraft mc = Minecraft.getInstance();
        return this.isEnabled()
                && mc.player != null
                && mc.world != null
                && !mc.gameSettings.hideGUI
                && mc.playerController != null
                && mc.playerController.getCurrentGameType() != GameType.SPECTATOR;
    }

    private void layout() {
        MainWindow window = Minecraft.getInstance().getMainWindow();
        this.uiScale = Math.max(1, (int) Math.round(window.getGuiScaleFactor()));
        int scaledW = PANEL_W * this.uiScale;
        int scaledH = PANEL_H * this.uiScale;
        this.panelX = Math.max(0, (window.getWidth() - scaledW) / 2);
        this.panelY = Math.max(4, window.getHeight() - scaledH - 5 * this.uiScale);
        this.hasLayout = true;
    }

    private void updateHealthAnimation() {
        PlayerEntity player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        long now = System.currentTimeMillis();
        float delta = this.lastFrameTime == 0L ? 0.016F
                : Math.min(0.1F, (now - this.lastFrameTime) / 1000.0F);
        this.lastFrameTime = now;

        float target = player.getHealth() + player.getAbsorptionAmount();
        if (this.smoothHealth < 0.0F) {
            this.smoothHealth = target;
        } else {
            this.smoothHealth += (target - this.smoothHealth) * Math.min(1.0F, delta * 12.0F);
        }
    }

    private void drawPanel() {
        float opacity = this.getNumberValueBySettingName("Opacity");
        if (opacity < 0.0F) {
            opacity = 0.68F;
        }
        int alpha = Math.max(0, Math.min(255, Math.round(opacity * 255.0F))) << 24;
        RenderUtil.drawRect2(0.0F, 0.0F, (float) PANEL_W, (float) PANEL_H, alpha | 0xF4F5F7);
        RenderUtil.drawRect2(0.0F, 0.0F, (float) PANEL_W, 1.0F, 0x18000000);
        RenderUtil.drawRect2(0.0F, (float) (PANEL_H - 1), (float) PANEL_W, 1.0F, 0x0F000000);
    }

       
                                                                                             
                                                                                              
                                             
       
    private void drawStats() {
        PlayerEntity player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        int x = 4;
        int y = 0;
        int column = (PANEL_W - 8) / 4;

        float health = Math.min(player.getHealth(), Math.max(1.0F, player.getMaxHealth()));
        this.drawMetric(x, y, column, "HP", Integer.toString((int) Math.ceil(health)),
                player.getHealth() <= 6.0F ? COLOR_HEALTH : COLOR_TEXT);

        this.drawMetric(x + column, y, column, "ARM", Integer.toString(player.getTotalArmorValue()), COLOR_TEXT);
        this.drawMetric(x + column * 2, y, column, "FOOD",
                Integer.toString(player.getFoodStats().getFoodLevel()), COLOR_TEXT);

        int air = player.getAir();
        int maxAir = Math.max(1, player.getMaxAir());
        if (air < maxAir) {
            this.drawMetric(x + column * 3, y, column, "AIR",
                    Integer.toString(Math.round((float) air / (float) maxAir * 100.0F)), COLOR_TEXT);
        } else {
            this.drawMetric(x + column * 3, y, column, "LV",
                    Integer.toString(player.experienceLevel), COLOR_TEXT);
        }
    }

    private void drawMetric(int x, int y, int width, String label, String value, int valueColor) {
        this.drawCrispString(label, (float) x, (float) y, METRIC_FONT_SIZE, COLOR_MUTED);
        if (this.getBooleanValueFromSettingName("Values")) {
            float valueWidth = this.measureCrisp(value, METRIC_FONT_SIZE);
            this.drawCrispString(value, (float) (x + width - 4) - valueWidth,
                    (float) y, METRIC_FONT_SIZE, valueColor);
        }
    }

       
                                                                                        
                                                                                           
                                                                                 
       
    private void drawCrispString(String text, float x, float y, int logicalSize, int color) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int pixelSize = Math.max(1, Math.round((float) logicalSize * this.uiScale));
        GL11.glPushMatrix();
        GL11.glTranslatef(x, y, 0.0F);
        GL11.glScalef(1.0F / this.uiScale, 1.0F / this.uiScale, 1.0F);
        SigmaFont.draw(text, 0.0F, 0.0F, pixelSize, color);
        GL11.glPopMatrix();
    }

    private float measureCrisp(String text, int logicalSize) {
        int pixelSize = Math.max(1, Math.round((float) logicalSize * this.uiScale));
        return (float) SigmaFont.width(text, pixelSize) / (float) this.uiScale;
    }

    private void drawBars() {
        PlayerEntity player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        float maxHealth = Math.max(1.0F, player.getMaxHealth());
        float absorption = Math.max(0.0F, player.getAbsorptionAmount());
        float totalMax = maxHealth + absorption;
        float health = Math.min(this.smoothHealth < 0.0F ? player.getHealth() : this.smoothHealth, maxHealth);

        int barX = 4;
        int barW = PANEL_W - 8;
        int healthY = STATS_H + 1;
        RenderUtil.drawRect2((float) barX, (float) healthY, (float) barW, 3.0F, 0x33000000);
        int healthFill = Math.round((float) barW * clamp01(health / totalMax));
        int absorptionFill = Math.round((float) barW * clamp01(absorption / totalMax));
        if (healthFill > 0) {
            RenderUtil.drawRect2((float) barX, (float) healthY, (float) healthFill, 3.0F, COLOR_HEALTH);
        }
        if (absorptionFill > 0) {
            RenderUtil.drawRect2((float) (barX + healthFill), (float) healthY, (float) absorptionFill, 3.0F,
                    COLOR_ABSORPTION);
        }

        int xpY = STATS_H + 5;
        RenderUtil.drawRect2((float) barX, (float) xpY, (float) barW, 1.0F, 0x22000000);
        int xpFill = Math.round((float) barW * clamp01(player.experience));
        if (xpFill > 0) {
            RenderUtil.drawRect2((float) barX, (float) xpY, (float) xpFill, 1.0F, 0xE6FFFFFF);
        }
    }

    private void drawHotbar() {
        Minecraft mc = Minecraft.getInstance();
        PlayerEntity player = mc.player;
        if (player == null) {
            return;
        }

        int slotY = STATS_H + 7;
        int slotX = PAD;
        int selected = player.inventory.currentItem;
        ItemRenderer itemRenderer = mc.getItemRenderer();

        for (int i = 0; i < 9; i++) {
            int x = slotX + i * SLOT_STEP;
            this.drawSlot(x, slotY, i == selected);

            ItemStack stack = player.inventory.getStackInSlot(i);
            if (!stack.isEmpty()) {
                RenderUtil.renderItem(stack, x + 2, slotY + 2, 16, 16);
                itemRenderer.renderItemOverlayIntoGUI(mc.fontRenderer, stack, x + 2, slotY + 2, null);
            }
        }

        ItemStack offhand = player.inventory.offHandInventory.get(0);
        if (!offhand.isEmpty()) {
            int offhandX = -SLOT - 4;
            RenderUtil.drawRect2((float) offhandX, (float) slotY, (float) SLOT, (float) SLOT, 0x8CF4F5F7);
            this.drawSlotBorder(offhandX, slotY, 0x18000000);
            RenderUtil.renderItem(offhand, offhandX + 2, slotY + 2, 16, 16);
            itemRenderer.renderItemOverlayIntoGUI(mc.fontRenderer, offhand, offhandX + 2, slotY + 2, null);
        }
    }

    private void drawSlot(int x, int y, boolean selected) {
        if (selected) {
                                                                            
            RenderUtil.drawRect2((float) x, (float) y, (float) SLOT, (float) SLOT, 0x1A000000);
        } else {
            RenderUtil.drawRect2((float) x, (float) (y + SLOT - 1), (float) SLOT, 1.0F, 0x0F000000);
        }
    }

    private void drawSlotBorder(int x, int y, int color) {
        RenderUtil.drawRect2((float) x, (float) y, (float) SLOT, 1.0F, color);
        RenderUtil.drawRect2((float) x, (float) (y + SLOT - 1), (float) SLOT, 1.0F, color);
        RenderUtil.drawRect2((float) x, (float) y, 1.0F, (float) SLOT, color);
        RenderUtil.drawRect2((float) (x + SLOT - 1), (float) y, 1.0F, (float) SLOT, color);
    }

    private void drawSelectedItemName() {
        Minecraft mc = Minecraft.getInstance();
        PlayerEntity player = mc.player;
        if (player == null || !mc.gameSettings.heldItemTooltips) {
            return;
        }

        ItemStack stack = player.inventory.getCurrentItem();
        if (stack.isEmpty()) {
            return;
        }

        String name = stack.getDisplayName().getString();
        float maxWidth = (float) (PANEL_W - 12);
        while (this.measureCrisp(name, ITEM_NAME_FONT_SIZE) > maxWidth && name.length() > 1) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.length() < stack.getDisplayName().getString().length()) {
            name = name.substring(0, Math.max(0, name.length() - 1)) + "…";
        }

        float width = this.measureCrisp(name, ITEM_NAME_FONT_SIZE);
        float x = (float) (PANEL_W - width) / 2.0F;
        float y = -11.0F;
        this.drawCrispString(name, x, y, ITEM_NAME_FONT_SIZE, COLOR_TEXT);
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
