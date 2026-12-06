package com.mentalfrostbyte.jello.module.impl.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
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
import com.mentalfrostbyte.jello.util.game.render.HudWetness;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import com.mentalfrostbyte.jello.util.system.math.counter.TimerUtil;
import net.minecraft.client.gui.screen.inventory.ChestScreen;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.container.ChestContainer;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.inventory.container.Container;
import net.minecraft.inventory.container.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CAnimateHandPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.tileentity.ChestTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.text.TranslationTextComponent;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Southside's ranked, re-planned chest looting with the existing Jello chest HUD. */
public class ChestStealer extends Module {
    private final Map<BlockPos, Long> lootedChests = new HashMap<>();
    private final TimerUtil openTimer = new TimerUtil();
    private final TimerUtil scanTimer = new TimerUtil();
    private final ChestStealState session = new ChestStealState();
    private final Random random = new Random();
    /** Compatibility flag: this module currently owns an accepted chest session. */
    public boolean field23621;
    private ChestTileEntity targetChest;
    private boolean wandering;
    private Container lootingContainer;
    private boolean acceptedScreen;
    private BlockPos sessionChest;
    private int returnSlot = -1;
    private ItemStack returnStack = ItemStack.EMPTY;

    private static final int UI_WIDTH = 230;
    private static final int UI_HEADER = 30;
    private static final int UI_ROW = 20;
    private int uiX;
    private int uiY;
    private int uiHeight;
    private float uiScale = 1.0F;
    private boolean uiVisible;
    private int hudNextSlot = -1;

    public static boolean shouldSilenceChestScreen() {
        net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
        if (!(minecraft.currentScreen instanceof ChestScreen screen)
                || Client.getInstance().moduleManager == null) return false;
        Module module = Client.getInstance().moduleManager.getModuleByClass(ChestStealer.class);
        return module instanceof ChestStealer stealer && stealer.isEnabled()
                && stealer.acceptsTitle(screen.getTitle().getString())
                && (stealer.getBooleanValueFromSettingName("Full Silent")
                || stealer.getBooleanValueFromSettingName("AntiGUI"));
    }

    public ChestStealer() {
        super(ModuleCategory.ITEM, "ChestStealer", "Takes useful upgrades and resources from chests");
        this.registerSetting(new ModeSetting("Mode", "Smart limits instant looting to one move per delay", 0, "Normal", "Smart"));
        this.registerSetting(new BooleanSetting("Instant", "Take multiple stacks per tick after the start delay", false));
        this.registerSetting(new BooleanSetting("Use Swap", "Move unstackable items directly into an empty hotbar slot", false));
        this.registerSetting(new BooleanSetting("InvManage", "Organize hotbar items while looting and store excess items in the chest when full", false));
        this.registerSetting(new BooleanSetting("InvManager Boost", "Take items directly into the configured InvManager hotbar slots", false));
        this.registerSetting(new BooleanSetting("Aura", "Automatically open chests near you", false));
        this.registerSetting(new BooleanSetting("Ignore Junk", "Take only useful items, upgrades and resources within their limits", true));
        this.registerSetting(new BooleanSetting("Name Check", "Only loot standard chest titles; disable for custom named chests", true));
        this.registerSetting(new BooleanSetting("Ender Chest", "Also loot ender chests", false));
        this.registerSetting(new BooleanSetting("Auto Disable", "Disable on death or respawn", false));
        this.registerSetting(new BooleanSetting("Close", "Close the chest after looting finishes", true));
        this.registerSetting(new BooleanSetting("HUD", "Show the Jello chest panel above the open chest", true));
        this.registerSetting(new BooleanSetting("Full Silent", "Hide the chest page while retaining the Jello panel", false));
        this.registerSetting(new BooleanSetting("AntiGUI", "Loot with the chest GUI detached so the camera stays unlocked", false));
        this.registerSetting(new BooleanSetting("Sort", "Take equipment before supplies and blocks", true));
        this.registerSetting(new BooleanSetting("Fix ViaVersion", "Use compatible window-click stacks on older protocols", true));
        this.registerSetting(new NumberSetting<Float>("Start Delay", "Seconds before the first move in a newly opened chest", 0.35F, 0F, 1F, 0.01F));
        this.registerSetting(new NumberSetting<Float>("Min Delay", "Minimum seconds between moves", 0.08F, 0F, 1F, 0.01F));
        this.registerSetting(new NumberSetting<Float>("Max Delay", "Maximum seconds between moves", 0.10F, 0F, 1F, 0.01F));
        this.registerSetting(new NumberSetting<Float>("Close Delay", "Seconds with no available moves before closing", 0.35F, 0F, 1F, 0.01F));
        this.registerSetting(new NumberSetting<Integer>("Max Clicks", "Maximum clicks per tick when instant looting", 4, 1, 12, 1));
        this.registerSetting(new NumberSetting<Float>("Range", "Aura reach", 5F, 2F, 8F, 0.1F));
        // Keep legacy profile keys and migrate them into the ranged delay settings on load.
        this.registerSetting(new NumberSetting<Float>("Delay", "Legacy fixed click delay", 0.2F, 0F, 1F, 0.01F) {
            @Override public boolean isHidden() { return true; }
        });
        this.registerSetting(new NumberSetting<Float>("First Item", "Legacy first-item delay", 0.2F, 0F, 1F, 0.01F) {
            @Override public boolean isHidden() { return true; }
        });
    }

    @Override
    public JsonObject initialize(JsonObject config) {
        JsonObject migrated = config.deepCopy();
        JsonArray options = migrated.getAsJsonArray("options");
        if (options != null) {
            if (!hasOption(options, "Start Delay")) copyOption(options, "First Item", "Start Delay");
            if (!hasOption(options, "Min Delay")) copyOption(options, "Delay", "Min Delay");
            if (!hasOption(options, "Max Delay")) copyOption(options, "Delay", "Max Delay");
        }
        super.initialize(migrated);
        return config;
    }

    private static boolean hasOption(JsonArray options, String name) {
        for (int i = 0; i < options.size(); i++) {
            JsonObject option = options.get(i).getAsJsonObject();
            if (name.equals(option.get("name").getAsString())) return true;
        }
        return false;
    }

    private static void copyOption(JsonArray options, String source, String target) {
        for (int i = 0; i < options.size(); i++) {
            JsonObject option = options.get(i).getAsJsonObject();
            if (!source.equals(option.get("name").getAsString())) continue;
            JsonObject copy = option.deepCopy();
            copy.addProperty("name", target);
            options.add(copy);
            return;
        }
    }

    @Override
    public void onEnable() {
        this.resetSession();
        this.targetChest = null;
        this.wandering = false;
        this.lootedChests.clear();
        this.openTimer.start();
        this.scanTimer.start();
    }

    @Override
    public void onDisable() {
        if (this.acceptedScreen && mc.player != null && mc.getConnection() != null
                && mc.player.openContainer == this.lootingContainer && this.lootingContainer instanceof ChestContainer container
                && this.returnSlot >= 0 && this.returnSlot < chestSize(container)
                && mc.player.inventory.getItemStack().isEmpty() && container.getCanCraft(mc.player)
                && ItemStack.areItemStacksEqual(this.returnStack, container.getSlot(this.returnSlot).getStack())
                && capacityFor(container, this.returnStack, -1) > 0) {
            this.click(container, new Move(this.returnSlot, 0, ClickType.QUICK_MOVE));
        }
        // A detached GUI must be closed while its actual container is still current.
        if (this.acceptedScreen && mc.player != null && mc.getConnection() != null
                && mc.player.openContainer == this.lootingContainer && mc.currentScreen == null) {
            this.closeContainer();
        }
        this.resetSession();
        this.targetChest = null;
        this.wandering = false;
    }

    @EventTarget
    public void onWorldLoad(EventLoadWorld event) {
        this.resetSession();
        this.lootedChests.clear();
        this.targetChest = null;
        this.wandering = false;
    }

    private void resetSession() {
        this.session.reset();
        this.lootingContainer = null;
        this.acceptedScreen = false;
        this.sessionChest = null;
        this.returnSlot = -1;
        this.returnStack = ItemStack.EMPTY;
        this.field23621 = false;
        this.uiVisible = false;
        this.hudNextSlot = -1;
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!this.isEnabled() || !event.isPre() || !this.getBooleanValueFromSettingName("Aura")
                || mc.player == null || mc.world == null || mc.getConnection() == null
                || !mc.player.isAlive() || mc.player.isSpectator()) return;
        if (!this.openTimer.isEnabled()) this.openTimer.start();
        if (!this.scanTimer.isEnabled()) this.scanTimer.start();
        if (this.scanTimer.getElapsedTime() > 250L) {
            this.scanTimer.reset();
            this.pruneLootedChests();
        }
        if (this.wandering && this.openTimer.getElapsedTime() > 3000L) this.wandering = false;
        if (this.wandering || mc.currentScreen != null || mc.player.openContainer != mc.player.container) return;
        float range = this.getNumberValueBySettingName("Range");
        if (!this.isStillValidTarget(this.targetChest, range) || this.isLooted(this.targetChest.getPos())) this.targetChest = null;
        double best = this.targetChest == null ? Double.MAX_VALUE : distanceToChest(this.targetChest.getPos());
        for (TileEntity tileEntity : this.getChestsInRange(range)) {
            double distance = distanceToChest(tileEntity.getPos());
            if (distance < best && !this.isLooted(tileEntity.getPos())) {
                best = distance;
                this.targetChest = (ChestTileEntity) tileEntity;
            }
        }
        if (this.targetChest == null) return;
        RayTraceResult result = BlockUtil.method34570(this.targetChest.getPos());
        if (!(result instanceof BlockRayTraceResult trace) || trace.getType() != RayTraceResult.Type.BLOCK
                || !trace.getPos().equals(this.targetChest.getPos())) return;
        float[] rotations = RotationUtil.rotationToPos(trace.getHitVec().x, trace.getHitVec().z, trace.getHitVec().y);
        event.setYaw(rotations[0]);
        event.setPitch(rotations[1]);
        if (this.openTimer.getElapsedTime() >= 600L) {
            this.wandering = true;
            this.openTimer.reset();
            mc.getConnection().sendPacket(new CPlayerTryUseItemOnBlockPacket(Hand.MAIN_HAND, trace));
            mc.getConnection().sendPacket(new CAnimateHandPacket(Hand.MAIN_HAND));
        }
    }

    private static double distanceToChest(BlockPos pos) {
        return mc.player.getDistanceSq(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    /** Public compatibility hook. All clicks run on game ticks, never render frames. */
    public void onRender2D(EventRender2DOffset event) { }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (!this.isEnabled()) return;
        if (mc.player == null || mc.world == null || mc.getConnection() == null) {
            this.resetSession();
            return;
        }
        if (!mc.player.isAlive() || mc.player.isSpectator()) {
            this.resetSession();
            if (this.getBooleanValueFromSettingName("Auto Disable")) this.setState(false);
            return;
        }
        if (this.getBooleanValueFromSettingName("Auto Disable") && mc.player.ticksExisted <= 1) {
            this.setState(false);
            return;
        }
        if (!(mc.player.openContainer instanceof ChestContainer container)) {
            this.resetSession();
            this.wandering = false;
            return;
        }
        if (!this.session.isFor(container)) {
            this.resetSession();
            // Cache validation before AntiGUI detaches the screen.
            if (!(mc.currentScreen instanceof ChestScreen screen) || screen.getContainer() != container
                    || !this.acceptsTitle(screen.getTitle().getString())) return;
            this.acceptedScreen = true;
            this.lootingContainer = container;
            this.session.open(container, this.clockMillis());
            this.sessionChest = this.targetChest != null ? this.targetChest.getPos() : this.findUiChest();
            this.wandering = false;
        }
        this.field23621 = this.acceptedScreen;
        if (!this.acceptedScreen || mc.currentScreen != null
                && (!(mc.currentScreen instanceof ChestScreen screen) || screen.getContainer() != container)) {
            this.session.hasWork();
            return;
        }
        if (this.getBooleanValueFromSettingName("AntiGUI") && mc.currentScreen instanceof ChestScreen screen
                && screen.getContainer() == container) {
            this.detachChestScreen(screen);
        }
        if (!mc.player.inventory.getItemStack().isEmpty() || !container.getCanCraft(mc.player)) {
            this.session.hasWork();
            return;
        }
        if (this.returnSlot >= 0 && (this.returnSlot >= chestSize(container)
                || !ItemStack.areItemStacksEqual(this.returnStack, container.getSlot(this.returnSlot).getStack()))) {
            this.returnSlot = -1;
            this.returnStack = ItemStack.EMPTY;
        }
        Move firstMove = this.nextMove(container);
        this.hudNextSlot = firstMove != null && firstMove.slot() < chestSize(container) ? firstMove.slot() : -1;
        long now = this.clockMillis();
        long startDelay = seconds("Start Delay");
        if (!this.session.ready(now, startDelay)) return;
        boolean instant = this.getBooleanValueFromSettingName("Instant")
                || seconds("Min Delay") == 0L && seconds("Max Delay") == 0L;
        boolean smart = "Smart".equals(this.getStringSettingValueByName("Mode"));
        int limit = instant && !smart ? Math.max(1, Math.min(12, Math.round(this.getNumberValueBySettingName("Max Clicks")))) : 1;
        int budget = this.session.remainingBudget(mc.player.ticksExisted, limit);
        Set<Integer> attempted = new HashSet<>();
        for (int moved = 0; moved < budget && mc.player.openContainer == container; moved++) {
            Move move = moved == 0 ? firstMove : this.nextMove(container);
            this.hudNextSlot = move != null && move.slot() < chestSize(container) ? move.slot() : -1;
            if (move == null) {
                this.finishIfIdle(container, this.clockMillis());
                return;
            }
            this.session.hasWork();
            if (!attempted.add(move.slot())) break;
            Slot source = container.getSlot(move.slot());
            ItemStack before = source.getStack().copy();
            ItemStack displaced = move.type() == ClickType.SWAP
                    ? mc.player.inventory.getStackInSlot(move.button()).copy() : ItemStack.EMPTY;
            this.click(container, move);
            this.session.onAction(mc.player.ticksExisted, this.clockMillis(), this.nextClickDelay());
            if (mc.player.openContainer != container || ItemStack.areItemStacksEqual(before, source.getStack())) break;
            if (move.slot() == this.returnSlot) {
                this.returnSlot = -1;
                this.returnStack = ItemStack.EMPTY;
            }
            if (move.slot() < chestSize(container) && !displaced.isEmpty()) {
                this.returnSlot = move.slot();
                this.returnStack = displaced;
            }
            if (!instant || smart) break;
        }
        if (mc.player.openContainer == container) {
            Move next = this.nextMove(container);
            this.hudNextSlot = next != null && next.slot() < chestSize(container) ? next.slot() : -1;
            if (next == null) this.finishIfIdle(container, this.clockMillis());
        }
    }

    protected void detachChestScreen(ChestScreen screen) {
        if (mc.currentScreen != screen) return;
        // Clear first: displayGuiScreen(null) would otherwise call ContainerScreen.onClose()
        // and locally close the active container before the mouse is grabbed.
        mc.currentScreen = null;
        mc.displayGuiScreen(null);
    }

    private boolean acceptsTitle(String title) {
        if (!this.getBooleanValueFromSettingName("Name Check")) return true;
        return "Chest".equals(title) || title.equals(new TranslationTextComponent("container.chest").getString())
                || title.equals(new TranslationTextComponent("container.chestDouble").getString())
                || this.getBooleanValueFromSettingName("Ender Chest")
                && title.equals(new TranslationTextComponent("container.enderchest").getString());
    }

    private long seconds(String setting) {
        float value = this.getNumberValueBySettingName(setting);
        return Float.isFinite(value) ? Math.max(0L, Math.min(1000L, Math.round(value * 1000F))) : 0L;
    }

    protected long clockMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    private long nextClickDelay() {
        long a = seconds("Min Delay");
        long b = seconds("Max Delay");
        long min = Math.min(a, b);
        long max = Math.max(a, b);
        return min + (max > min ? this.random.nextInt((int) (max - min + 1L)) : 0L);
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        this.uiVisible = false;
        if (!this.isEnabled() || !this.acceptedScreen || !this.getBooleanValueFromSettingName("HUD") || mc.player == null || mc.world == null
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

        if (mc.player == null || !this.acceptedScreen || !(mc.player.openContainer instanceof ChestContainer)) {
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

        int highlightSlot = this.hudNextSlot;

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
        HudWetness.draw(0.0F, 0.0F, (float) UI_WIDTH, (float) this.uiHeight, 9.0F, 0x435354, 1.0F);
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
        if (this.sessionChest != null) return this.sessionChest;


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

    private static int chestSize(ChestContainer container) {
        return container.getNumRows() * 9;
    }

    private InvManager manager() {
        return Client.getInstance().moduleManager == null ? null
                : (InvManager) Client.getInstance().moduleManager.getModuleByClass(InvManager.class);
    }

    private InventoryPolicy policy(ChestContainer container) {
        InvManager manager = this.manager();
        InventoryPolicy.Options options = manager == null ? new InventoryPolicy.Options() : manager.getPolicyOptions();
        options.ignoreJunk = this.getBooleanValueFromSettingName("Ignore Junk");
        List<Slot> owned = new ArrayList<>(container.inventorySlots.subList(chestSize(container), container.inventorySlots.size()));
        for (int slot = 5; slot <= 8; slot++) owned.add(mc.player.container.getSlot(slot));
        owned.add(mc.player.container.getSlot(45));
        return new InventoryPolicy(options, InventoryPolicy.Snapshot.of(owned));
    }

    /** Rebuild the plan after every click: a quick-move can fill or merge several destination slots. */
    Move nextMove(ChestContainer container) {
        int chestSlots = chestSize(container);
        if (this.returnSlot >= 0 && this.returnSlot < chestSlots
                && ItemStack.areItemStacksEqual(this.returnStack, container.getSlot(this.returnSlot).getStack())
                && capacityFor(container, this.returnStack, -1) > 0) {
            return new Move(this.returnSlot, 0, ClickType.QUICK_MOVE);
        }
        InventoryPolicy policy = this.policy(container);
        InvManager manager = this.manager();
        List<Slot> chest = container.inventorySlots.subList(0, chestSlots);
        List<Slot> candidates = new ArrayList<>();
        for (Slot slot : chest) {
            if (slot.getHasStack() && slot.canTakeStack(mc.player)
                    && policy.worthTaking(slot.getStack(), slot.slotNumber, chest)) candidates.add(slot);
        }
        if (this.getBooleanValueFromSettingName("Sort")) {
            candidates.sort(Comparator.<Slot>comparingInt(slot -> policy.priority(slot.getStack()))
                    .thenComparingInt(slot -> slot.slotNumber));
        }
        if (manager != null && this.getBooleanValueFromSettingName("InvManage")) {
            Move sort = this.nextInventoryMove(container, policy);
            if (sort != null) return sort;
        }
        for (Slot source : candidates) {
            ItemStack stack = source.getStack();
            if (manager != null && this.getBooleanValueFromSettingName("InvManager Boost")) {
                int hotbar = manager.preferredHotbarSlot(stack);
                if (hotbar >= 0 && hotbar < 9) {
                    int targetId = container.inventorySlots.size() - 9 + hotbar;
                    ItemStack target = container.getSlot(targetId).getStack();
                    // Never strand an owned item in the chest when using a direct hotbar swap.
                    if (policy.compareToHotbar(stack, target, hotbar) > 0
                            && (target.isEmpty() || capacityFor(container, target, targetId) >= target.getCount())) {
                        return new Move(source.slotNumber, hotbar, ClickType.SWAP);
                    }
                }
            }
            if (capacityFor(container, stack, -1) <= 0) continue;
            if (this.getBooleanValueFromSettingName("Use Swap") && stack.getMaxStackSize() == 1) {
                for (int hotbar = 0; hotbar < 9; hotbar++) {
                    if (mc.player.inventory.getStackInSlot(hotbar).isEmpty()) return new Move(source.slotNumber, hotbar, ClickType.SWAP);
                }
            }
            return new Move(source.slotNumber, 0, ClickType.QUICK_MOVE);
        }
        if (!candidates.isEmpty() && this.getBooleanValueFromSettingName("InvManage")
                && this.getBooleanValueFromSettingName("Ignore Junk")) {
            for (int index = chestSlots; index < container.inventorySlots.size(); index++) {
                Slot slot = container.getSlot(index);
                if (slot.getHasStack() && slot.canTakeStack(mc.player) && !policy.shouldKeep(slot)
                        && chestCapacityFor(container, slot.getStack()) >= slot.getStack().getCount()) {
                    return new Move(slot.slotNumber, 0, ClickType.QUICK_MOVE);
                }
            }
        }
        return null;
    }

    private Move nextInventoryMove(ChestContainer container, InventoryPolicy policy) {
        for (Map.Entry<Integer, Integer> entry : policy.hotbarPlan().entrySet()) {
            int target = entry.getKey();
            int sourceId = entry.getValue();
            int targetId = container.inventorySlots.size() - 9 + target;
            if (sourceId < chestSize(container) || sourceId >= container.inventorySlots.size() || sourceId == targetId) continue;
            Slot source = container.getSlot(sourceId);
            if (source.getHasStack() && source.canTakeStack(mc.player)) return new Move(sourceId, target, ClickType.SWAP);
        }
        return null;
    }

    static int capacityFor(ChestContainer container, ItemStack source, int excludedSlot) {
        return capacityFor(container, source, chestSize(container), container.inventorySlots.size(), excludedSlot);
    }

    private static int chestCapacityFor(ChestContainer container, ItemStack source) {
        return capacityFor(container, source, 0, chestSize(container), -1);
    }

    private static int capacityFor(ChestContainer container, ItemStack source, int from, int to, int excludedSlot) {
        int capacity = 0;
        for (int index = from; index < to; index++) {
            Slot slot = container.getSlot(index);
            if (index == excludedSlot || !slot.isItemValid(source)) continue;
            ItemStack target = slot.getStack();
            int maximum = Math.min(source.getMaxStackSize(), slot.getItemStackLimit(source));
            if (target.isEmpty()) capacity += maximum;
            else if (source.isStackable() && ItemStack.areItemsEqual(source, target)
                    && ItemStack.areItemStackTagsEqual(source, target)) {
                capacity += Math.max(0, maximum - target.getCount());
            }
            if (capacity >= source.getCount()) return capacity;
        }
        return capacity;
    }

    protected void click(ChestContainer container, Move move) {
        InvManagerUtil.clickSlot(container.windowId, move.slot(), move.button(), move.type(), mc.player,
                this.getBooleanValueFromSettingName("Fix ViaVersion"));
    }

    private void finishIfIdle(ChestContainer container, long now) {
        if (!this.getBooleanValueFromSettingName("Close") || mc.player.openContainer != container
                || this.returnSlot >= 0
                || !this.session.mayClose(now, seconds("Close Delay"))) return;
        BlockPos looted = this.sessionChest;
        if (looted != null) this.lootedChests.put(looted, System.currentTimeMillis());
        this.targetChest = null;
        this.openTimer.reset();
        this.closeContainer();
        this.resetSession();
    }

    protected void closeContainer() {
        InvManagerUtil.flushQueuedWindowClicks();
        mc.player.closeScreen();
    }

    record Move(int slot, int button, ClickType type) { }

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

}
