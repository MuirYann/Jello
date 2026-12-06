package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.mentalfrostbyte.jello.util.system.math.counter.TimerUtil;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.item.ElytraItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.play.client.CCloseWindowPacket;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HigherPriority;

import java.util.Random;

public class AutoArmor extends Module {
    public static boolean field23798;
    public boolean field23799 = false;
    public boolean field23800 = false;

    private static final EquipmentSlotType[] ARMOR_TYPES = new EquipmentSlotType[]{
            EquipmentSlotType.HEAD, EquipmentSlotType.CHEST, EquipmentSlotType.LEGS, EquipmentSlotType.FEET
    };
    private static final double FITTS_A = 0.05;
    private static final double FITTS_B = 0.08;
    private static final double FITTS_W = 32.0;

    private final TimerUtil timer = new TimerUtil();
    private final Random random = new Random();
    private boolean fakeInventoryOpen;
    private PlayerEntity fakeOwner;
    private int fakeWindowId = -1;
    private int clickCount;
    private double lastDelay;
    private double lastClickX = -1.0;
    private double lastClickY = -1.0;
    private int pendingDelaySlot = -1;
    private double pendingClickDelay;

    public AutoArmor() {
        super(ModuleCategory.ITEM, "AutoArmor", "Automatically equips the strongest armour available");
        this.registerSetting(new BooleanSetting("Fake Items", "Bypass for fake items (AAC).", false));
        this.registerSetting(new ModeSetting("Mode", "How the armour is moved", 0, "Basic", "OpenInv", "FakeInv"));
        BooleanSetting smartDelaySetting = new BooleanSetting("Smart Delay", "Use human-like delays based on mouse distance", false);
        this.registerSetting(smartDelaySetting);
        NumberSetting<Float> delaySetting = new NumberSetting<Float>("Delay", "Inventory clicks delay", 0.1F, 0.0F, 1.0F, 0.01F) {
            @Override
            public boolean isHidden() {
                return smartDelaySetting.getCurrentValue();
            }
        };
        this.registerSetting(delaySetting);
        smartDelaySetting.addObserver(setting -> delaySetting.notifyObservers());
        this.registerSetting(new ModeSetting("Elytra", "Elytra equip mode", 0, "Ignore", "Equip", "On Use"));
    }

    @Override
    public void onEnable() {
        closeFakeInventory();
        if (!this.timer.isEnabled()) {
            this.timer.start();
        }
        this.fakeInventoryOpen = false;
        this.fakeOwner = null;
        this.fakeWindowId = -1;
        field23798 = false;
        this.resetHumanState();
    }

    @Override
    public void onDisable() {
        field23798 = false;
        this.closeFakeInventory();
        this.resetHumanState();
    }

    private void closeFakeInventory() {
        try {
            if (this.fakeInventoryOpen && mc.player != null && mc.player == this.fakeOwner
                    && mc.getConnection() != null && mc.player.openContainer == mc.player.container
                    && mc.player.container.windowId == this.fakeWindowId
                    && !(mc.currentScreen instanceof InventoryScreen)) {
                InvManagerUtil.flushQueuedWindowClicks();
                mc.getConnection().sendPacket(new CCloseWindowPacket(this.fakeWindowId));
            }
        } finally {
            this.clearFakeInventory();
        }
    }

    private void clearFakeInventory() {
        this.fakeInventoryOpen = false;
        this.fakeOwner = null;
        this.fakeWindowId = -1;
    }

    @EventTarget
    public void onWorldChange(com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld event) {
        this.clearFakeInventory();
        field23798 = false;
        this.field23799 = false;
        this.field23800 = false;
        this.resetHumanState();
    }

    private void resetHumanState() {
        this.clickCount = 0;
        this.lastDelay = 0.0;
        this.lastClickX = -1.0;
        this.lastClickY = -1.0;
        this.pendingDelaySlot = -1;
        this.pendingClickDelay = 0.0;
    }

    private double computeSmartDelay(double dist) {
        double indexOfDifficulty = Math.log(1.0 + (2.0 * dist / FITTS_W)) / Math.log(2);
        double fitts = FITTS_A + FITTS_B * indexOfDifficulty;
        double noise = this.random.nextGaussian() * 0.025;
        double hesitation = this.random.nextDouble() < 0.08 ? this.random.nextDouble() * 0.12 : 0.0;
        double fatigue = Math.min(this.clickCount * 0.003, 0.06);
        double raw = Math.max(0.10, fitts + noise + hesitation + fatigue);
        double smoothed = this.lastDelay == 0.0 ? raw : this.lastDelay * 0.35 + raw * 0.65;
        this.lastDelay = smoothed;
        return smoothed;
    }

    @EventTarget
    @HigherPriority
    public void method16615(EventUpdate event) {
        field23798 = false;
        if (!this.isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.player.openContainer != mc.player.container) {
            this.closeFakeInventory();
            return;
        }

        if (!this.timer.isEnabled()) {
            this.timer.start();
        }

        this.updateElytraMode();

        String mode = this.getStringSettingValueByName("Mode");
        if ("OpenInv".equals(mode) && !(mc.currentScreen instanceof InventoryScreen)) {
            this.closeFakeInventory();
            return;
        }

        if (!(mc.currentScreen == null || mc.currentScreen instanceof InventoryScreen || mc.currentScreen instanceof ChatScreen)) {
            this.closeFakeInventory();
            return;
        }

        if (mc.currentScreen instanceof InventoryScreen) {
            this.clearFakeInventory();
        }

        if (InvManager.fakeInventoryOpen && !(mc.currentScreen instanceof InventoryScreen)) {
            this.closeFakeInventory();
            return;
        }

        boolean fakeInv = "FakeInv".equals(mode);

        try {
            if (this.equipNextPiece(fakeInv)) {
                field23798 = true;
                return;
            }
        } catch (RuntimeException | Error failure) {
            this.closeFakeInventory();
            throw failure;
        }

        this.closeFakeInventory();
    }

    private void updateElytraMode() {
        String mode = this.getStringSettingValueByName("Elytra");
        if ("Ignore".equals(mode)) {
            this.field23799 = false;
        } else if ("Equip".equals(mode)) {
            this.field23799 = true;
        } else if ("On Use".equals(mode)) {
            if (!mc.player.isOnGround() && mc.player.jumpTicks == 0 && mc.player.isJumping && !this.field23800) {
                this.field23799 = true;
            } else if (mc.player.isOnGround()) {
                this.field23799 = false;
            }
        }
        this.field23800 = mc.player.isJumping;
    }





    private boolean equipNextPiece(boolean fakeInv) {


        if (!mc.player.inventory.getItemStack().isEmpty()) {
            return false;
        }

        for (EquipmentSlotType type : ARMOR_TYPES) {
            int armorSlot = 8 - type.getIndex();
            ItemStack current = mc.player.container.getSlot(armorSlot).getStack();
            boolean currentElytra = current.getItem() == Items.ELYTRA;
            boolean wantElytra = this.field23799 && type == EquipmentSlotType.CHEST;
            if (!mc.player.container.getSlot(armorSlot).canTakeStack(mc.player)
                    || currentElytra && (mc.player.isElytraFlying()
                    || "Ignore".equals(this.getStringSettingValueByName("Elytra")))) {
                continue;
            }

            float currentScore = ItemArmorScoring.score(current, type);
            if (currentElytra) {
                currentScore = wantElytra ? Float.MAX_VALUE : -1.0F;
            }
            if (current.isEmpty()) {
                currentScore = -1.0F;
            }

            int bestSlot = -1;
            float bestScore = currentScore;
            boolean bestFromHotbar = false;
            int bestDurability = current.isEmpty() ? -1 : current.getMaxDamage() - current.getDamage();
            int bestPriority = 0;


            if (wantElytra && !currentElytra) {
                for (int slot = 9; slot < 45; slot++) {
                    ItemStack candidate = mc.player.container.getSlot(slot).getStack();
                    if (candidate.getItem() == Items.ELYTRA && this.canUseCandidate(slot, candidate)) {
                        bestSlot = slot;
                        bestScore = Float.MAX_VALUE;
                        bestFromHotbar = slot >= 36;
                        break;
                    }
                }
            }

            if (bestSlot < 0) {
                for (int slot = 9; slot < 45; slot++) {
                    ItemStack candidate = mc.player.container.getSlot(slot).getStack();
                    if (candidate.isEmpty() || candidate.getItem() == Items.ELYTRA) {
                        continue;
                    }
                    if (!this.canUseCandidate(slot, candidate)) {
                        continue;
                    }

                    float score = ItemArmorScoring.score(candidate, type);
                    int durability = candidate.getMaxDamage() - candidate.getDamage();
                    int priority = slot >= 36 ? 1 : 2;
                    if (score < 0.0F || !InventoryDecision.better(score, durability, priority, slot,
                            bestScore, bestDurability, bestPriority, bestSlot < 0 ? armorSlot : bestSlot)) {
                        continue;
                    }

                    bestSlot = slot;
                    bestScore = score;
                    bestDurability = durability;
                    bestPriority = priority;
                    bestFromHotbar = slot >= 36;
                }
            }

            if (bestSlot < 0) {
                continue;
            }


            if (currentElytra && wantElytra) {
                continue;
            }

            if (!this.clickDelayAllows(bestSlot)) {
                return false;
            }

            if (this.sendOpenInventory(fakeInv)) {
                return true;
            }

            if (!current.isEmpty()) {




                this.pickupSwap(bestSlot, armorSlot);
                this.timer.reset();
                this.pendingDelaySlot = -1;
                this.clickCount++;
                return true;
            }

            if (bestFromHotbar) {

                this.pickupSwap(bestSlot, armorSlot);
            } else {
                InvManagerUtil.clickSlot(mc.player.container.windowId, bestSlot, 0, ClickType.QUICK_MOVE, mc.player, true);
            }
            this.timer.reset();
            this.pendingDelaySlot = -1;
            this.clickCount++;
            return true;
        }

        return false;
    }

    private boolean canUseCandidate(int slot, ItemStack candidate) {
        if (candidate.isEmpty() || !mc.player.container.getSlot(slot).canTakeStack(mc.player)
                || EnchantmentHelper.hasBindingCurse(candidate)
                || candidate.getItem() == Items.ELYTRA && !ElytraItem.isUsable(candidate)) {
            return false;
        }
        if (this.getBooleanValueFromSettingName("Fake Items")
                && Client.getInstance().slotChangeTracker.method33238(slot) < 1500L) {
            return false;
        }
        return true;
    }

    private void pickupSwap(int sourceSlot, int armorSlot) {
        int windowId = mc.player.container.windowId;
        try {
            InvManagerUtil.clickSlot(windowId, sourceSlot, 0, ClickType.PICKUP, mc.player, true);
            InvManagerUtil.clickSlot(windowId, armorSlot, 0, ClickType.PICKUP, mc.player, true);
            InvManagerUtil.clickSlot(windowId, sourceSlot, 0, ClickType.PICKUP, mc.player, true);
        } finally {
            // If packet submission fails between clicks, put the displaced stack back instead
            // of leaving it attached to the cursor where the next inventory action can corrupt it.
            if (mc.player != null && mc.player.openContainer == mc.player.container
                    && mc.player.container.windowId == windowId
                    && !mc.player.inventory.getItemStack().isEmpty()) {
                InvManagerUtil.clickSlot(windowId, sourceSlot, 0, ClickType.PICKUP, mc.player, true);
            }
        }
    }

    private boolean hasFreeInventorySlot() {
        for (int slot = 9; slot < 45; slot++) {
            if (!mc.player.container.getSlot(slot).getHasStack()) {
                return true;
            }
        }
        return false;
    }

    private boolean sendOpenInventory(boolean fakeInv) {
        if (fakeInv && !this.fakeInventoryOpen && !(mc.currentScreen instanceof InventoryScreen)
                && InvManagerUtil.supportsInventoryOpenStatus()) {
            this.fakeOwner = mc.player;
            this.fakeWindowId = mc.player.container.windowId;
            this.fakeInventoryOpen = true;
            InvManagerUtil.sendInventoryOpenStatus();
            return true;
        }
        return false;
    }

    private boolean clickDelayAllows(int slot) {
        if (this.getBooleanValueFromSettingName("Smart Delay")) {
            double targetX;
            double targetY;

            if (mc.currentScreen instanceof InventoryScreen) {
                InventoryScreen screen = (InventoryScreen) mc.currentScreen;
                targetX = screen.getGuiLeft() + (slot % 9) * 18 + 8;
                targetY = screen.getGuiTop() + (slot / 9 - 1) * 18 + 8;
            } else {
                targetX = (slot % 9) * 18 + 8;
                targetY = (slot / 9 - 1) * 18 + 8;
            }

            if (this.lastClickX == -1.0) {
                this.lastClickX = mc.mouseHelper.getMouseX() * (double) mc.getMainWindow().getScaledWidth() / (double) mc.getMainWindow().getWidth();
                this.lastClickY = mc.mouseHelper.getMouseY() * (double) mc.getMainWindow().getScaledHeight() / (double) mc.getMainWindow().getHeight();
            }

            double distance = Math.sqrt(Math.pow(targetX - this.lastClickX, 2) + Math.pow(targetY - this.lastClickY, 2));
            if (this.pendingDelaySlot != slot) {
                this.pendingDelaySlot = slot;
                this.pendingClickDelay = this.computeSmartDelay(distance);
            }
            double delay = this.pendingClickDelay;
            if (this.timer.getElapsedTime() < delay * 1000.0D) {
                return false;
            }

            this.lastClickX = targetX;
            this.lastClickY = targetY;
            return true;
        }

        this.pendingDelaySlot = -1;
        float delay = this.getNumberValueBySettingName("Delay");
        return delay <= 0.0F || this.timer.getElapsedTime() >= (double) delay * 1000.0D;
    }


    @Deprecated
    public boolean method16618(EquipmentSlotType type) {
        for (int slot = 9; slot < 45; slot++) {
            if (InvManagerUtil.isArmorForSlot(mc.player.container.getSlot(slot).getStack(), type)) {
                return true;
            }
        }
        return false;
    }
}
