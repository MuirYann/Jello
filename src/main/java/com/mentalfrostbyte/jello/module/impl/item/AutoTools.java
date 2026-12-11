package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.action.EventMouseHover;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.block.BlockState;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ToolItem;
import net.minecraft.network.play.client.CClientStatusPacket;
import net.minecraft.network.play.client.CCloseWindowPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import team.sdhq.eventBus.annotations.EventTarget;

/** Behavior reference: LB ModuleAutoTool; selection is implemented for this client's 1.16 slots. */
public class AutoTools extends Module {
    public int previousSlot = -1;
    private int selectedToolSlot = -1;
    private int swappedInventorySlot = -1;
    private ItemStack swappedTool = ItemStack.EMPTY;
    private ItemStack swappedOriginal = ItemStack.EMPTY;

    public AutoTools() {
        super(ModuleCategory.ITEM, "AutoTools", "Picks the best tool when breaking blocks");
        registerSetting(new ModeSetting("Inv Mode", "The way it will move tools in your inventory", 0, "Basic", "OpenInv", "FakeInv"));
    }

    @Override
    public void onDisable() {
        restore();
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) {
        clearSwitch();
    }

    @EventTarget
    public void onMouseHover(EventMouseHover event) {
        if (isEnabled() && event.getMouseButton() == 0) restore();
    }

    @EventTarget
    public void onKeyPress(EventKeyPress event) {
        if (isEnabled() && event.getKey() == 0) selectBestTool(event.getBlockPos());
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null) return;
        if (!hasHotbarTool()) {
            clearSwitch();
            return;
        }
        if (selectedToolSlot >= 0 && mc.player.inventory.currentItem != selectedToolSlot) {
            // A manual slot change owns the selection from now on. Do not undo that input.
            clearSwitch();
        }
        if (mc.gameSettings.keyBindAttack.isKeyDown() && mc.currentScreen == null
                && !mc.player.isHandActive() && mc.objectMouseOver instanceof BlockRayTraceResult hit
                && hit.getType() == net.minecraft.util.math.RayTraceResult.Type.BLOCK) {
            selectBestTool(hit.getPos());
        } else {
            restore();
        }
    }

    public void selectBestTool(BlockPos blockPos) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || mc.playerController == null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.player.isHandActive() || mc.player.openContainer != mc.player.container
                || !mc.player.inventory.getItemStack().isEmpty()) return;
        if (!hasHotbarTool()) {
            clearSwitch();
            return;
        }
        if (blockPos == null) {
            if (!(mc.objectMouseOver instanceof BlockRayTraceResult hit)
                    || hit.getType() != net.minecraft.util.math.RayTraceResult.Type.BLOCK) return;
            blockPos = hit.getPos();
        }
        BlockState state = mc.world.getBlockState(blockPos);
        if (state.isAir() || state.getBlockHardness(mc.world, blockPos) < 0.0F) return;
        String mode = getStringSettingValueByName("Inv Mode");
        boolean considerInventory = Client.getInstance().playerTracker != null
                && Client.getInstance().playerTracker.getMode() > 1
                && (!"OpenInv".equals(mode) || mc.currentScreen instanceof InventoryScreen);
        int current = 36 + mc.player.inventory.currentItem;
        int best = current;
        double bestScore = toolScore(mc.player.container.getSlot(current).getStack(), state);
        for (int slot = considerInventory ? 9 : 36; slot < 45; slot++) {
            ItemStack stack = mc.player.container.getSlot(slot).getStack();
            if (!isUsableTool(stack)) continue;
            double score = toolScore(stack, state);
            if (score > bestScore || score == bestScore && slot >= 36 && best < 36) {
                best = slot;
                bestScore = score;
            }
        }
        if (best == current) return;
        if (previousSlot < 0) previousSlot = mc.player.inventory.currentItem;
        if (swappedInventorySlot >= 0 && best != current) {
            restore();
            return;
        }
        if (best >= 36) {
            selectedToolSlot = best - 36;
            mc.player.inventory.currentItem = selectedToolSlot;
            mc.playerController.syncCurrentPlayItem();
            return;
        }
        // Keep one anchored inventory swap. Reversing an earlier one precedes selecting a different tool.
        if (swappedInventorySlot >= 0) {
            restore();
            return;
        }
        int destination = mc.player.inventory.currentItem;
        boolean opened = "FakeInv".equals(mode) && JelloPortal.getVersion().olderThanOrEqualTo(ProtocolVersion.v1_11_1);
        if (opened) mc.getConnection().sendPacket(new CClientStatusPacket(CClientStatusPacket.State.OPEN_INVENTORY));
        swappedTool = mc.player.container.getSlot(best).getStack().copy();
        swappedOriginal = mc.player.inventory.getStackInSlot(destination).copy();
        swappedInventorySlot = best;
        selectedToolSlot = destination;
        InvManagerUtil.clickSlot(mc.player.container.windowId, best, destination, ClickType.SWAP, mc.player, true);
        if (opened) {
            InvManagerUtil.flushQueuedWindowClicks();
            mc.getConnection().sendPacket(new CCloseWindowPacket(mc.player.container.windowId));
        }
        mc.playerController.syncCurrentPlayItem();
    }

    private boolean hasHotbarTool() {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && stack.getItem() instanceof ToolItem) return true;
        }
        return false;
    }

    private static boolean isUsableTool(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof ToolItem
                && (!stack.isDamageable() || stack.getMaxDamage() - stack.getDamage() > 1);
    }

    private static double toolScore(ItemStack stack, BlockState state) {
        if (stack.isEmpty() || stack.isDamageable() && stack.getMaxDamage() - stack.getDamage() <= 1) return 1.0;
        double speed = stack.getDestroySpeed(state);
        int efficiency = EnchantmentHelper.getEnchantmentLevel(Enchantments.EFFICIENCY, stack);
        if (speed > 1.0 && efficiency > 0) speed += efficiency * efficiency + 1;
        // Harvestability wins over superficially faster tools which cannot obtain this block's drops.
        if (state.getRequiresTool() && !stack.canHarvestBlock(state)) speed = 0.0;
        return speed;
    }

    private void restore() {
        if (mc.player == null || mc.world == null || mc.getConnection() == null || !hasHotbarTool()) {
            clearSwitch();
            return;
        }
        if (mc.player.openContainer != mc.player.container || !mc.player.inventory.getItemStack().isEmpty()) return;
        if (selectedToolSlot >= 0 && mc.player.inventory.currentItem == selectedToolSlot) {
            if (swappedInventorySlot >= 9 && sameTool(mc.player.inventory.getStackInSlot(selectedToolSlot), swappedTool)
                    && ItemStack.areItemStacksEqual(mc.player.container.getSlot(swappedInventorySlot).getStack(), swappedOriginal)) {
                InvManagerUtil.clickSlot(mc.player.container.windowId, swappedInventorySlot,
                        selectedToolSlot, ClickType.SWAP, mc.player, true);
            }
            if (previousSlot >= 0 && previousSlot < 9) mc.player.inventory.currentItem = previousSlot;
            mc.playerController.syncCurrentPlayItem();
        }
        clearSwitch();
    }

    private static boolean sameTool(ItemStack current, ItemStack original) {
        if (!ItemStack.areItemsEqualIgnoreDurability(current, original)) return false;
        ItemStack withoutDamage = current.copy();
        ItemStack originalWithoutDamage = original.copy();
        withoutDamage.setDamage(0);
        originalWithoutDamage.setDamage(0);
        return ItemStack.areItemStackTagsEqual(withoutDamage, originalWithoutDamage);
    }

    private void clearSwitch() {
        previousSlot = -1;
        selectedToolSlot = -1;
        swappedInventorySlot = -1;
        swappedTool = ItemStack.EMPTY;
        swappedOriginal = ItemStack.EMPTY;
    }
}
