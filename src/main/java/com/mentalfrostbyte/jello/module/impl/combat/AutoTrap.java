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
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;

/**
 * Traps the enemy in obsidian: legs, chest ring, head cap, anti-step and the surrounding cells.
 *
 * <p>Port of Alien's {@code AutoTrap}. The {@code HeadMode} (anchor / web / concrete) selection is collapsed to
 * obsidian; the helper-face fallback and the {@code Extend} recursion are kept.</p>
 */
public class AutoTrap extends Module {

    public static AutoTrap instance;

    public PlayerEntity target;

    private final NumberSetting<Float> delay;
    private final NumberSetting<Float> placeRange;
    private final NumberSetting<Float> blocksPer;
    private final NumberSetting<Float> range;
    private final BooleanSetting multi;
    private final BooleanSetting rotate;
    private final BooleanSetting autoDisable;
    private final BooleanSetting helper;
    private final BooleanSetting extend;
    private final BooleanSetting antiStep;
    private final BooleanSetting head;
    private final BooleanSetting headExtend;
    private final BooleanSetting chestUp;
    private final BooleanSetting chest;
    private final BooleanSetting onlyGround;
    private final BooleanSetting legs;
    private final BooleanSetting down;
    private final BooleanSetting breakCrystal;
    private final BooleanSetting usingPause;
    private final BooleanSetting selfGround;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private final List<BlockPos> trapList = new ArrayList<BlockPos>();
    private final List<BlockPos> placeList = new ArrayList<BlockPos>();
    private int progress;
    /** Every cell this trap pass has tried to fill, so the bar can show how much of the cage is done. */
    private final List<BlockPos> planned = new ArrayList<BlockPos>();
    private BlockPos lastTrapPos;

    public AutoTrap() {
        super(ModuleCategory.COMBAT, "AutoTrap", "Traps the enemy in obsidian");

        registerSetting(delay = new NumberSetting<>("Delay", "Milliseconds between batches", 100.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(placeRange = new NumberSetting<>("PlaceRange", "Maximum placement distance", 4.0F, 1.0F, 6.0F, 0.1F));
        registerSetting(blocksPer = new NumberSetting<>("BlocksPer", "Blocks placed per batch", 1.0F, 1.0F, 8.0F, 1.0F));
        registerSetting(range = new NumberSetting<>("Range", "Target search radius", 5.0F, 1.0F, 8.0F, 0.1F));
        registerSetting(multi = new BooleanSetting("Multi", "Trap every enemy in range, not just the closest", false));
        registerSetting(rotate = new BooleanSetting("Rotate", "Send a rotation packet before placing", true));
        registerSetting(autoDisable = new BooleanSetting("AutoDisable", "Turn off when no target is found", true));
        registerSetting(helper = new BooleanSetting("Helper", "Fall back to a reachable neighbour when the cell is unreachable", true));
        registerSetting(extend = new BooleanSetting("Extend", "Also trap the neighbours holding a crystal", true));
        registerSetting(antiStep = new BooleanSetting("AntiStep", "Cap the cell above the head to stop stepping out", false));
        registerSetting(head = new BooleanSetting("Head", "Cap directly above the head", true));
        registerSetting(headExtend = new BooleanSetting("HeadExtend", "Cap the head cells of the surrounding columns", true));
        registerSetting(chestUp = new BooleanSetting("ChestUp", "Cap the cells above the chest ring", true));
        registerSetting(chest = new BooleanSetting("Chest", "Chest-height ring", true));
        registerSetting(onlyGround = new BooleanSetting("OnlyGround", "Only the chest ring, and only when the target is grounded", false));
        registerSetting(legs = new BooleanSetting("Legs", "Leg-height ring", false));
        registerSetting(down = new BooleanSetting("Down", "Block under the target", false));
        registerSetting(breakCrystal = new BooleanSetting("Break", "Break crystals in the way", true));
        registerSetting(usingPause = new BooleanSetting("UsingPause", "Pause while using an item", true));
        registerSetting(selfGround = new BooleanSetting("SelfGround", "Only work while you are grounded", true));

        instance = this;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null) {
            return;
        }
        trapList.clear();
        placeList.clear();
        progress = 0;
        if (target != null && !target.isAlive()) {
            target = null;
            planned.clear();
        }

        if (selfGround.getCurrentValue() && !mc.player.isOnGround()) {
            target = null;
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            target = null;
            return;
        }
        if (!timer.hasPassed((long) (float) delay.getCurrentValue())) {
            return;
        }

        if (!multi.getCurrentValue()) {
            target = CombatUtil.getClosestEnemy((float) range.getCurrentValue());
            if (target == null) {
                if (autoDisable.getCurrentValue()) {
                    this.setEnabled(false);
                }
                return;
            }
            doTrap(new BlockPos(target.getPosX(), target.getPosY(), target.getPosZ()));
        } else {
            boolean found = false;
            for (PlayerEntity player : CombatUtil.getEnemies((float) range.getCurrentValue())) {
                found = true;
                target = player;
                doTrap(new BlockPos(player.getPosX(), player.getPosY(), player.getPosZ()));
            }
            if (!found) {
                if (autoDisable.getCurrentValue()) {
                    this.setEnabled(false);
                }
                target = null;
            }
        }
    }

    /** Cells this trap pass planned, used by the 2D HUD bar. */
    public int plannedCells() {
        return this.planned.size();
    }

    /** Planned cells that are already solid. */
    public int filledCells() {
        if (mc.world == null) {
            return 0;
        }
        int filled = 0;
        for (BlockPos pos : this.planned) {
            if (!BlockPlace.canReplace(pos)) {
                filled++;
            }
        }
        return filled;
    }

    public float cageProgress() {
        int total = this.planned.size();
        return total == 0 ? 0.0F : (float) this.filledCells() / (float) total;
    }

    private void doTrap(BlockPos pos) {
        if (pos == null || trapList.contains(pos)) {
            return;
        }
        if (lastTrapPos == null || !lastTrapPos.equals(pos)) {
            planned.clear();
            lastTrapPos = pos;
        }
        trapList.add(pos);

        if (legs.getCurrentValue()) {
            for (Direction direction : Direction.values()) {
                if (direction == Direction.DOWN || direction == Direction.UP) {
                    continue;
                }
                tryPlace(pos.offset(direction));
            }
        }
        if (headExtend.getCurrentValue()) {
            for (int x : new int[]{1, 0, -1}) {
                for (int z : new int[]{1, 0, -1}) {
                    BlockPos column = pos.add(x, 0, z);
                    if (crystalHere(column)) {
                        tryPlace(column.up(2));
                    }
                }
            }
        }
        if (head.getCurrentValue()) {
            tryPlace(pos.up(2));
        }
        if (antiStep.getCurrentValue()) {
            tryPlace(pos.up(3));
        }
        if (down.getCurrentValue()) {
            tryPlace(pos.down());
        }
        if (chestUp.getCurrentValue()) {
            for (Direction direction : Direction.values()) {
                if (direction == Direction.DOWN || direction == Direction.UP) {
                    continue;
                }
                tryPlace(pos.offset(direction).up(2));
            }
        }
        if (chest.getCurrentValue() && (!onlyGround.getCurrentValue() || target == null || target.isOnGround())) {
            for (Direction direction : Direction.values()) {
                if (direction == Direction.DOWN || direction == Direction.UP) {
                    continue;
                }
                tryPlace(pos.offset(direction).up());
            }
        }
        if (extend.getCurrentValue()) {
            for (int x : new int[]{1, 0, -1}) {
                for (int z : new int[]{1, 0, -1}) {
                    BlockPos neighbour = pos.add(x, 0, z);
                    if (crystalHere(neighbour) || PacketMine.instance.isMining(neighbour)) {
                        doTrap(neighbour);
                    }
                }
            }
        }
    }

    private void tryPlace(BlockPos targetPos) {
        if (targetPos == null || placeList.contains(targetPos)) {
            return;
        }
        if (!planned.contains(targetPos)) {
            planned.add(targetPos);
        }
        if (progress >= (int) (float) blocksPer.getCurrentValue()) {
            return;
        }

        BlockPos pos = targetPos;
        if (!BlockPlace.canPlace(pos, 6.0D, breakCrystal.getCurrentValue())) {
            BlockPos helperPos = getHelper(pos);
            if (helperPos == null || placeList.contains(helperPos)) {
                return;
            }
            pos = helperPos;
        }

        double distance = mc.player.getEyePosition(1.0F).distanceTo(BlockPlace.center(pos));
        if (distance > placeRange.getCurrentValue()) {
            return;
        }
        int slot = InventorySwitch.findBlock(Blocks.OBSIDIAN);
        if (slot == -1) {
            return;
        }

        placeList.add(pos);
        if (breakCrystal.getCurrentValue()) {
            CombatUtil.attackCrystal(pos, rotate.getCurrentValue(), usingPause.getCurrentValue());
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

    /** Nearest neighbour of {@code pos} that can be clicked to place into {@code pos}. */
    private BlockPos getHelper(BlockPos pos) {
        if (!helper.getCurrentValue()) {
            return null;
        }
        for (Direction direction : Direction.values()) {
            if (PacketMine.instance.isMining(pos.offset(direction))) {
                continue;
            }
            if (BlockPlace.canPlace(pos.offset(direction), (float) placeRange.getCurrentValue(), breakCrystal.getCurrentValue())) {
                return pos.offset(direction);
            }
        }
        return null;
    }

    private boolean crystalHere(BlockPos pos) {
        for (EnderCrystalEntity crystal : BlockPlace.getCrystals(pos)) {
            if (crystal.isAlive()) {
                return true;
            }
        }
        return false;
    }
}
