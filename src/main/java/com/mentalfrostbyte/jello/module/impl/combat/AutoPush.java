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
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * AutoPush: shoves a boxed-in enemy out of their hole with a piston fired by a redstone block.
 *
 * <p>Port of Alien's {@code AutoPush}. The multi-branch search (three offset rings, head-space check, power-first
 * ordering) is condensed to the core case: place the piston beside the target facing them, then fire it. The
 * piston's facing in 1.16.5 is derived from the placer's horizontal look, so a silent rotation aims the yaw
 * before the click and {@code clickBlock} is issued without an extra rotation.</p>
 */
public class AutoPush extends Module {

    public static AutoPush instance;

    private final BooleanSetting rotate;
    private final BooleanSetting selfGround;
    private final BooleanSetting onlyGround;
    private final BooleanSetting usingPause;
    private final BooleanSetting autoDisable;
    private final BooleanSetting mine;
    private final NumberSetting<Float> updateDelay;
    private final NumberSetting<Float> range;
    private final NumberSetting<Float> placeRange;

    private final Chronometer timer = new Chronometer(1_000_000L);

    public AutoPush() {
        super(ModuleCategory.COMBAT, "AutoPush", "Pushes enemies out of holes with pistons");

        registerSetting(rotate = new BooleanSetting("Rotation", "Silent rotate to aim the piston", true));
        registerSetting(selfGround = new BooleanSetting("SelfGround", "Only work while standing on ground", true));
        registerSetting(onlyGround = new BooleanSetting("OnlyGround", "Only push grounded enemies", false));
        registerSetting(usingPause = new BooleanSetting("EatingPause", "Pause while using an item", true));
        registerSetting(autoDisable = new BooleanSetting("AutoDisable", "Turn off when out of materials", true));
        registerSetting(mine = new BooleanSetting("Mine", "Packet-mine the redstone block after firing", true));
        registerSetting(updateDelay = new NumberSetting<>("Delay", "Milliseconds between attempts", 100.0F, 0.0F, 1000.0F, 1.0F));
        registerSetting(range = new NumberSetting<>("Range", "Enemy search range", 5.0F, 0.0F, 6.0F, 0.1F));
        registerSetting(placeRange = new NumberSetting<>("PlaceRange", "Place reach", 5.0F, 0.0F, 6.0F, 0.1F));

        instance = this;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (mc.player == null || mc.world == null) {
            return;
        }
        if (!timer.hasPassed((long) (float) updateDelay.getCurrentValue())) {
            return;
        }
        if (selfGround.getCurrentValue() && !mc.player.isOnGround()) {
            return;
        }
        if (findItem(Blocks.REDSTONE_BLOCK.asItem()) == -1 || findItem(Blocks.PISTON.asItem()) == -1) {
            if (autoDisable.getCurrentValue()) {
                this.setEnabled(false);
            }
            return;
        }
        if (usingPause.getCurrentValue() && mc.player.isHandActive()) {
            return;
        }

        for (PlayerEntity enemy : CombatUtil.getEnemies(range.getCurrentValue())) {
            if (onlyGround.getCurrentValue() && !enemy.isOnGround()) {
                continue;
            }
            if (!isBoxedIn(enemy)) {
                continue;
            }
            BlockPos feet = new BlockPos(enemy.getPosX(), enemy.getPosY(), enemy.getPosZ());
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos pistonPos = feet.offset(direction);
                if (tryPush(pistonPos, direction.getOpposite())) {
                    timer.reset();
                    return;
                }
            }
        }
    }

    private boolean tryPush(BlockPos pistonPos, Direction facing) {
        if (!mc.world.getBlockState(pistonPos.offset(facing)).isAir()) {
            return false;
        }
        if (!BlockPlace.canReplace(pistonPos)) {
            return false;
        }
        Direction side = BlockPlace.getPlaceSide(pistonPos, placeRange.getCurrentValue());
        if (side == null) {
            return false;
        }

        BlockPos powerPos = null;
        for (Direction d : Direction.values()) {
            if (d == facing) {
                continue;
            }
            BlockPos candidate = pistonPos.offset(d);
            if (BlockPlace.canReplace(candidate)
                    && BlockPlace.getPlaceSide(candidate, placeRange.getCurrentValue()) != null) {
                powerPos = candidate;
                break;
            }
        }
        if (powerPos == null) {
            return false;
        }

        int pistonSlot = findItem(Blocks.PISTON.asItem());
        int powerSlot = findItem(Blocks.REDSTONE_BLOCK.asItem());
        if (pistonSlot == -1 || powerSlot == -1) {
            return false;
        }

        int old = mc.player.inventory.currentItem;
        if (rotate.getCurrentValue()) {
            Rotations.look(yawOf(facing), 0.0F);
        }
        InventorySwitch.switchToSlot(pistonSlot);
        BlockPlace.clickBlock(pistonPos.offset(side), side.getOpposite(), false, Hand.MAIN_HAND);

        Direction powerSide = BlockPlace.getPlaceSide(powerPos, placeRange.getCurrentValue());
        if (powerSide != null) {
            InventorySwitch.switchToSlot(powerSlot);
            BlockPlace.clickBlock(powerPos.offset(powerSide), powerSide.getOpposite(), false, Hand.MAIN_HAND);
            if (mine.getCurrentValue()) {
                com.mentalfrostbyte.jello.module.impl.player.PacketMine.instance.mine(powerPos);
            }
        }

        InventorySwitch.switchToSlot(old);
        return true;
    }

    /** At least one horizontal neighbour of the target's feet is solid. */
    private boolean isBoxedIn(PlayerEntity enemy) {
        BlockPos feet = new BlockPos(enemy.getPosX(), enemy.getPosY(), enemy.getPosZ());
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (mc.world.getBlockState(feet.offset(direction)).getMaterial().isSolid()) {
                return true;
            }
        }
        return false;
    }

    /** Horizontal yaw that makes a freshly placed piston face {@code direction}. */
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

    private int findItem(net.minecraft.item.Item item) {
        for (int i = 0; i < 9; i++) {
            if (mc.player.inventory.getStackInSlot(i).getItem() == item) {
                return i;
            }
        }
        return -1;
    }
}
