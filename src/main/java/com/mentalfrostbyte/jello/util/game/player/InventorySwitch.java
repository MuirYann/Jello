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







public final class InventorySwitch {

    private static final Minecraft mc = Minecraft.getInstance();

    private static int restoreContainerSlot = -1;
    private static int restoreHotbarSlot = -1;
    private static net.minecraft.entity.player.PlayerEntity restoreOwner;

    private InventorySwitch() {
    }



    public static ItemStack hotbarStack(int slot) {
        return mc.player == null || slot < 0 || slot >= 9 ? ItemStack.EMPTY : mc.player.inventory.getStackInSlot(slot);
    }

    public static int findItem(Item item) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = hotbarStack(slot);
            if (stack != null && !stack.isEmpty() && stack.getItem() == item) {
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
            if (stack != null && !stack.isEmpty() && stack.getItem() == item) {
                count += stack.getCount();
            }
        }
        return count;
    }

    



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



    public static void switchToSlot(int hotbarSlot) {
        if (hotbarSlot < 0 || hotbarSlot > 8 || mc.player == null || mc.getConnection() == null) return;
        mc.player.inventory.currentItem = hotbarSlot;
        if (mc.playerController != null) {
            mc.playerController.syncCurrentPlayItem();
        } else {
            mc.getConnection().sendPacket(new CHeldItemChangePacket(hotbarSlot));
        }
    }

    public static boolean canSwapInventory() {
        return mc.player != null && mc.playerController != null && mc.getConnection() != null
                && mc.player.openContainer == mc.player.container
                && mc.player.inventory.getItemStack().isEmpty();
    }

    



    public static void silentSwap(int containerSlot, int hotbarSlot) {
        if (!canSwapInventory() || containerSlot < 9 || containerSlot > 44
                || hotbarSlot < 0 || hotbarSlot > 8 || isSwapPending()) return;
        if (containerSlot == hotbarSlot + 36) {
            switchToSlot(hotbarSlot);
            return;
        }
        mc.playerController.windowClick(mc.player.container.windowId, containerSlot, hotbarSlot, ClickType.SWAP, mc.player);
        restoreContainerSlot = containerSlot;
        restoreHotbarSlot = hotbarSlot;
        restoreOwner = mc.player;
    }

    public static void swapBack() {
        if (restoreContainerSlot < 0) return;
        if (mc.player == restoreOwner && canSwapInventory()) {
            mc.playerController.windowClick(mc.player.container.windowId, restoreContainerSlot, restoreHotbarSlot, ClickType.SWAP, mc.player);
        }
        restoreContainerSlot = -1;
        restoreHotbarSlot = -1;
        restoreOwner = null;
    }

    public static boolean isSwapPending() {
        return restoreContainerSlot >= 0;
    }
}
