package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.util.game.player.Rotations;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.PistonBlock;
import net.minecraft.block.PistonHeadBlock;
import net.minecraft.block.DirectionalBlock;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Placement candidates shared only by the piston combat modules. */
final class PistonPlanHelper {
    private static final Direction[] HORIZONTAL = {
            Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    private PistonPlanHelper() {
    }

    static final class Plan {
        final BlockPos targetCell;
        final BlockPos pistonPos;
        final Direction facing;
        final Direction pistonSupport;
        final BlockPos powerPos;
        final Direction powerSupport;
        final BlockPos crystalPos;
        final boolean pistonExists;
        final boolean powerExists;

        Plan(BlockPos targetCell, BlockPos pistonPos, Direction facing, Direction pistonSupport,
             BlockPos powerPos, Direction powerSupport, BlockPos crystalPos,
             boolean pistonExists, boolean powerExists) {
            this.targetCell = targetCell.toImmutable();
            this.pistonPos = pistonPos.toImmutable();
            this.facing = facing;
            this.pistonSupport = pistonSupport;
            this.powerPos = powerPos.toImmutable();
            this.powerSupport = powerSupport;
            this.crystalPos = crystalPos == null ? null : crystalPos.toImmutable();
            this.pistonExists = pistonExists;
            this.powerExists = powerExists;
        }
    }

    static Plan findPushPlan(PlayerEntity target, double placeRange, boolean rotate) {
        if (target == null) return null;
        List<BlockPos> occupied = occupiedCells(target);
        List<Plan> candidates = new ArrayList<>();
        for (BlockPos cell : occupied) {
            for (Direction outward : HORIZONTAL) {
                BlockPos piston = cell.offset(outward);
                Direction facing = outward.getOpposite();
                boolean existing = isPiston(piston, facing);
                if (!existing && !canPistonPointAt(piston, facing, rotate)) continue;
                if (!BlockPlace.isAir(cell) && !BlockPlace.canReplace(cell)) continue;

                Direction support = existing ? null : placementSide(piston, placeRange);
                if (!existing && (support == null || !canPlaceBlock(piston, placeRange))) continue;
                Power power = findPower(piston, facing, null, placeRange, existing);
                if (power == null) continue;
                candidates.add(new Plan(cell, piston, facing, support, power.pos, power.support,
                        null, existing, power.existing));
            }
        }
        return nearest(candidates);
    }

    static Plan findCrystalPlan(PlayerEntity target, double placeRange, boolean rotate) {
        if (target == null) return null;
        List<Plan> candidates = new ArrayList<>();
        AxisAlignedBB box = target.getBoundingBox();
        int minX = MathHelper.floor(box.minX + 1.0E-5D);
        int maxX = MathHelper.floor(box.maxX - 1.0E-5D);
        int minZ = MathHelper.floor(box.minZ + 1.0E-5D);
        int maxZ = MathHelper.floor(box.maxZ - 1.0E-5D);
        int feetY = MathHelper.floor(box.minY + 1.0E-5D);

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                BlockPos targetCell = new BlockPos(x, feetY, z);
                for (Direction outward : HORIZONTAL) {
                    BlockPos base = targetCell.offset(outward);
                    Block block = BlockPlace.getBlock(base);
                    if (block != Blocks.OBSIDIAN && block != Blocks.BEDROCK) continue;
                    BlockPos crystal = base.up();
                    boolean crystalAlreadyThere = BlockPlace.hasCrystal(crystal);
                    if (!crystalAlreadyThere && !BlockPlace.canPlaceCrystal(crystal)) continue;
                    Vector3d eye = mcEye();
                    if (eye.distanceTo(BlockPlace.center(base)) > placeRange) continue;
                    if (BlockPlace.getClickSide(base) == null) continue;

                    BlockPos piston = crystal.offset(outward);
                    Direction facing = outward.getOpposite();
                    boolean existing = isPiston(piston, facing);
                    if (!existing && !canPistonPointAt(piston, facing, rotate)) continue;
                    Direction support = existing ? null : placementSide(piston, placeRange);
                    if (!existing && (support == null || !canPlaceBlock(piston, placeRange))) continue;
                    Power power = findPower(piston, facing, crystal, placeRange, existing);
                    if (power == null || power.existing && !crystalAlreadyThere) continue;
                    candidates.add(new Plan(targetCell, piston, facing, support, power.pos, power.support,
                            crystal, existing, power.existing));
                }
            }
        }
        return nearest(candidates);
    }

    static boolean isPiston(BlockPos pos, Direction facing) {
        if (pos == null || facing == null || !BlockPlace.validPos(pos)) return false;
        var state = BlockPlace.state(pos);
        if (!(state.getBlock() instanceof PistonBlock)) return false;
        return state.get(DirectionalBlock.FACING) == facing;
    }

    static boolean isPistonExtended(BlockPos pos, Direction facing) {
        if (pos == null || facing == null || !BlockPlace.validPos(pos)) return false;
        var state = BlockPlace.state(pos);
        if (state.getBlock() instanceof PistonBlock) {
            return state.get(DirectionalBlock.FACING) == facing && state.get(PistonBlock.EXTENDED);
        }
        BlockPos head = pos.offset(facing);
        if (!BlockPlace.validPos(head)) return false;
        Block block = BlockPlace.getBlock(head);
        if (block == Blocks.PISTON_HEAD) {
            return BlockPlace.state(head).get(PistonHeadBlock.FACING) == facing;
        }
        return block == Blocks.MOVING_PISTON;
    }

    static boolean hasPower(BlockPos piston, Direction facing) {
        for (Direction direction : Direction.values()) {
            if (direction == facing) continue;
            if (BlockPlace.getBlock(piston.offset(direction)) == Blocks.REDSTONE_BLOCK) return true;
        }
        return false;
    }

    static void aimForPiston(Direction facing) {
        // PistonBlock's placement state is the opposite of the direction the player is looking.
        Rotations.look(yawForLook(facing.getOpposite()), 0.0F);
    }

    static boolean canPistonPointAt(BlockPos pos, Direction facing, boolean rotate) {
        if (pos == null || facing == null || facing.getAxis().isVertical() || !BlockPlace.validPos(pos)) return false;
        Vector3d eye = mcEye();
        if (pistonFacingFromEntity(pos, eye.x, eye.y, eye.z) != facing) return false;
        if (rotate) return true;
        Direction look = directionFromRotation(Rotations.getServerYaw(), Rotations.getServerPitch());
        return look != null && look.getOpposite() == facing;
    }

    static Direction pistonFacingFromEntity(BlockPos pos, double eyeX, double eyeY, double eyeZ) {
        if (pos == null) return null;
        double dx = eyeX - (pos.getX() + 0.5D);
        double dy = eyeY - (pos.getY() + 0.5D);
        double dz = eyeZ - (pos.getZ() + 0.5D);
        return Direction.getFacingFromVector(dx, dy, dz).getOpposite();
    }

    static Direction pistonFacingFromRotation(float yaw, float pitch) {
        Direction look = directionFromRotation(yaw, pitch);
        return look == null ? null : look.getOpposite();
    }

    static float yawForLook(Direction look) {
        switch (look) {
            case EAST: return -90.0F;
            case WEST: return 90.0F;
            case NORTH: return 180.0F;
            case SOUTH:
            default: return 0.0F;
        }
    }

    private static Direction directionFromRotation(float yaw, float pitch) {
        if (pitch <= -45.0F) return Direction.UP;
        if (pitch >= 45.0F) return Direction.DOWN;
        int index = MathHelper.floor((double) (yaw / 90.0F + 0.5F)) & 3;
        switch (index) {
            case 0: return Direction.SOUTH;
            case 1: return Direction.WEST;
            case 2: return Direction.NORTH;
            default: return Direction.EAST;
        }
    }

    private static Direction placementSide(BlockPos pos, double range) {
        if (!BlockPlace.canReplace(pos)) return null;
        return BlockPlace.getPlaceSide(pos, range);
    }

    private static boolean canPlaceBlock(BlockPos pos, double range) {
        return BlockPlace.canPlace(pos, range, false);
    }

    private static Power findPower(BlockPos piston, Direction facing, BlockPos crystal,
                                    double range, boolean pistonExists) {
        List<Power> existing = new ArrayList<>();
        List<Power> placeable = new ArrayList<>();
        for (Direction direction : Direction.values()) {
            if (direction == facing) continue; // do not occupy the piston-head cell
            BlockPos pos = piston.offset(direction);
            if (crystal != null && (pos.equals(crystal) || pos.equals(crystal.down()))) continue;
            if (!BlockPlace.validPos(pos)) continue;
            if (BlockPlace.getBlock(pos) == Blocks.REDSTONE_BLOCK) {
                existing.add(new Power(pos, null, true));
                continue;
            }
            if (!BlockPlace.canReplace(pos) || BlockPlace.hasEntity(pos, false)) continue;
            Direction support = placementSide(pos, range);
            if (support == null && !pistonExists) {
                for (Direction side : Direction.values()) {
                    if (pos.offset(side).equals(piston)
                            && mcEye().distanceTo(BlockPlace.faceCenter(piston, side.getOpposite())) <= range) {
                        support = side;
                        break;
                    }
                }
            }
            if (support != null) placeable.add(new Power(pos, support, false));
        }
        Comparator<Power> byDistance = Comparator.comparingDouble(power -> mcEye().squareDistanceTo(BlockPlace.center(power.pos)));
        existing.sort(byDistance);
        placeable.sort(byDistance);
        if (!existing.isEmpty()) return existing.get(0);
        return placeable.isEmpty() ? null : placeable.get(0);
    }

    private static List<BlockPos> occupiedCells(PlayerEntity target) {
        List<BlockPos> cells = new ArrayList<>();
        AxisAlignedBB box = target.getBoundingBox();
        int minX = MathHelper.floor(box.minX + 1.0E-5D);
        int maxX = MathHelper.floor(box.maxX - 1.0E-5D);
        int minY = MathHelper.floor(box.minY + 1.0E-5D);
        int maxY = MathHelper.floor(box.maxY - 1.0E-5D);
        int minZ = MathHelper.floor(box.minZ + 1.0E-5D);
        int maxZ = MathHelper.floor(box.maxZ - 1.0E-5D);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (new AxisAlignedBB(pos).intersects(box)) cells.add(pos);
                }
            }
        }
        return cells;
    }

    private static Plan nearest(List<Plan> plans) {
        if (plans.isEmpty()) return null;
        plans.sort(Comparator.comparingDouble(plan -> mcEye().squareDistanceTo(BlockPlace.center(plan.pistonPos))));
        return plans.get(0);
    }

    private static Vector3d mcEye() {
        return net.minecraft.client.Minecraft.getInstance().player.getEyePosition(1.0F);
    }

    private static final class Power {
        final BlockPos pos;
        final Direction support;
        final boolean existing;

        Power(BlockPos pos, Direction support, boolean existing) {
            this.pos = pos.toImmutable();
            this.support = support;
            this.existing = existing;
        }
    }
}
