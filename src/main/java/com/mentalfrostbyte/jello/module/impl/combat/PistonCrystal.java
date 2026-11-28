package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.player.InventorySwitch;
import com.mentalfrostbyte.jello.util.game.player.Rotations;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.block.Blocks;
import net.minecraft.block.DirectionalBlock;
import net.minecraft.block.PistonBlock;
import net.minecraft.client.entity.player.AbstractClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * PistonCrystal: staged piston-crystal combo — place a piston aimed at the target, fire it with a redstone
 * block, put a crystal in the pushed cell, then light it.
 *
 * <p>Port of Alien's {@code PistonCrystal}. The candidate search (three rings of piston placements per facing,
 * distance-ranked) and the four-stage timeline are preserved. Two Alien-only knobs are dropped: the 1.8
 * low-version yaw branch and the {@code Placement.Strict} fire check, neither applicable to a pure 1.16.5
 * server.</p>
 */
public class PistonCrystal extends Module {

    public static PistonCrystal instance;

    private final BooleanSetting rotate;
    private final BooleanSetting noEating;
    private final BooleanSetting eatingBreak;
    private final BooleanSetting fire;
    private final BooleanSetting onlyGround;
    private final BooleanSetting onlyStatic;
    private final NumberSetting<Float> placeRange;
    private final NumberSetting<Float> range;
    private final NumberSetting<Float> updateDelay;
    private final BooleanSetting instant;
    private final NumberSetting<Float> posUpdateDelay;
    private final NumberSetting<Float> stageSetting;
    private final NumberSetting<Float> pistonStage;
    private final NumberSetting<Float> pistonMaxStage;
    private final NumberSetting<Float> powerStage;
    private final NumberSetting<Float> powerMaxStage;
    private final NumberSetting<Float> crystalStage;
    private final NumberSetting<Float> crystalMaxStage;
    private final NumberSetting<Float> fireStage;
    private final NumberSetting<Float> fireMaxStage;

    private final Chronometer timer = new Chronometer(1_000_000L);
    private final Chronometer crystalTimer = new Chronometer(1_000_000L);

    private PlayerEntity target;
    private BlockPos bestPos;
    private BlockPos bestOPos;
    private Direction bestFacing;
    private double bestDistance = 100.0D;
    private boolean found;
    private int stage = 1;

    public PistonCrystal() {
        super(ModuleCategory.COMBAT, "PistonCrystal", "Piston-crystal combo");

        registerSetting(rotate = new BooleanSetting("Rotate", "Silent rotate while placing", false));
        registerSetting(noEating = new BooleanSetting("NoEating", "Pause while using an item", true));
        registerSetting(eatingBreak = new BooleanSetting("EatingBreak", "Break crystals while using an item", false));
        registerSetting(fire = new BooleanSetting("Fire", "Light the crystal with flint and steel", true));
        registerSetting(onlyGround = new BooleanSetting("SelfGround", "Only work while standing on ground", true));
        registerSetting(onlyStatic = new BooleanSetting("MovingPause", "Pause while moving", true));
        registerSetting(placeRange = new NumberSetting<>("PlaceRange", "Place reach", 5.0F, 1.0F, 8.0F, 0.1F));
        registerSetting(range = new NumberSetting<>("Range", "Target search range", 4.0F, 1.0F, 8.0F, 0.1F));
        registerSetting(updateDelay = new NumberSetting<>("PlaceDelay", "Milliseconds between stages", 0.0F, 0.0F, 500.0F, 1.0F));
        registerSetting(instant = new BooleanSetting("Instant", "Piston, crystal and power in one tick", true));
        registerSetting(posUpdateDelay = new NumberSetting<>("PosUpdateDelay", "Milliseconds before re-searching", 500.0F, 0.0F, 1000.0F, 1.0F));
        registerSetting(stageSetting = new NumberSetting<>("Stage", "Length of the stage loop", 4.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(pistonStage = new NumberSetting<>("PistonStage", "Stage that places the piston", 1.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(pistonMaxStage = new NumberSetting<>("PistonMaxStage", "Last piston stage", 1.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(powerStage = new NumberSetting<>("PowerStage", "Stage that fires the piston", 3.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(powerMaxStage = new NumberSetting<>("PowerMaxStage", "Last power stage", 3.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(crystalStage = new NumberSetting<>("CrystalStage", "Stage that places the crystal", 4.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(crystalMaxStage = new NumberSetting<>("CrystalMaxStage", "Last crystal stage", 4.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(fireStage = new NumberSetting<>("FireStage", "Stage that lights the crystal", 2.0F, 1.0F, 10.0F, 1.0F));
        registerSetting(fireMaxStage = new NumberSetting<>("FireMaxStage", "Last fire stage", 2.0F, 1.0F, 10.0F, 1.0F));

        instance = this;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null) {
            return;
        }
        target = CombatUtil.getClosestEnemy(range.getCurrentValue());
        if (target == null) {
            return;
        }
        if (noEating.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }
        if (onlyStatic.getCurrentValue() && isMoving()) {
            return;
        }
        if (onlyGround.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        if (findItem(Blocks.REDSTONE_BLOCK.asItem()) == -1 || findPiston() == -1
                || findItem(Items.END_CRYSTAL) == -1) {
            return;
        }

        BlockPos feet = new BlockPos(target.getPosX(), target.getPosY(), target.getPosZ());

        if (!mc.player.isHandActive() || eatingBreak.getCurrentValue()) {
            for (int h = 0; h <= 2; h++) {
                BlockPos here = feet.up(h);
                if (hasCrystalAt(here)) {
                    CombatUtil.attackCrystal(here, rotate.getCurrentValue(), true);
                }
            }
        }

        if (crystalTimer.hasPassed((long) (float) posUpdateDelay.getCurrentValue())) {
            stage = 0;
            bestDistance = 100.0D;
            found = false;
            searchBest(feet.up(2));
            searchBest(feet.up());
        }
        if (!timer.hasPassed((long) (float) updateDelay.getCurrentValue())) {
            return;
        }
        if (found && bestPos != null) {
            timer.reset();
            if (this.instant.getCurrentValue()) {
                this.doInstant(bestPos, bestFacing, bestOPos);
            } else {
                doPistonAura(bestPos, bestFacing, bestOPos);
            }
        }
    }

    /**
     * The whole trap in one tick: piston on the empty cell, crystal in front of it, redstone block to extend the
     * piston. The server resolves the three clicks in packet order, then the piston pushes the crystal into the
     * target cell on the same tick it powers up. The staged path stays available as a fallback for servers that
     * reject bursts, but there is no reason to wait two ticks per step by default.
     */
    private void doInstant(BlockPos pos, Direction facing, BlockPos oPos) {
        int piston = findPiston();
        int crystal = findItem(Items.END_CRYSTAL);

        if (mc.world.getBlockState(pos).isAir() && piston != -1
                && BlockPlace.canPlace(pos, placeRange.getCurrentValue(), true)) {
            Direction side = BlockPlace.getPlaceSide(pos);
            if (side != null) {
                int old = mc.player.inventory.currentItem;
                if (rotate.getCurrentValue()) {
                    Rotations.look(yawOf(facing), 0.0F);
                }
                InventorySwitch.switchToSlot(piston);
                BlockPlace.place(pos, false);
                InventorySwitch.switchToSlot(old);
            }
        }

        BlockPos crystalPos = oPos.offset(facing);
        if (crystal != -1 && BlockPlace.canPlaceCrystal(crystalPos)) {
            int old = mc.player.inventory.currentItem;
            InventorySwitch.switchToSlot(crystal);
            BlockPlace.placeCrystal(crystalPos, true);
            InventorySwitch.switchToSlot(old);
        }

        this.doRedStone(pos, facing, crystalPos);
    }

    private void doPistonAura(BlockPos pos, Direction facing, BlockPos oPos) {
        stage++;
        if (stage > (int) (float) stageSetting.getCurrentValue()) {
            stage = 1;
        }
        boolean inPiston = stage >= (int) (float) pistonStage.getCurrentValue() && stage <= (int) (float) pistonMaxStage.getCurrentValue();
        boolean inPower = stage >= (int) (float) powerStage.getCurrentValue() && stage <= (int) (float) powerMaxStage.getCurrentValue();
        boolean inCrystal = stage >= (int) (float) crystalStage.getCurrentValue() && stage <= (int) (float) crystalMaxStage.getCurrentValue();
        boolean inFire = stage >= (int) (float) fireStage.getCurrentValue() && stage <= (int) (float) fireMaxStage.getCurrentValue();

        if (mc.world.getBlockState(pos).isAir()) {
            if (!BlockPlace.canPlace(pos, placeRange.getCurrentValue(), true)) {
                return;
            }
            if (!inPiston) {
                return;
            }
            Direction side = BlockPlace.getPlaceSide(pos);
            if (side == null) {
                return;
            }
            int old = mc.player.inventory.currentItem;
            int piston = findPiston();
            if (rotate.getCurrentValue()) {
                Rotations.look(yawOf(facing), 0.0F);
            }
            InventorySwitch.switchToSlot(piston);
            BlockPlace.place(pos, false);
            InventorySwitch.switchToSlot(old);
        }

        if (inPower) {
            doRedStone(pos, facing, oPos.offset(facing));
        }
        if (inCrystal) {
            placeCrystal(oPos, facing);
        }
        if (inFire) {
            doFire(oPos, facing);
        }
    }

    private void placeCrystal(BlockPos pos, Direction facing) {
        BlockPos crystalPos = pos.offset(facing);
        if (!BlockPlace.canPlaceCrystal(crystalPos)) {
            return;
        }
        int crystal = findItem(Items.END_CRYSTAL);
        if (crystal == -1) {
            return;
        }
        int old = mc.player.inventory.currentItem;
        InventorySwitch.switchToSlot(crystal);
        BlockPlace.placeCrystal(crystalPos, true);
        InventorySwitch.switchToSlot(old);
    }

    /** Redstone block beside the piston, avoiding the crystal cell and the piston's own push face. */
    private void doRedStone(BlockPos pos, Direction facing, BlockPos crystalPos) {
        if (!mc.world.getBlockState(pos.offset(facing, -1)).isAir()) {
            return;
        }
        for (Direction d : Direction.values()) {
            if (mc.world.getBlockState(pos.offset(d)).getBlock() == Blocks.REDSTONE_BLOCK) {
                return;
            }
        }
        int power = findItem(Blocks.REDSTONE_BLOCK.asItem());
        if (power == -1) {
            return;
        }
        int old = mc.player.inventory.currentItem;

        for (Direction d : Direction.values()) {
            if (d == facing.getOpposite()) {
                continue;
            }
            BlockPos candidate = pos.offset(d);
            if (candidate.equals(crystalPos)) {
                continue;
            }
            if (!BlockPlace.canPlace(candidate, placeRange.getCurrentValue())) {
                continue;
            }
            InventorySwitch.switchToSlot(power);
            BlockPlace.place(candidate, rotate.getCurrentValue());
            InventorySwitch.switchToSlot(old);
            return;
        }
    }

    private void doFire(BlockPos pos, Direction facing) {
        if (!fire.getCurrentValue()) {
            return;
        }
        int flint = findItem(Items.FLINT_AND_STEEL);
        if (flint == -1) {
            return;
        }
        int[] xOffset = {0, facing.getZOffset(), -facing.getZOffset()};
        int[] yOffset = {0, 1};
        int[] zOffset = {0, facing.getXOffset(), -facing.getXOffset()};
        for (int x : xOffset) {
            for (int y : yOffset) {
                for (int z : zOffset) {
                    if (mc.world.getBlockState(pos.add(x, y, z)).getBlock() == Blocks.FIRE) {
                        return;
                    }
                }
            }
        }
        for (int x : xOffset) {
            for (int y : yOffset) {
                for (int z : zOffset) {
                    BlockPos candidate = pos.add(x, y, z);
                    if (!canFire(candidate)) {
                        continue;
                    }
                    int old = mc.player.inventory.currentItem;
                    InventorySwitch.switchToSlot(flint);
                    BlockPlace.clickBlock(candidate.down(), Direction.UP, rotate.getCurrentValue(), Hand.MAIN_HAND);
                    InventorySwitch.switchToSlot(old);
                    return;
                }
            }
        }
    }

    private boolean canFire(BlockPos pos) {
        if (BlockPlace.canReplace(pos.down())) {
            return false;
        }
        if (!mc.world.getBlockState(pos).isAir()) {
            return false;
        }
        return !mc.world.getBlockState(pos.down()).isAir();
    }

    private void searchBest(BlockPos pos) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            searchFrom(pos, direction);
        }
    }

    private void searchFrom(BlockPos pos, Direction i) {
        if (!BlockPlace.canPlaceCrystal(pos.offset(i)) && !hasCrystalAt(pos.offset(i))) {
            return;
        }
        int offsetX = pos.offset(i).getX() - pos.getX();
        int offsetZ = pos.offset(i).getZ() - pos.getZ();

        consider(pos.offset(i, 3), i, pos);
        consider(pos.offset(i, 3).up(), i, pos);
        consider(pos.offset(i, 3).add(offsetZ, 0, offsetX), i, pos);
        consider(pos.offset(i, 3).add(-offsetZ, 0, -offsetX), i, pos);
        consider(pos.offset(i, 3).add(offsetZ, 1, offsetX), i, pos);
        consider(pos.offset(i, 3).add(-offsetZ, 1, -offsetX), i, pos);

        consider(pos.offset(i, 2), i, pos);
        consider(pos.offset(i, 2).up(), i, pos);
        consider(pos.offset(i, 2).add(offsetZ, 0, offsetX), i, pos);
        consider(pos.offset(i, 2).add(-offsetZ, 0, -offsetX), i, pos);
        consider(pos.offset(i, 2).add(offsetZ, 1, offsetX), i, pos);
        consider(pos.offset(i, 2).add(-offsetZ, 1, -offsetX), i, pos);
    }

    private void consider(BlockPos pos, Direction facing, BlockPos oPos) {
        if (!BlockPlace.canPlace(pos, placeRange.getCurrentValue(), true) && !isPiston(pos, facing)) {
            return;
        }
        if (!mc.world.getBlockState(pos.offset(facing, -1)).isAir()) {
            return;
        }
        if (!BlockPlace.canPlace(pos, placeRange.getCurrentValue(), true) && !isPiston(pos, facing)) {
            return;
        }
        Vector3d eye = mc.player.getEyePosition(1.0F);
        double distance = MathHelper.sqrt(eye.squareDistanceTo(
                new Vector3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)));
        if (!(distance < bestDistance || bestPos == null)) {
            return;
        }
        bestPos = pos;
        bestOPos = oPos;
        bestFacing = facing;
        bestDistance = distance;
        found = true;
        crystalTimer.reset();
    }

    private boolean isPiston(BlockPos pos, Direction facing) {
        if (!(mc.world.getBlockState(pos).getBlock() instanceof PistonBlock)) {
            return false;
        }
        Direction pistonFacing = mc.world.getBlockState(pos).get(DirectionalBlock.FACING);
        return pistonFacing.getOpposite() == facing && mc.world.getBlockState(pos.offset(facing, -1)).isAir();
    }

    private boolean hasCrystalAt(BlockPos pos) {
        return !BlockPlace.getCrystals(pos).isEmpty();
    }

    private boolean isMoving() {
        return Math.abs(mc.player.getMotion().x) > 0.005D || Math.abs(mc.player.getMotion().z) > 0.005D;
    }

    private static float yawOf(Direction direction) {
        switch (direction) {
            case EAST:
                return -90.0F;
            case WEST:
                return 90.0F;
            case NORTH:
                return 180.0F;
            case SOUTH:
                return 0.0F;
            default:
                return 0.0F;
        }
    }

    private int findPiston() {
        for (int i = 0; i < 9; i++) {
            if (mc.player.inventory.getStackInSlot(i).getItem() == Blocks.PISTON.asItem()) {
                return i;
            }
        }
        return -1;
    }

    private int findItem(net.minecraft.item.Item item) {
        for (int i = 0; i < 9; i++) {
            if (mc.player.inventory.getStackInSlot(i).getItem() == item) {
                return i;
            }
        }
        return -1;
    }
}
