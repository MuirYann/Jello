package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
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

    @Override
    public void onDisable() {
        resetState();
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) {
        resetState();
    }

    private void resetState() {
        target = null;
        trapList.clear();
        placeList.clear();
        planned.clear();
        lastTrapPos = null;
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
            target = findTarget();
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
                if (!isTrapTarget(player)) {
                    continue;
                }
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

    private PlayerEntity findTarget() {
        PlayerEntity best = null;
        for (PlayerEntity player : CombatUtil.getEnemies((float) range.getCurrentValue())) {
            if (isTrapTarget(player) && (best == null || mc.player.getDistanceSq(player) < mc.player.getDistanceSq(best))) {
                best = player;
            }
        }
        return best;
    }

    private boolean isTrapTarget(PlayerEntity player) {
        return player != null && player.isAlive() && !player.isSpectator() && !player.isCreative()
                && CombatUtil.isValid(player, range.getCurrentValue());
    }


    public int plannedCells() {
        return this.planned.size();
    }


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
        if (pos == null) {
            return;
        }
        if (lastTrapPos == null || !lastTrapPos.equals(pos)) {
            planned.clear();
            lastTrapPos = pos.toImmutable();
        }
        doTrapRecursive(pos, lastTrapPos, 0);
    }

    private void doTrapRecursive(BlockPos pos, BlockPos root, int depth) {
        if (pos == null || depth > 1 || trapList.contains(pos) || trapList.size() >= 9
                || Math.abs(pos.getX() - root.getX()) > 1 || Math.abs(pos.getZ() - root.getZ()) > 1
                || progress >= (int) (float) blocksPer.getCurrentValue()) {
            return;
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
                    if (crystalHere(neighbour) || isMining(neighbour)) {
                        doTrapRecursive(neighbour, root, depth + 1);
                    }
                }
            }
        }
    }

    private boolean tryPlace(BlockPos targetPos) {
        if (targetPos == null || placeList.contains(targetPos)
                || lastTrapPos != null && (Math.abs(targetPos.getX() - lastTrapPos.getX()) > 1
                || Math.abs(targetPos.getZ() - lastTrapPos.getZ()) > 1)) {
            return false;
        }
        if (!planned.contains(targetPos)) {
            planned.add(targetPos);
        }
        if (progress >= (int) (float) blocksPer.getCurrentValue()) {
            return false;
        }
        if (!BlockPlace.canReplace(targetPos) || BlockPlace.hasEntity(targetPos, true)) {
            return false;
        }

        if (breakCrystal.getCurrentValue() && crystalHere(targetPos)) {
            CombatUtil.attackCrystal(targetPos, rotate.getCurrentValue(), usingPause.getCurrentValue());
            if (crystalHere(targetPos)) {
                return false;
            }
        }

        BlockPos placementPos = targetPos;
        if (!placeObsidian(placementPos)) {
            BlockPos helperPos = getHelper(targetPos);
            if (helperPos == null || placeList.contains(helperPos)) {
                return false;
            }
            placementPos = helperPos;
            if (breakCrystal.getCurrentValue() && crystalHere(placementPos)) {
                CombatUtil.attackCrystal(placementPos, rotate.getCurrentValue(), usingPause.getCurrentValue());
                if (crystalHere(placementPos)) {
                    return false;
                }
            }
            if (!BlockPlace.canReplace(placementPos) || BlockPlace.hasEntity(placementPos, false)
                    || !placeObsidian(placementPos)) {
                return false;
            }
        }

        placeList.add(targetPos);
        placeList.add(placementPos);
        progress++;
        timer.reset();
        return true;
    }

    private boolean placeObsidian(BlockPos pos) {
        int slot = InventorySwitch.findBlock(Blocks.OBSIDIAN);
        if (slot >= 0) {
            int old = mc.player.inventory.currentItem;
            boolean swapped = slot != old;
            if (swapped) {
                InventorySwitch.switchToSlot(slot);
            }
            try {
                return InventorySwitch.isHolding(Blocks.OBSIDIAN.asItem())
                        && BlockPlace.tryPlace(pos, rotate.getCurrentValue(), placeRange.getCurrentValue(), false);
            } finally {
                if (swapped) {
                    InventorySwitch.switchToSlot(old);
                }
            }
        }

        int container = InventorySwitch.findBlockContainerSlot(Blocks.OBSIDIAN);
        if (container < 9 || container > 44 || !InventorySwitch.canSwapInventory() || InventorySwitch.isSwapPending()) {
            return false;
        }
        int hotbar = mc.player.inventory.currentItem;
        InventorySwitch.silentSwap(container, hotbar);
        if (!InventorySwitch.isSwapPending() || !InventorySwitch.isHolding(Blocks.OBSIDIAN.asItem())) {
            if (InventorySwitch.isSwapPending()) {
                InventorySwitch.swapBack();
            }
            return false;
        }
        try {
            return BlockPlace.tryPlace(pos, rotate.getCurrentValue(), placeRange.getCurrentValue(), false);
        } finally {
            InventorySwitch.swapBack();
        }
    }

    private BlockPos getHelper(BlockPos pos) {
        if (!helper.getCurrentValue()) {
            return null;
        }
        for (Direction direction : Direction.values()) {
            BlockPos neighbour = pos.offset(direction);
            if (isMining(neighbour) || !BlockPlace.canReplace(neighbour)
                    || BlockPlace.hasEntity(neighbour, false)) {
                continue;
            }
            if (BlockPlace.getPlaceSide(neighbour, placeRange.getCurrentValue()) != null) {
                return neighbour;
            }
        }
        return null;
    }

    private boolean isMining(BlockPos pos) {
        return PacketMine.instance != null && PacketMine.instance.isMining(pos);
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
