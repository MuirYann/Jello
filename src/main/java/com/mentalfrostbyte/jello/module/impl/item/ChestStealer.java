package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.mentalfrostbyte.jello.util.game.player.combat.RotationUtil;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import com.mentalfrostbyte.jello.util.system.math.counter.TimerUtil;
import net.minecraft.client.gui.screen.inventory.ChestScreen;
import net.minecraft.inventory.container.ChestContainer;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.inventory.container.Container;
import net.minecraft.inventory.container.Slot;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.*;
import net.minecraft.network.play.client.CAnimateHandPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.tileentity.ChestTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.*;

   
                                                               
  
                                       
       
                                                                                
                                                                                                  
                                                                                                    
                                                                                      
                                                                                               
                                                                                                
                                                                                            
                                                                                                 
                                                                                    
                                                                                                  
                      
        
   
public class ChestStealer extends Module {
    private static final Set<Item> JUNK_ITEMS = new HashSet<>(Arrays.asList(
            Items.COMPASS, Items.FEATHER, Items.FLINT, Items.EGG, Items.STRING, Items.STICK,
            Items.TNT, Items.BUCKET, Items.LAVA_BUCKET, Items.WATER_BUCKET, Items.SNOW,
            Items.ENCHANTED_BOOK, Items.EXPERIENCE_BOTTLE, Items.SHEARS, Items.ANVIL,
            Items.TORCH, Items.BEETROOT_SEEDS, Items.MELON_SEEDS, Items.PUMPKIN_SEEDS,
            Items.WHEAT_SEEDS, Items.LEATHER, Items.GLASS_BOTTLE, Items.PISTON,
            Items.SNOWBALL, Items.FISHING_ROD
    ));

    private static final double FITTS_A = 0.05D;
    private static final double FITTS_B = 0.08D;
    private static final double FITTS_W = 32.0D;

    private final Map<BlockPos, Long> lootedChests = new HashMap<>();
       
                                                                                              
                                                                                    
       
    public boolean field23621;
    private final TimerUtil clickTimer = new TimerUtil();
    private final TimerUtil openTimer = new TimerUtil();
    private final TimerUtil scanTimer = new TimerUtil();
    private final TimerUtil firstItemTimer = new TimerUtil();
    private final Random random = new Random();

    private ChestTileEntity targetChest;
    private boolean wandering;
    private double lastClickX = -1.0D;
    private double lastClickY = -1.0D;
    private double lastDelay;
    private int clickCount;

    private static final int UI_WIDTH = 230;
    private static final int UI_HEADER = 30;
    private static final int UI_ROW = 20;
    private int uiX;
    private int uiY;
    private int uiHeight;
    private float uiScale = 1.0F;
    private boolean uiVisible;

       
                                                                                                
                                                                                           
       
    public static boolean shouldSilenceChestScreen() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (!(mc.currentScreen instanceof ChestScreen)) {
            return false;
        }

        Module module = Client.getInstance().moduleManager.getModuleByClass(ChestStealer.class);
        return module instanceof ChestStealer
                && module.isEnabled()
                && (((ChestStealer) module).getBooleanValueFromSettingName("Full Silent")
                || ((ChestStealer) module).getBooleanValueFromSettingName("AntiGUI"));
    }

    public ChestStealer() {
        super(ModuleCategory.ITEM, "ChestStealer", "Steals items from chests");

        ModeSetting modeSetting = new ModeSetting("Mode", "Stealer mode", 0, "Normal", "Smart");
        this.registerSetting(modeSetting);
        this.registerSetting(new BooleanSetting("Aura", "Automatically open chests near you.", false));
        this.registerSetting(new BooleanSetting("Ignore Junk", "Ignores useless items.", true));
        this.registerSetting(new BooleanSetting("Close", "Automatically closes the chest when done", true));
        this.registerSetting(new BooleanSetting("HUD", "Show the Jello chest panel above the open chest", true));
        this.registerSetting(new BooleanSetting("Full Silent", "Hide the chest page but keep looting and auto-closing normally", false));
        this.registerSetting(new BooleanSetting("AntiGUI", "Keep the chest container open but leave the GUI locally, so looting does not lock the camera", false));
        this.registerSetting(new BooleanSetting("Sort", "Take weapons/armour before blocks", true));

        NumberSetting<Float> delaySetting = new NumberSetting<Float>(
                "Delay", "Click delay (0 = burst)", 0.2F, 0.0F, 1.0F, 0.01F
        ) {
            @Override
            public boolean isHidden() {
                return modeSetting.getCurrentValue().equals("Smart");
            }
        };
        NumberSetting<Integer> maxClicksSetting = new NumberSetting<Integer>(
                "Max Clicks", "Slots taken per tick when Delay = 0", 4, 1, 12, 1
        );
        NumberSetting<Float> firstItemSetting = new NumberSetting<Float>(
                "First Item", "Tick delay before grabbing the first item", 0.2F, 0.0F, 1.0F, 0.01F
        ) {
            @Override
            public boolean isHidden() {
                return modeSetting.getCurrentValue().equals("Smart");
            }
        };
        NumberSetting<Float> rangeSetting = new NumberSetting<Float>(
                "Range", "Aura reach", 5.0F, 2.0F, 8.0F, 0.1F
        );
        NumberSetting<Float> closeDelaySetting = new NumberSetting<Float>(
                "Close Delay", "Seconds to wait after the last click before closing", 0.15F, 0.0F, 1.0F, 0.05F
        );

        this.registerSetting(delaySetting);
        this.registerSetting(maxClicksSetting);
        this.registerSetting(firstItemSetting);
        this.registerSetting(rangeSetting);
        this.registerSetting(closeDelaySetting);

        modeSetting.addObserver(setting -> {
            delaySetting.notifyObservers();
            firstItemSetting.notifyObservers();
        });
    }

    @Override
    public void onEnable() {
        this.targetChest = null;
        this.wandering = false;
        this.clickCount = 0;
        this.lastDelay = 0.0D;
        this.lastClickX = -1.0D;
        this.lastClickY = -1.0D;
        this.lootedChests.clear();
        this.clickTimer.start();
        this.scanTimer.start();
        this.firstItemTimer.stop();
        this.firstItemTimer.reset();
    }

    @EventTarget
    public void onWorldLoad(EventLoadWorld event) {
        this.lootedChests.clear();
        this.targetChest = null;
        this.wandering = false;
    }

       
                                                             
       
    @EventTarget
    public void onMotion(EventMotion event) {
        if (!this.isEnabled() || !event.isPre()) {
            return;
        }

        if (!this.getBooleanValueFromSettingName("Aura")) {
            return;
        }

        if (mc.player == null || mc.world == null) {
            return;
        }

        if (!this.scanTimer.isEnabled()) {
            this.scanTimer.start();
        }

        if (this.scanTimer.getElapsedTime() > 250L) {
            this.scanTimer.reset();
            this.pruneLootedChests();
        }

        if (this.wandering && this.openTimer.getElapsedTime() > 3000L) {
            this.wandering = false;
            this.openTimer.reset();
        }

                                                                                           
                                                                                           
        if (mc.currentScreen != null || mc.player.openContainer instanceof ChestContainer) {
            return;
        }

        float range = this.getNumberValueBySettingName("Range");
        double best = Double.MAX_VALUE;

        if (this.targetChest != null) {
            if (this.isStillValidTarget(this.targetChest, range)) {
                best = mc.player.getDistanceSq(
                        this.targetChest.getPos().getX() + 0.5D,
                        this.targetChest.getPos().getY() + 0.5D,
                        this.targetChest.getPos().getZ() + 0.5D
                );
            } else {
                this.targetChest = null;
            }
        }

        for (TileEntity tileEntity : this.getChestsInRange(range)) {
            ChestTileEntity chest = (ChestTileEntity) tileEntity;
            double distance = mc.player.getDistanceSq(
                    chest.getPos().getX() + 0.5D,
                    chest.getPos().getY() + 0.5D,
                    chest.getPos().getZ() + 0.5D
            );

            if (distance < best && !this.isLooted(chest.getPos())) {
                best = distance;
                this.targetChest = chest;
            }
        }

        if (this.targetChest == null) {
            return;
        }

        BlockRayTraceResult trace = (BlockRayTraceResult) BlockUtil.method34570(this.targetChest.getPos());
        if (trace == null || !trace.getPos().equals(this.targetChest.getPos())) {
            return;
        }

        float[] rotations = RotationUtil.rotationToPos(
                this.targetChest.getPos().getX() + 0.5D,
                this.targetChest.getPos().getZ() + 0.5D,
                this.targetChest.getPos().getY() + 0.35D
        );
        event.setYaw(rotations[0]);
        event.setPitch(rotations[1]);

        if (!this.openTimer.isEnabled()) {
            this.openTimer.start();
        }

        if (this.openTimer.getElapsedTime() > 600L) {
            this.wandering = true;
            this.openTimer.reset();
            mc.getConnection().sendPacket(new CPlayerTryUseItemOnBlockPacket(Hand.MAIN_HAND, trace));
            mc.getConnection().sendPacket(new CAnimateHandPacket(Hand.MAIN_HAND));
        }
    }

    @EventTarget
    public void onRender2D(EventRender2DOffset event) {
        if (!this.isEnabled()) {
            return;
        }

        Container container = mc.player.openContainer;
        if (!(container instanceof ChestContainer)) {
            this.field23621 = false;
            if (this.clickTimer.isEnabled()) {
                this.clickTimer.reset();
            }

            this.clickCount = 0;
            this.lastClickX = -1.0D;
            this.lastClickY = -1.0D;
            return;
        }

                                                                                                 
                                                                                               
                                                                          
        if (this.getBooleanValueFromSettingName("AntiGUI") && mc.currentScreen instanceof ChestScreen) {
            mc.currentScreen = null;
            mc.mouseHelper.grabMouse();
            mc.getSoundHandler().resume();
        }

                                                                                               
                                                        
        ChestScreen chestScreen = mc.currentScreen instanceof ChestScreen ? (ChestScreen) mc.currentScreen : null;

                                                                             
        int chestSlots = Math.max(0, container.inventorySlots.size() - 36);

        if (InvManagerUtil.hasAllSlotsFilled()) {
            this.closeChest();
            return;
        }

        List<Slot> stealable = new ArrayList<>();
        for (Slot slot : container.inventorySlots) {
            if (slot.slotNumber < chestSlots && slot.getHasStack() && !this.isJunk(slot.getStack())) {
                stealable.add(slot);
            }
        }

        if (stealable.isEmpty()) {
            this.closeChest();
            return;
        }

                                                                                                     
                                                                                                     
                                                                                    
        if (!container.getCanCraft(mc.player)) {
            this.clickTimer.reset();
            return;
        }

        if (!this.firstItemTimer.isEnabled()) {
            this.firstItemTimer.start();
        }

        boolean smart = this.getStringSettingValueByName("Mode").equals("Smart");
        if (!smart && (float) this.firstItemTimer.getElapsedTime() < this.getNumberValueBySettingName("First Item") * 1000.0F) {
            return;
        }

        if (!this.clickTimer.isEnabled()) {
            this.clickTimer.start();
        }

        long elapsed = this.clickTimer.getElapsedTime();
        int budget;

        if (smart) {
            if (this.lastClickX < 0.0D) {
                this.lastClickX = this.getMouseX();
                this.lastClickY = this.getMouseY();
            }

            Slot first = stealable.get(0);
            int guiLeft = chestScreen != null ? chestScreen.getGuiLeft() : (mc.getMainWindow().getWidth() - 176) / 2;
            int guiTop = chestScreen != null ? chestScreen.getGuiTop() : (mc.getMainWindow().getHeight() - 166) / 2;
            double targetX = guiLeft + first.xPos + 8;
            double targetY = guiTop + first.yPos + 8;
            double distance = Math.sqrt(Math.pow(targetX - this.lastClickX, 2.0D) + Math.pow(targetY - this.lastClickY, 2.0D));

            if (elapsed < this.getSmartDelay(distance) * 1000.0D) {
                return;
            }

            this.lastClickX = targetX;
            this.lastClickY = targetY;
            budget = 1;
        } else {
            float delay = this.getNumberValueBySettingName("Delay");
            if (delay > 0.0F) {
                if (elapsed < delay * 1000.0F) {
                    return;
                }

                budget = 1;
            } else {
                budget = this.parseSettingValueToIntBySettingName("Max Clicks");
            }
        }

        if (this.getBooleanValueFromSettingName("Sort")) {
            stealable.sort(Comparator.comparingInt(this::score).reversed());
        }

        int clicked = 0;
        for (Slot slot : stealable) {
            if (clicked >= budget) {
                break;
            }

            if (mc.player.openContainer != container) {
                break;
            }

            InvManagerUtil.clickSlot(container.windowId, slot.slotNumber, 0, ClickType.QUICK_MOVE, mc.player);
            clicked++;
            this.clickCount++;
        }

        this.clickTimer.reset();
        this.firstItemTimer.reset();

        if (clicked > 0 && this.getNumberValueBySettingName("Close Delay") <= 0.0F
                && this.remainingStealable(container, chestSlots) == 0) {
            this.closeChest();
        }
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        this.uiVisible = false;
        if (!this.isEnabled() || !this.getBooleanValueFromSettingName("HUD") || mc.player == null || mc.world == null
                || !(mc.player.openContainer instanceof ChestContainer)) {
            return;
        }

        BlockPos chestPos = this.findUiChest();
        if (chestPos == null) {
            return;
        }

        Container container = mc.player.openContainer;
        int chestSlots = Math.max(0, container.inventorySlots.size() - 36);
        int count = 0;
        for (Slot slot : container.inventorySlots) {
            if (slot.slotNumber < chestSlots && slot.getHasStack()) {
                count++;
            }
        }

        double distance = Math.sqrt(mc.player.getDistanceSq(chestPos.getX() + 0.5D, chestPos.getY() + 0.5D, chestPos.getZ() + 0.5D));
        if (distance > 4.0D) {
            this.uiVisible = false;
            return;
        }
        this.uiScale = (float) Math.max(0.82D, Math.min(1.05D, 1.05D - distance * 0.025D));
        this.uiHeight = UI_HEADER + Math.max(1, Math.min(6, count)) * UI_ROW + 8;

        double[] projected = RenderUtil.worldToScreen(
                chestPos.getX() + 0.5D - mc.gameRenderer.getActiveRenderInfo().getPos().getX(),
                chestPos.getY() + 1.45D - mc.gameRenderer.getActiveRenderInfo().getPos().getY(),
                chestPos.getZ() + 0.5D - mc.gameRenderer.getActiveRenderInfo().getPos().getZ()
        );

        if (projected == null || projected[2] < 0.0D || projected[2] > 1.0D) {
            return;
        }

        int scaledWidth = (int) (UI_WIDTH * this.uiScale);
        int scaledHeight = (int) (this.uiHeight * this.uiScale);
        this.uiX = (int) projected[0] - scaledWidth / 2;
        this.uiY = (int) projected[1] - scaledHeight - 8;
        this.uiX = Math.max(4, Math.min(mc.getMainWindow().getWidth() - scaledWidth - 4, this.uiX));
        this.uiY = Math.max(4, Math.min(mc.getMainWindow().getHeight() - scaledHeight - 4, this.uiY));
        this.uiVisible = true;
        BlurEngine.drawBlur(this.uiX, this.uiY, scaledWidth, scaledHeight);
    }

    @EventTarget
    public void onRenderChestHud(EventRender2DOffset event) {
        if (!this.uiVisible) {
            return;
        }

        if (!(mc.player.openContainer instanceof ChestContainer)) {
            this.uiVisible = false;
            return;
        }

        Container container = mc.player.openContainer;
        int chestSlots = Math.max(0, container.inventorySlots.size() - 36);
        List<Slot> rows = new ArrayList<>();
        for (Slot slot : container.inventorySlots) {
            if (slot.slotNumber < chestSlots && slot.getHasStack()) {
                rows.add(slot);
            }
        }

        int highlightSlot = -1;
        List<Slot> stealable = new ArrayList<>();
        for (Slot slot : rows) {
            if (!this.isJunk(slot.getStack())) {
                stealable.add(slot);
            }
        }
        if (this.getBooleanValueFromSettingName("Sort")) {
            stealable.sort(Comparator.comparingInt(this::score).reversed());
        }
        if (!stealable.isEmpty()) {
            highlightSlot = stealable.get(0).slotNumber;
        }

        int scaledWidth = (int) (UI_WIDTH * this.uiScale);
        int scaledHeight = (int) (this.uiHeight * this.uiScale);
        boolean blur = BlurEngine.frameBuff != null;
        if (blur) {
            RenderUtil.drawSampledBlur(this.uiX, this.uiY, scaledWidth, scaledHeight);
        }

        GL11.glPushMatrix();
        GL11.glTranslatef((float) this.uiX, (float) this.uiY, 0.0F);
        GL11.glScalef(this.uiScale, this.uiScale, 1.0F);

        RenderUtil.drawRect2(0.0F, 0.0F, (float) UI_WIDTH, (float) this.uiHeight,
                RenderUtil2.applyAlpha(0xF214141F, blur ? 0.72F : 0.94F));
        RenderUtil.drawString(ResourceRegistry.JelloLightFont20, 8.0F, 5.0F, "Stealing",
                RenderUtil2.applyAlpha(0xFFFEFEFE, 0.92F));

        String status = this.getBooleanValueFromSettingName("Full Silent")
                ? "FULL SILENT" : rows.size() + " items";
        RenderUtil.drawString(ResourceRegistry.JelloLightFont12,
                (float) (UI_WIDTH - 8 - ResourceRegistry.JelloLightFont12.getWidth(status)), 9.0F, status,
                RenderUtil2.applyAlpha(0xFFFEFEFE, 0.55F));
        RenderUtil.drawRect2(8.0F, 27.0F, (float) (UI_WIDTH - 16), 1.0F,
                RenderUtil2.applyAlpha(0xFFFEFEFE, 0.10F));

        int shown = Math.min(6, rows.size());
        if (shown == 0) {
            RenderUtil.drawString(ResourceRegistry.JelloLightFont14, 8.0F, (float) UI_HEADER,
                    "Empty", RenderUtil2.applyAlpha(0xFFFEFEFE, 0.45F));
        }

        for (int index = 0; index < shown; index++) {
            Slot slot = rows.get(index);
            ItemStack stack = slot.getStack();
            int rowY = UI_HEADER + index * UI_ROW;

            if (slot.slotNumber == highlightSlot) {
                RenderUtil.drawRect2(0.0F, (float) rowY, (float) UI_WIDTH, 18.0F,
                        RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.13F));
                RenderUtil.drawRect2(0.0F, (float) rowY, 2.0F, 18.0F,
                        RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.9F));
            }

            RenderUtil.renderItem(stack, 7, rowY + 1, 16, 16);

            String name = stack.getDisplayName().getString();
            int nameColor = RenderUtil2.applyAlpha(0xFFFEFEFE, slot.slotNumber == highlightSlot ? 0.95F : 0.78F);
            this.drawClippedText(name, 27, rowY + 2, UI_WIDTH - 70, nameColor);

            String amount = "x" + stack.getCount();
            RenderUtil.drawString(ResourceRegistry.JelloLightFont12,
                    (float) (UI_WIDTH - 8 - ResourceRegistry.JelloLightFont12.getWidth(amount)), (float) (rowY + 3),
                    amount, RenderUtil2.applyAlpha(0xFFFEFEFE, 0.55F));
        }

        GL11.glPopMatrix();
    }

    private void drawClippedText(String text, float x, float y, int maxWidth, int color) {
        if (text == null || text.isEmpty()) {
            return;
        }

        boolean cjk = false;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 127) {
                cjk = true;
                break;
            }
        }

        while (text.length() > 1) {
            int width = cjk ? SigmaFont.width(text, 13) : ResourceRegistry.JelloLightFont14.getWidth(text);
            if (width <= maxWidth) {
                break;
            }
            text = text.substring(0, text.length() - 1);
        }
        if (!text.isEmpty() && text.length() < 20) {
            int width = cjk ? SigmaFont.width(text, 13) : ResourceRegistry.JelloLightFont14.getWidth(text);
            if (width > maxWidth) {
                text = text.substring(0, Math.max(1, text.length() - 2)) + "..";
            }
        }

        if (cjk) {
            SigmaFont.draw(text, x, y, 13, color);
        } else {
            RenderUtil.drawString(ResourceRegistry.JelloLightFont14, x, y, text, color);
        }
    }

    private BlockPos findUiChest() {
                                                                                              
                                                                                               
        if (mc.player.openContainer instanceof ChestContainer) {
            IInventory lower = ((ChestContainer) mc.player.openContainer).getLowerChestInventory();
            if (lower instanceof ChestTileEntity) {
                return ((ChestTileEntity) lower).getPos();
            }
        }

                                                                                            
                                                                             
        BlockPos crosshair = this.crosshairChest();
        if (crosshair != null) {
            return crosshair;
        }

        Vector3d eye = new Vector3d(mc.player.getPosX(), mc.player.getPosY() + (double) mc.player.getEyeHeight(), mc.player.getPosZ());
        Vector3d look = mc.player.getLookVec();
        double lookLength = Math.sqrt(look.x * look.x + look.z * look.z);

        BlockPos best = null;
        double bestAngle = 70.0D;
        double bestDistance = 64.0D;
        for (TileEntity tileEntity : mc.world.loadedTileEntityList) {
            if (!(tileEntity instanceof ChestTileEntity)) {
                continue;
            }

            BlockPos pos = tileEntity.getPos();
            double distance = mc.player.getDistanceSq(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
            if (distance > 64.0D * 64.0D) {
                continue;
            }

            if (lookLength > 1.0E-4D) {
                double dx = pos.getX() + 0.5D - eye.x;
                double dz = pos.getZ() + 0.5D - eye.z;
                double dot = (dx * look.x + dz * look.z) / (Math.sqrt(dx * dx + dz * dz) * lookLength);
                double angle = Math.toDegrees(Math.acos(Math.max(-1.0D, Math.min(1.0D, dot))));
                if (angle < bestAngle || angle == bestAngle && distance < bestDistance) {
                    bestAngle = angle;
                    bestDistance = distance;
                    best = pos;
                }
            } else if (distance < bestDistance) {
                bestDistance = distance;
                best = pos;
            }
        }

        if (best != null) {
            return best;
        }

                                                                                           
                                                                   
        bestDistance = 64.0D;
        for (TileEntity tileEntity : mc.world.loadedTileEntityList) {
            if (!(tileEntity instanceof ChestTileEntity)) {
                continue;
            }
            BlockPos pos = tileEntity.getPos();
            double distance = mc.player.getDistanceSq(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos;
            }
        }
        return best;
    }

    private BlockPos crosshairChest() {
        if (mc.objectMouseOver == null || mc.objectMouseOver.getType() != RayTraceResult.Type.BLOCK) {
            return null;
        }
        BlockPos pos = ((BlockRayTraceResult) mc.objectMouseOver).getPos();
        return mc.world.getTileEntity(pos) instanceof ChestTileEntity ? pos : null;
    }

    private int remainingStealable(Container container, int chestSlots) {
        for (Slot slot : container.inventorySlots) {
            if (slot.slotNumber < chestSlots && slot.getHasStack() && !this.isJunk(slot.getStack())) {
                return 1;
            }
        }

        return 0;
    }

    private void closeChest() {
        if (!this.getBooleanValueFromSettingName("Close")) {
            return;
        }

        if (this.targetChest != null) {
            this.lootedChests.put(this.targetChest.getPos(), System.currentTimeMillis());
            this.targetChest = null;
        }

        this.openTimer.reset();

        float closeDelay = this.getNumberValueBySettingName("Close Delay");
        if (closeDelay > 0.0F && this.clickTimer.isEnabled()
                && (float) this.clickTimer.getElapsedTime() < closeDelay * 1000.0F) {
            return;
        }

        mc.player.closeScreen();
    }

    private List<TileEntity> getChestsInRange(float range) {
        List<TileEntity> result = new ArrayList<>();

                                                                                 
        for (TileEntity tileEntity : mc.world.loadedTileEntityList) {
            if (!(tileEntity instanceof ChestTileEntity)) {
                continue;
            }

            BlockPos pos = tileEntity.getPos();
            if (mc.player.getDistanceSq(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)
                    <= (double) range * (double) range) {
                result.add(tileEntity);
            }
        }

        return result;
    }

    private boolean isStillValidTarget(ChestTileEntity chest, float range) {
        if (chest == null || chest.isRemoved() || !mc.world.loadedTileEntityList.contains(chest)) {
            return false;
        }

        BlockPos pos = chest.getPos();
        return mc.player.getDistanceSq(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)
                <= (double) range * (double) range;
    }

    private boolean isLooted(BlockPos pos) {
        Long lootedAt = this.lootedChests.get(pos);
        return lootedAt != null && System.currentTimeMillis() - lootedAt < 5000L;
    }

    private void pruneLootedChests() {
        this.lootedChests.entrySet().removeIf(entry -> System.currentTimeMillis() - entry.getValue() > 5000L);
    }

    private double getSmartDelay(double distance) {
        double indexOfDifficulty = Math.log(1.0D + (2.0D * distance / FITTS_W)) / Math.log(2.0D);
        double fitts = FITTS_A + FITTS_B * indexOfDifficulty;
        double noise = this.random.nextGaussian() * 0.025D;
        double hesitation = this.random.nextDouble() < 0.08D ? this.random.nextDouble() * 0.09D : 0.0D;
        double fatigue = Math.min(this.clickCount * 0.003D, 0.06D);

        double raw = Math.max(0.09D, fitts + noise + hesitation + fatigue);
        this.lastDelay = this.lastDelay == 0.0D ? raw : this.lastDelay * 0.35D + raw * 0.65D;
        return this.lastDelay;
    }

    private double getMouseX() {
        return mc.mouseHelper.getMouseX() * (double) mc.getMainWindow().getScaledWidth()
                / (double) mc.getMainWindow().getWidth();
    }

    private double getMouseY() {
        return mc.mouseHelper.getMouseY() * (double) mc.getMainWindow().getScaledHeight()
                / (double) mc.getMainWindow().getHeight();
    }

       
                                                                                                 
                                                                        
       
    private int score(Slot slot) {
        ItemStack stack = slot.getStack();
        Item item = stack.getItem();
        int score = 0;

        if (stack.hasEffect()) {
            score += 200;
        }
        if (item instanceof SwordItem) {
            score += 120;
        } else if (item instanceof AxeItem) {
            score += 100;
        } else if (item instanceof PickaxeItem || item instanceof ShovelItem) {
            score += 80;
        } else if (item instanceof ArmorItem) {
            score += 90;
        } else if (item instanceof BowItem || item instanceof CrossbowItem) {
            score += 70;
        } else if (item instanceof PotionItem || item instanceof SplashPotionItem
                || item instanceof LingeringPotionItem) {
            score += 60;
        } else if (item instanceof BlockItem) {
            score += 10;
        }

        score += stack.getCount();
        return score;
    }

    private boolean isJunk(ItemStack stack) {
        if (!this.getBooleanValueFromSettingName("Ignore Junk")) {
            return false;
        }

        Item item = stack.getItem();

        if (item instanceof SwordItem) {
            return !isGoodSword(stack);
        }

        if (item instanceof PickaxeItem) {
            return !isToolWorthKeeping(item, stack);
        }

        if (item instanceof AxeItem) {
            return !isToolWorthKeeping(item, stack);
        }

        if (item instanceof HoeItem) {
            return !isToolWorthKeeping(item, stack);
        }

        if (item instanceof PotionItem) {
            return InvManagerUtil.hasNegativePotionEffects(stack);
        }

        if (item instanceof BlockItem) {
            return !InvManagerUtil.shouldPlaceItem(item);
        }

        if (item instanceof ArrowItem) {
            return false;
        }

        if (item instanceof BowItem) {
            InvManager manager = (InvManager) Client.getInstance().moduleManager.getModuleByClass(InvManager.class);
            return manager == null || !manager.getBooleanValueFromSettingName("Archery");
        }

        if (item == Items.WATER_BUCKET) {
            AutoMLG autoMLG = (AutoMLG) Client.getInstance().moduleManager.getModuleByClass(AutoMLG.class);
            if (autoMLG != null && autoMLG.isEnabled()) {
                return false;
            }
        }

        String path = Objects.toString(item.getTranslationKey(), "").toLowerCase(Locale.ROOT);
        return JUNK_ITEMS.contains(item)
                || path.contains("seed")
                || path.contains("sapling")
                || path.contains("flower");
    }

    private boolean isGoodSword(ItemStack stack) {
        if (stack.isEnchanted()) {
            return true;
        }

        return stack.getItem() instanceof SwordItem sword && sword.getAttackDamage() >= 4.0F;
    }

    private boolean isToolWorthKeeping(Item item, ItemStack stack) {
        return stack.isEnchanted() || stack.getMaxDamage() - stack.getDamage() > 40;
    }
}
