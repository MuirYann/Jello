package com.mentalfrostbyte.jello.module.impl.combat;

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

/**
 * Crystal blocker: caps the cells around you where a crystal could be placed right now, before the enemy does.
 *
 * <p>Port of Alien's {@code Face / BevelCev} passes. The {@code Burrow / Feet} passes are intentionally absent:
 * they only add blocks while the position is being mined by {@code PacketMine}, and duplicating that mining
 * bookkeeping here is worse than useless.</p>
 */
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

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null) {
            return;
        }
        if (!timer.hasPassed((long) (float) delay.getCurrentValue())) {
            return;
        }
        if (eatingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        placeProgress = 0;
        placed.clear();

        BlockPos player = new BlockPos(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ());

        List<BlockPos> candidates = new ArrayList<BlockPos>();

        if (bevelCev.getCurrentValue()) {
            for (Direction direction : Direction.values()) {
                if (direction == Direction.DOWN) {
                    continue;
                }
                if (isBedrock(player.offset(direction).up())) {
                    continue;
                }
                BlockPos cell = player.offset(direction).up(2);
                if (crystalHere(cell) && !candidates.contains(cell)) {
                    candidates.add(cell);
                }
            }
        }

        if (face.getCurrentValue()) {
            for (double dx : OFFSET) {
                for (double dz : OFFSET) {
                    for (Direction direction : Direction.values()) {
                        BlockPos cell = new BlockPos(
                                mc.player.getPosX() + dx, mc.player.getPosY() + 0.5D, mc.player.getPosZ() + dz)
                                .offset(direction).up();
                        if (crystalHere(cell) && !candidates.contains(cell)) {
                            candidates.add(cell);
                        }
                    }
                }
            }
            for (Direction direction : Direction.values()) {
                if (direction == Direction.DOWN) {
                    continue;
                }
                if (isBedrock(player.offset(direction).up())) {
                    continue;
                }
                BlockPos cell = player.offset(direction).up(2);
                if (crystalHere(cell) && !candidates.contains(cell)) {
                    candidates.add(cell);
                }
            }
        }

        if (inAirPause.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        candidates.removeIf(cell -> !BlockPlace.clientCanPlace(cell, true));

        for (BlockPos cell : candidates) {
            if (breakCrystal.getCurrentValue() && crystalHere(cell)) {
                CombatUtil.attackCrystal(cell, rotate.getCurrentValue(), false);
            }
            if (BlockPlace.canPlace(cell, 6.0D, breakCrystal.getCurrentValue())) {
                tryPlaceObsidian(cell);
            }
        }
    }

    private void tryPlaceObsidian(BlockPos pos) {
        if (placed.contains(pos)) {
            return;
        }
        placed.add(pos);
        if (placeProgress >= (int) (float) blocksPer.getCurrentValue()) {
            return;
        }

        int hotbar = InventorySwitch.findBlock(Blocks.OBSIDIAN);
        if (hotbar != -1) {
            int old = mc.player.inventory.currentItem;
            boolean swapped = hotbar != old;
            if (swapped) {
                InventorySwitch.switchToSlot(hotbar);
            }
            BlockPlace.place(pos, rotate.getCurrentValue());
            if (swapped) {
                InventorySwitch.switchToSlot(old);
            }
        } else {
            int container = InventorySwitch.findBlockContainerSlot(Blocks.OBSIDIAN);
            if (container == -1) {
                return;
            }
            int hb = mc.player.inventory.currentItem;
            InventorySwitch.silentSwap(container, hb);
            BlockPlace.place(pos, rotate.getCurrentValue());
            InventorySwitch.swapBack();
        }

        placeProgress++;
        timer.reset();
    }

    private boolean crystalHere(BlockPos pos) {
        for (EnderCrystalEntity crystal : BlockPlace.getCrystals(pos)) {
            BlockPos crystalPos = new BlockPos(crystal.getPosX(), crystal.getPosY(), crystal.getPosZ());
            if (crystalPos.equals(pos)) {
                return true;
            }
        }
        return false;
    }

    private boolean isBedrock(BlockPos pos) {
        return BlockPlace.getBlock(pos) == Blocks.BEDROCK;
    }
}
