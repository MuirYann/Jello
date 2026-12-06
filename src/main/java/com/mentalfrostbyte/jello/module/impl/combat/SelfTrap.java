package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Blocks;
import net.minecraft.util.Direction;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;






public class SelfTrap extends Module {

    public static SelfTrap instance;

    private final NumberSetting<Float> placeDelay;
    private final NumberSetting<Float> blocksPer;
    private final BooleanSetting breakCrystal;
    private final BooleanSetting eatPause;
    private final BooleanSetting extend;
    private final BooleanSetting enderChest;
    private final BooleanSetting head;
    private final BooleanSetting feet;
    private final BooleanSetting chest;
    private final BooleanSetting rotate;
    private final BooleanSetting usingPause;
    private final BooleanSetting inAir;
    private final BooleanSetting moveDisable;
    private final BooleanSetting jumpDisable;

    private final Chronometer timer = new Chronometer(1_000_000L);

    private double startX;
    private double startY;
    private double startZ;
    private int progress;
    private boolean initialized;

    public SelfTrap() {
        super(ModuleCategory.COMBAT, "SelfTrap", "Wraps you in obsidian: feet, chest and head");

        registerSetting(placeDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between placement batches", 50.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Blocks placed per batch", 1.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(breakCrystal = new BooleanSetting("Break", "Break crystals in the way first", true));
        registerSetting(eatPause = new BooleanSetting("EatingPause", "Do not interrupt eating to break crystals", true));
        registerSetting(extend = new BooleanSetting("Extend", "Also wall the cells grazing your body", true));
        registerSetting(enderChest = new BooleanSetting("EnderChest", "Fall back to ender chest", true));
        registerSetting(head = new BooleanSetting("Head", "Cap over the head", true));
        registerSetting(feet = new BooleanSetting("Feet", "Ring at the feet", true));
        registerSetting(chest = new BooleanSetting("Chest", "Ring at chest height", true));
        registerSetting(rotate = new BooleanSetting("Rotate", "Send a rotation packet before placing", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(inAir = new BooleanSetting("InAir", "Keep working while airborne", true));
        registerSetting(moveDisable = new BooleanSetting("AutoDisable", "Turn off when you move too far", true));
        registerSetting(jumpDisable = new BooleanSetting("JumpDisable", "Turn off when you change height", true));

        instance = this;
    }

    @Override
    public void onDisable() {
        resetState();
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) {
        resetState();
    }

    private void resetState() {
        initialized = false;
        progress = 0;
        timer.reset();
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!isEnabled()) {
            return;
        }
        if (mc.player == null || mc.world == null) {
            resetState();
            return;
        }
        if (mc.currentScreen != null || !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isCreative()) {
            return;
        }
        if (!initialized) {
            startX = mc.player.getPosX();
            startY = mc.player.getPosY();
            startZ = mc.player.getPosZ();
            initialized = true;
        }
        if (!timer.hasPassed((long) (float) placeDelay.getCurrentValue())) {
            return;
        }
        progress = 0;

        double distanceToStart = Math.sqrt(mc.player.getDistanceSq(startX, startY, startZ));
        if (moveDisable.getCurrentValue() && distanceToStart > 1.0D) {
            this.setEnabled(false);
            return;
        }
        if (jumpDisable.getCurrentValue() && Math.abs(startY - mc.player.getPosY()) > 0.5D) {
            this.setEnabled(false);
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (!inAir.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        if (findBlockSlot() == -1) {
            this.setEnabled(false);
            return;
        }

        BlockPos pos = new BlockPos(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ());

        if (head.getCurrentValue()) {
            placeAt(pos.up(2));
        }
        if (feet.getCurrentValue()) {
            doRing(pos);
        }
        if (chest.getCurrentValue()) {
            doRing(pos.up());
        }
    }

    private void doRing(BlockPos pos) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos target = pos.offset(direction);
            if (extend.getCurrentValue() && selfIntersect(target)) {
                target = target.offset(direction);
            }
            placeAt(target);
        }
    }

    private void placeAt(BlockPos pos) {
        if (pos == null || progress >= (int) (float) blocksPer.getCurrentValue()) {
            return;
        }
        if (!BlockPlace.canReplace(pos) || BlockPlace.hasEntity(pos, true)) {
            return;
        }
        if (breakCrystal.getCurrentValue() && !BlockPlace.getCrystals(pos).isEmpty()) {
            CombatUtil.attackCrystal(pos, rotate.getCurrentValue(), eatPause.getCurrentValue());
            if (!BlockPlace.getCrystals(pos).isEmpty()) {
                return;
            }
        } else if (BlockPlace.hasEntity(pos, false)) {
            return;
        }
        if (placeObsidian(pos)) {
            progress++;
            timer.reset();
        }
    }

    private boolean placeObsidian(BlockPos pos) {
        net.minecraft.block.Block block = getBlockToUse();
        if (block == null) {
            return false;
        }
        int hotbar = InventorySwitch.findBlock(block);
        if (hotbar >= 0) {
            int old = mc.player.inventory.currentItem;
            boolean swapped = hotbar != old;
            if (swapped) {
                InventorySwitch.switchToSlot(hotbar);
            }
            try {
                return InventorySwitch.isHolding(block.asItem())
                        && BlockPlace.tryPlace(pos, rotate.getCurrentValue(), 6.0D, false);
            } finally {
                if (swapped) {
                    InventorySwitch.switchToSlot(old);
                }
            }
        }

        int container = InventorySwitch.findBlockContainerSlot(block);
        if (container < 9 || container > 44 || !InventorySwitch.canSwapInventory() || InventorySwitch.isSwapPending()) {
            return false;
        }
        int selected = mc.player.inventory.currentItem;
        InventorySwitch.silentSwap(container, selected);
        if (!InventorySwitch.isSwapPending() || !InventorySwitch.isHolding(block.asItem())) {
            if (InventorySwitch.isSwapPending()) {
                InventorySwitch.swapBack();
            }
            return false;
        }
        try {
            return BlockPlace.tryPlace(pos, rotate.getCurrentValue(), 6.0D, false);
        } finally {
            InventorySwitch.swapBack();
        }
    }

    private net.minecraft.block.Block getBlockToUse() {
        if (InventorySwitch.findBlock(Blocks.OBSIDIAN) >= 0
                || InventorySwitch.findBlockContainerSlot(Blocks.OBSIDIAN) >= 0) {
            return Blocks.OBSIDIAN;
        }
        if (enderChest.getCurrentValue() && (InventorySwitch.findBlock(Blocks.ENDER_CHEST) >= 0
                || InventorySwitch.findBlockContainerSlot(Blocks.ENDER_CHEST) >= 0)) {
            return Blocks.ENDER_CHEST;
        }
        return null;
    }

    private int findBlockSlot() {
        net.minecraft.block.Block block = getBlockToUse();
        if (block == null) {
            return -1;
        }
        int slot = InventorySwitch.findBlock(block);
        return slot >= 0 ? slot : InventorySwitch.findBlockContainerSlot(block);
    }

    private static boolean selfIntersect(BlockPos pos) {
        return mc.player != null && mc.player.getBoundingBox().intersects(new AxisAlignedBB(pos));
    }
}
