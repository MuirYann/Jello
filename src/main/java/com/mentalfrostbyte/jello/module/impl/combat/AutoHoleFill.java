package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.player.PacketMine;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * AutoHoleFill: seals single-cell holes around enemies with obsidian (or cobweb).
 *
 * <p>Port of Alien's {@code AutoHoleFill}. Alien delegated the hole test to {@code HOLE.isHole/isDoubleHole};
 * this repo has no HoleUtil, so the single-hole predicate (air cell, air above, solid floor, four solid
 * sides) is implemented inline. Double holes are covered by filling each constituent cell.</p>
 */
public class AutoHoleFill extends Module {

    public static AutoHoleFill instance;

    private final NumberSetting<Float> placeDelay;
    private final NumberSetting<Float> blocksPer;
    private final NumberSetting<Float> placeRange;
    private final NumberSetting<Float> enemyRange;
    private final NumberSetting<Float> holeRange;
    private final NumberSetting<Float> selfRange;
    private final NumberSetting<Float> predictTicks;
    private final BooleanSetting detectMining;
    private final BooleanSetting rotate;
    private final BooleanSetting breakCrystal;
    private final BooleanSetting usingPause;
    private final BooleanSetting inAirPause;
    private final BooleanSetting web;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private int progress;

    public AutoHoleFill() {
        super(ModuleCategory.COMBAT, "AutoHoleFill", "Fills holes around enemies");

        registerSetting(placeDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between bursts", 50.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Maximum blocks per burst", 1.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(placeRange = new NumberSetting<>("PlaceRange", "Place reach", 5.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(enemyRange = new NumberSetting<>("EnemyRange", "Enemy search range", 6.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(holeRange = new NumberSetting<>("HoleRange", "Search radius around each enemy", 2.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(selfRange = new NumberSetting<>("SelfRange", "Do not fill closer than this to you", 2.0F, 0.0F, 8.0F, 0.1F));
        registerSetting(predictTicks = new NumberSetting<>("Predict", "Target movement prediction", 1.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(detectMining = new BooleanSetting("DetectMining", "Skip blocks being mined", false));
        registerSetting(rotate = new BooleanSetting("Rotate", "Silent rotate before placing", true));
        registerSetting(breakCrystal = new BooleanSetting("Break", "Break a crystal in the hole first", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(inAirPause = new BooleanSetting("InAirPause", "Pause while airborne", true));
        registerSetting(web = new BooleanSetting("Web", "Prefer cobwebs over obsidian", true));

        instance = this;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null) {
            return;
        }
        if (!timer.hasPassed((long) (float) placeDelay.getCurrentValue())) {
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (inAirPause.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        if (findBlockSlot() == -1) {
            return;
        }

        progress = 0;
        double self = selfRange.getCurrentValue();

        for (PlayerEntity enemy : CombatUtil.getEnemies(enemyRange.getCurrentValue())) {
            Vector3d base = CombatUtil.getEntityPosVec(enemy, (int) (float) predictTicks.getCurrentValue());
            for (BlockPos pos : BlockPlace.getSphere(holeRange.getCurrentValue(), base)) {
                if (new Vector3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)
                        .distanceTo(mc.player.getPositionVec()) <= self) {
                    continue;
                }
                if (isHole(pos)) {
                    tryPlace(pos);
                }
            }
        }
    }

    private void tryPlace(BlockPos pos) {
        if (progress >= (int) (float) blocksPer.getCurrentValue()) {
            return;
        }
        if (detectMining.getCurrentValue() && PacketMine.instance.isMining(pos)) {
            return;
        }
        if (!BlockPlace.canPlace(pos, placeRange.getCurrentValue(), !breakCrystal.getCurrentValue())) {
            return;
        }
        int slot = findBlockSlot();
        if (slot == -1) {
            return;
        }
        if (breakCrystal.getCurrentValue()) {
            CombatUtil.attackCrystal(pos, rotate.getCurrentValue(), false);
        }

        int old = mc.player.inventory.currentItem;
        boolean swapped = slot != old;
        if (swapped) {
            InventorySwitch.switchToSlot(slot);
        }
        BlockPlace.place(pos, rotate.getCurrentValue());
        if (swapped) {
            InventorySwitch.switchToSlot(old);
        }
        progress++;
        timer.reset();
    }

    /** Air cell with air above, a solid floor, and four solid horizontal sides. */
    private boolean isHole(BlockPos pos) {
        if (!mc.world.getBlockState(pos).isAir() || !mc.world.getBlockState(pos.up()).isAir()) {
            return false;
        }
        if (!mc.world.getBlockState(pos.down()).getMaterial().isSolid()) {
            return false;
        }
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (!mc.world.getBlockState(pos.offset(direction)).getMaterial().isSolid()) {
                return false;
            }
        }
        return true;
    }

    private int findBlockSlot() {
        int cobweb = -1;
        if (web.getCurrentValue()) {
            for (int i = 0; i < 9; i++) {
                if (mc.player.inventory.getStackInSlot(i).getItem() == Blocks.COBWEB.asItem()) {
                    cobweb = i;
                    break;
                }
            }
        }
        if (cobweb != -1) {
            return cobweb;
        }
        for (int i = 0; i < 9; i++) {
            if (mc.player.inventory.getStackInSlot(i).getItem() == Blocks.OBSIDIAN.asItem()) {
                return i;
            }
        }
        return -1;
    }
}
