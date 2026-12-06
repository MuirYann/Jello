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
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;








public class Blocker extends Module {

    public static Blocker instance;

    private final NumberSetting<Float> delay;
    private final NumberSetting<Float> blocksPer;
    private final BooleanSetting rotate;
    private final BooleanSetting breakCrystal;
    private final BooleanSetting bevelCev;
    private final BooleanSetting face;
    private final BooleanSetting eatingPause;
    private final BooleanSetting inAirPause;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private final List<BlockPos> placed = new ArrayList<BlockPos>();
    private int placeProgress;

    private static final double[] OFFSET = {0.05D, -0.05D, 0.0D};

    public Blocker() {
        super(ModuleCategory.COMBAT, "Blocker", "Caps crystal cells around you before they are used");

        registerSetting(delay = new NumberSetting<>("PlaceDelay", "Milliseconds between placement batches", 50.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Blocks placed per batch", 1.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(rotate = new BooleanSetting("Rotate", "Send a rotation packet before placing", true));
        registerSetting(breakCrystal = new BooleanSetting("Break", "Break the crystal that already sits there", true));
        registerSetting(bevelCev = new BooleanSetting("BevelCev", "Cap the bevel crystal cell above each side", true));
        registerSetting(face = new BooleanSetting("Face", "Cap the crystal cells around your body", true));
        registerSetting(eatingPause = new BooleanSetting("EatingPause", "Pause while using an item", true));
        registerSetting(inAirPause = new BooleanSetting("InAirPause", "Pause while airborne", false));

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
        placed.clear();
        placeProgress = 0;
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
        if (!timer.hasPassed((long) (float) delay.getCurrentValue())) {
            return;
        }
        if (eatingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (inAirPause.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        if (!hasObsidian()) {
            return;
        }

        placeProgress = 0;
        placed.clear();
        BlockPos player = new BlockPos(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ());
        List<BlockPos> candidates = new ArrayList<>();
        Direction[] sides = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

        if (face.getCurrentValue()) {
            for (Direction direction : sides) {
                addCandidate(candidates, player.offset(direction).up());
            }
        }
        if (bevelCev.getCurrentValue()) {
            for (Direction direction : sides) {
                addCandidate(candidates, player.offset(direction).up(2));
            }
        }

        for (BlockPos cell : candidates) {
            if (placeProgress >= (int) (float) blocksPer.getCurrentValue()) {
                break;
            }
            if (BlockPlace.hasCrystal(cell) && breakCrystal.getCurrentValue()) {
                CombatUtil.attackCrystal(cell, rotate.getCurrentValue(), eatingPause.getCurrentValue());
                if (BlockPlace.hasCrystal(cell)) {
                    continue;
                }
            }
            placeObsidian(cell);
        }
    }

    private void addCandidate(List<BlockPos> candidates, BlockPos cell) {
        boolean occupiedByCrystal = BlockPlace.hasCrystal(cell);
        boolean crystalBase = BlockPlace.getBlock(cell.down()) == Blocks.OBSIDIAN;
        if ((occupiedByCrystal || crystalBase && BlockPlace.canReplace(cell)) && !candidates.contains(cell)) {
            candidates.add(cell);
        }
    }

    private boolean hasObsidian() {
        return InventorySwitch.findBlock(Blocks.OBSIDIAN) >= 0
                || InventorySwitch.findBlockContainerSlot(Blocks.OBSIDIAN) >= 0;
    }

    private boolean placeObsidian(BlockPos pos) {
        if (placed.contains(pos) || placeProgress >= (int) (float) blocksPer.getCurrentValue()) {
            return false;
        }
        if (!BlockPlace.canReplace(pos) || BlockPlace.hasEntity(pos, false)) {
            return false;
        }
        int hotbar = InventorySwitch.findBlock(Blocks.OBSIDIAN);
        boolean success;
        if (hotbar >= 0) {
            int old = mc.player.inventory.currentItem;
            boolean swapped = hotbar != old;
            if (swapped) {
                InventorySwitch.switchToSlot(hotbar);
            }
            try {
                success = InventorySwitch.isHolding(Blocks.OBSIDIAN.asItem())
                        && BlockPlace.tryPlace(pos, rotate.getCurrentValue(), 6.0D, false);
            } finally {
                if (swapped) {
                    InventorySwitch.switchToSlot(old);
                }
            }
        } else {
            int container = InventorySwitch.findBlockContainerSlot(Blocks.OBSIDIAN);
            if (container < 9 || container > 44 || !InventorySwitch.canSwapInventory() || InventorySwitch.isSwapPending()) {
                return false;
            }
            int selected = mc.player.inventory.currentItem;
            InventorySwitch.silentSwap(container, selected);
            if (!InventorySwitch.isSwapPending() || !InventorySwitch.isHolding(Blocks.OBSIDIAN.asItem())) {
                if (InventorySwitch.isSwapPending()) {
                    InventorySwitch.swapBack();
                }
                return false;
            }
            try {
                success = InventorySwitch.isHolding(Blocks.OBSIDIAN.asItem())
                        && BlockPlace.tryPlace(pos, rotate.getCurrentValue(), 6.0D, false);
            } finally {
                InventorySwitch.swapBack();
            }
        }
        if (success) {
            placed.add(pos);
            placeProgress++;
            timer.reset();
        }
        return success;
    }
}
