package com.mentalfrostbyte.jello.util.game.player;

import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CHeldItemChangePacket;

/**
 * Hotbar and silent-swap helpers for the 1.16.5 inventory layout.
 *
 * <p>Layout facts used here: {@code inventory 0..8} is the hotbar, container slots {@code 36..44} are the same
 * stacks, {@code PlayerInventory#currentItem} is the selected hotbar index.</p>
 */
public final class InventorySwitch {

    private static final Minecraft mc = Minecraft.getInstance();

    private static int restoreContainerSlot = -1;
    private static int restoreHotbarSlot = -1;

    private InventorySwitch() {
    }

    // ------------------------------------------------------------------ lookup

    public static ItemStack hotbarStack(int slot) {
        return mc.player.inventory.getStackInSlot(slot);
    }

    public static int findItem(Item item) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = hotbarStack(slot);
            if (stack != null && stack.getItem() == item) {
                return slot;
            }
        }
        return -1;
    }

    public static int findBlock(Block block) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = hotbarStack(slot);
            if (stack == null || !(stack.getItem() instanceof BlockItem)) {
                continue;
            }
            if (((BlockItem) stack.getItem()).getBlock() == block) {
                return slot;
            }
        }
        return -1;
    }

    /** Returns a <em>container</em> slot id, suitable for {@link #silentSwap}. */
    public static int findItemContainerSlot(Item item) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            if (stack.getItem() == item) {
                return slot < 9 ? slot + 36 : slot;
            }
        }
        return -1;
    }

    public static int findBlockContainerSlot(Block block) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) {
                continue;
            }
            if (((BlockItem) stack.getItem()).getBlock() == block) {
                return slot < 9 ? slot + 36 : slot;
            }
        }
        return -1;
    }

    public static int count(Item item) {
        int count = 0;
        for (int slot = 0; slot < 41; slot++) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (stack != null && stack.getItem() == item) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /**
     * Any hotbar block that is not a shift-block and not a cobweb, i.e. the generic filler Blocker / AutoPush
     * place with. Returns a hotbar index 0..8.
     */
    public static int findOrdinaryBlock() {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = hotbarStack(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) {
                continue;
            }
            Block block = ((BlockItem) stack.getItem()).getBlock();
            if (block == Blocks.COBWEB || BlockPlace.SHIFT_BLOCKS.contains(block)) {
                continue;
            }
            return slot;
        }
        return -1;
    }

    public static int findOrdinaryBlockContainerSlot() {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) {
                continue;
            }
            Block block = ((BlockItem) stack.getItem()).getBlock();
            if (block == Blocks.COBWEB || BlockPlace.SHIFT_BLOCKS.contains(block)) {
                continue;
            }
            return slot < 9 ? slot + 36 : slot;
        }
        return -1;
    }

    public static boolean isHolding(Item item) {
        ItemStack stack = mc.player.getHeldItemMainhand();
        return stack != null && stack.getItem() == item;
    }

    // ------------------------------------------------------------------ switching

    public static void switchToSlot(int hotbarSlot) {
        if (hotbarSlot < 0 || hotbarSlot > 8) {
            return;
        }
        mc.player.inventory.currentItem = hotbarSlot;
        mc.getConnection().sendPacket(new CHeldItemChangePacket(hotbarSlot));
    }

    /**
     * Swaps {@code containerSlot} into {@code hotbarSlot} through a SWAP click, which the server performs instantly
     * and quietly. Remember to call {@link #swapBack()} afterwards.
     */
    public static void silentSwap(int containerSlot, int hotbarSlot) {
        if (containerSlot < 0) {
            return;
        }
        if (containerSlot == hotbarSlot + 36 || containerSlot == hotbarSlot) {
            switchToSlot(hotbarSlot);
            return;
        }
        restoreContainerSlot = containerSlot;
        restoreHotbarSlot = hotbarSlot;
        mc.playerController.windowClick(
                mc.player.openContainer.windowId, containerSlot, hotbarSlot, ClickType.SWAP, mc.player);
    }

    public static void swapBack() {
        if (restoreContainerSlot < 0) {
            return;
        }
        mc.playerController.windowClick(
                mc.player.openContainer.windowId, restoreContainerSlot, restoreHotbarSlot, ClickType.SWAP, mc.player);
        restoreContainerSlot = -1;
        restoreHotbarSlot = -1;
    }

    public static boolean isSwapPending() {
        return restoreContainerSlot >= 0;
    }
}
