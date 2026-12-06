package com.mentalfrostbyte.jello.util.game.world;

import com.mentalfrostbyte.jello.util.game.player.Rotations;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.entity.item.ExperienceOrbEntity;
import net.minecraft.entity.item.ItemEntity;
import net.minecraft.entity.projectile.AbstractArrowEntity;
import net.minecraft.item.Items;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.util.ActionResultType;
import net.minecraft.world.World;
import net.minecraft.util.Hand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.Direction;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.math.vector.Vector3i;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;







public final class BlockPlace {

    private static final Minecraft mc = Minecraft.getInstance();


    public static boolean packetPlace = true;

    public static boolean airPlaceMode = false;

    public static boolean visual = false;

    private BlockPlace() {
    }



    public static BlockState state(BlockPos pos) {
        return mc.world.getBlockState(pos);
    }

    public static boolean validPos(BlockPos pos) {
        return mc.world != null && pos != null && World.isValid(pos)
                && mc.world.isBlockLoaded(pos) && mc.world.getWorldBorder().contains(pos);
    }

    public static boolean canReplace(BlockPos pos) {
        return validPos(pos) && mc.world.getBlockState(pos).getMaterial().isReplaceable();
    }

    public static boolean canClick(BlockPos pos) {
        if (!validPos(pos)) return false;
        BlockState state = mc.world.getBlockState(pos);
        if (state.getMaterial().isReplaceable()) {
            return false;
        }
        return state.getMaterial().isSolid();
    }

    public static boolean isAir(BlockPos pos) {
        return mc.world.getBlockState(pos).isAir();
    }




    public static Direction getPlaceSide(BlockPos pos) {
        return getPlaceSide(pos, Double.MAX_VALUE);
    }

    


    private static Direction nearestNeighbourFace(BlockPos pos, boolean requireSight) {
        return nearestNeighbourFace(pos, requireSight, Double.MAX_VALUE);
    }

    private static Direction nearestNeighbourFace(BlockPos pos, boolean requireSight, double maxDistance) {
        double best = Double.MAX_VALUE;
        Direction bestSide = null;
        Vector3d eye = mc.player.getEyePosition(1.0F);

        for (Direction direction : Direction.values()) {
            BlockPos neighbour = pos.offset(direction);
            if (!canClick(neighbour)) {
                continue;
            }
            Direction face = direction.getOpposite();
            if (requireSight && !canSeeWithFilter(neighbour, face, false)) {
                continue;
            }
            double distance = eye.distanceTo(faceCenter(neighbour, face));
            if (distance <= maxDistance && distance < best) {
                best = distance;
                bestSide = direction;
            }
        }
        return bestSide;
    }


    public static Direction getClickSide(BlockPos pos) {
        double best = Double.MAX_VALUE;
        Direction bestSide = null;
        Vector3d eye = mc.player.getEyePosition(1.0F);

        for (Direction direction : Direction.values()) {
            if (!canSeeWithFilter(pos, direction, false)) {
                continue;
            }
            double distance = eye.distanceTo(faceCenter(pos, direction));
            if (distance < best) {
                best = distance;
                bestSide = direction;
            }
        }
        return bestSide;
    }


    public static Direction getClickSideStrict(BlockPos pos) {
        double best = Double.MAX_VALUE;
        Direction bestSide = null;
        Vector3d eye = mc.player.getEyePosition(1.0F);

        for (Direction direction : Direction.values()) {
            if (!canSeeWithFilter(pos, direction, false) || !isStrictDirection(pos, direction)) {
                continue;
            }
            double distance = eye.distanceTo(faceCenter(pos, direction));
            if (distance < best) {
                best = distance;
                bestSide = direction;
            }
        }
        return bestSide;
    }

    public static boolean canSeeWithFilter(BlockPos pos, Direction face, boolean strict) {
        if (strict && !isStrictDirection(pos, face)) {
            return false;
        }
        Vector3d eye = mc.player.getEyePosition(1.0F);
        Vector3d target = faceCenter(pos, face).add(faceVector(face).scale(0.001D));

        BlockRayTraceResult result = mc.world.rayTraceBlocks(
                new RayTraceContext(eye, target, RayTraceContext.BlockMode.COLLIDER, RayTraceContext.FluidMode.NONE, mc.player));

        if (result.getType() == RayTraceResult.Type.MISS) {
            return true;
        }
        return result.getPos().equals(pos);
    }

    



    public static boolean isStrictDirection(BlockPos pos, Direction face) {
        Vector3d eye = mc.player.getEyePosition(1.0F);
        double deltaX = eye.x - (pos.getX() + 0.5D);
        double deltaY = eye.y - (pos.getY() + 0.5D);
        double deltaZ = eye.z - (pos.getZ() + 0.5D);

        switch (face) {
            case WEST:
                return deltaX < -0.5D;
            case EAST:
                return deltaX > 0.5D;
            case DOWN:
                return deltaY < -0.5D;
            case UP:
                return deltaY > 0.5D;
            case NORTH:
                return deltaZ < -0.5D;
            case SOUTH:
                return deltaZ > 0.5D;
            default:
                return false;
        }
    }



    public static boolean place(BlockPos pos, boolean rotate, Hand hand) {
        Direction side = getPlaceSide(pos);
        if (side == null) {
            return false;
        }
        return clickBlock(pos.offset(side), side.getOpposite(), rotate, hand);
    }

    public static boolean place(BlockPos pos, boolean rotate) {
        return place(pos, rotate, Hand.MAIN_HAND);
    }

    



    public static boolean interact(BlockPos clickedPos, Direction face, boolean rotate, Hand hand) {
        if (!ready(clickedPos, face, hand)) return false;
        Vector3d hit = faceCenter(clickedPos, face);
        if (rotate) Rotations.look(hit, visual);
        mc.playerController.syncCurrentPlayItem();
        if (packetPlace) {
            mc.getConnection().sendPacket(new CPlayerTryUseItemOnBlockPacket(hand, new BlockRayTraceResult(hit, face, clickedPos, false)));
            mc.player.swingArm(hand);
            return true;
        }
        ActionResultType result = mc.playerController.processRightClickBlock(mc.player, mc.world, clickedPos, face, hit, hand);
        if (result.isSuccessOrConsume()) mc.player.swingArm(hand);
        return result.isSuccessOrConsume();
    }

    private static boolean ready(BlockPos pos, Direction face, Hand hand) {
        return mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.playerController != null && mc.getConnection() != null
                && validPos(pos) && face != null && hand != null;
    }

    /** Returns whether a click was submitted; packet placements still require world confirmation. */
    public static boolean clickBlock(BlockPos clickedPos, Direction face, boolean rotate, Hand hand) {
        if (!ready(clickedPos, face, hand)) return false;
        Vector3d hit = faceCenter(clickedPos, face);
        boolean sneak = !mc.player.isSneaking() && SHIFT_BLOCKS.contains(getBlock(clickedPos));
        boolean wasSneaking = mc.player.isSneaking();
        try {
            if (sneak) {
                mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, CEntityActionPacket.Action.PRESS_SHIFT_KEY));
                mc.player.setSneaking(true);
            }
            if (rotate) Rotations.look(hit, visual);
            mc.playerController.syncCurrentPlayItem();
            if (packetPlace) {
                mc.getConnection().sendPacket(new CPlayerTryUseItemOnBlockPacket(hand,
                        new BlockRayTraceResult(hit, face, clickedPos, false)));
            } else if (!mc.playerController.processRightClickBlock(mc.player, mc.world, clickedPos, face, hit, hand).isSuccessOrConsume()) {
                return false;
            }
            mc.player.swingArm(hand);
            return true;
        } finally {
            if (sneak) {
                mc.player.setSneaking(wasSneaking);
                mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, CEntityActionPacket.Action.RELEASE_SHIFT_KEY));
            }
        }
    }

    public static boolean tryPlace(BlockPos pos, boolean rotate, double range, boolean ignoreCrystal) {
        if (!canPlace(pos, range, ignoreCrystal)) return false;
        Direction side = getPlaceSide(pos, range);
        return side != null && clickBlock(pos.offset(side), side.getOpposite(), rotate, Hand.MAIN_HAND);
    }



    


    public static boolean canPlaceCrystal(BlockPos crystalPos) {
        if (!validPos(crystalPos) || !validPos(crystalPos.down())) return false;
        BlockPos base = crystalPos.down();
        BlockState baseState = mc.world.getBlockState(base);
        if (baseState.getBlock() != net.minecraft.block.Blocks.OBSIDIAN
                && baseState.getBlock() != net.minecraft.block.Blocks.BEDROCK) {
            return false;
        }



        if (!mc.world.isAirBlock(crystalPos)) return false;
        // EnderCrystalItem checks every entity, including drops and XP, in this two-block column.
        return mc.world.getEntitiesWithinAABBExcludingEntity(null,
                new AxisAlignedBB(crystalPos).expand(0.0D, 1.0D, 0.0D)).isEmpty();
    }

    public static boolean placeCrystal(BlockPos crystalPos, boolean rotate) {
        BlockPos base = crystalPos.down();
        if (!canPlaceCrystal(crystalPos)) {
            return false;
        }



        Direction face = getClickSide(base);
        if (face == null) {
            return false;
        }

        Hand hand = mc.player.getHeldItemOffhand().getItem() == Items.END_CRYSTAL ? Hand.OFF_HAND : Hand.MAIN_HAND;
        return clickBlock(base, face, rotate, hand);
    }

    public static List<EnderCrystalEntity> getCrystals(BlockPos pos) {
        AxisAlignedBB box = new AxisAlignedBB(
                pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + 2, pos.getZ() + 1);
        return mc.world.getEntitiesWithinAABB(EnderCrystalEntity.class, box, entity -> entity != null);
    }

    public static boolean hasCrystal(BlockPos pos) {
        return !getCrystals(pos).isEmpty();
    }

    public static boolean hasBlockingEntity(BlockPos pos, boolean ignoreCrystal) {
        return hasBlockingEntity(pos, ignoreCrystal, 1);
    }

    public static boolean hasBlockingEntity(BlockPos pos, boolean ignoreCrystal, int height) {
        AxisAlignedBB box = new AxisAlignedBB(
                pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + height, pos.getZ() + 1);

        List<Entity> entities = mc.world.getEntitiesWithinAABB(Entity.class, box, entity -> entity != null);
        for (Entity entity : entities) {
            if (!entity.isAlive()) {
                continue;
            }
            if (entity instanceof ItemEntity || entity instanceof ExperienceOrbEntity
                    || entity instanceof AbstractArrowEntity) {
                continue;
            }
            if (ignoreCrystal && entity instanceof EnderCrystalEntity) {
                continue;
            }
            return true;
        }
        return false;
    }




    public static List<BlockPos> getSphere(float range, Vector3d origin) {
        int radius = (int) Math.ceil(range);
        List<BlockPos> positions = new ArrayList<BlockPos>();

        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    BlockPos pos = new BlockPos(
                            origin.x + x, origin.y + y, origin.z + z);
                    if (center(pos).distanceTo(origin) > range) {
                        continue;
                    }
                    positions.add(pos);
                }
            }
        }

        Collections.sort(positions, new Comparator<BlockPos>() {
            @Override
            public int compare(BlockPos a, BlockPos b) {
                return Double.compare(center(a).distanceTo(origin), center(b).distanceTo(origin));
            }
        });
        return positions;
    }



    public static Vector3d center(BlockPos pos) {
        return new Vector3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    public static Vector3d faceCenter(BlockPos pos, Direction face) {
        Vector3i vector = face.getDirectionVec();
        return center(pos).add(vector.getX() * 0.5D, vector.getY() * 0.5D, vector.getZ() * 0.5D);
    }

    public static Vector3d faceVector(Direction face) {
        Vector3i vector = face.getDirectionVec();
        return new Vector3d(vector.getX(), vector.getY(), vector.getZ());
    }



    



    public static final List<Block> SHIFT_BLOCKS = Arrays.asList(
            Blocks.ENDER_CHEST, Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.CRAFTING_TABLE,
            Blocks.RESPAWN_ANCHOR, Blocks.SHULKER_BOX, Blocks.LIGHT_GRAY_SHULKER_BOX,
            Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER,
            Blocks.SPRUCE_TRAPDOOR, Blocks.JUNGLE_TRAPDOOR, Blocks.CRIMSON_TRAPDOOR, Blocks.WARPED_TRAPDOOR,
            Blocks.OAK_TRAPDOOR, Blocks.BIRCH_TRAPDOOR, Blocks.DARK_OAK_TRAPDOOR, Blocks.ACACIA_TRAPDOOR,
            Blocks.ANVIL, Blocks.CHIPPED_ANVIL, Blocks.DAMAGED_ANVIL, Blocks.BREWING_STAND, Blocks.HOPPER,
            Blocks.DROPPER, Blocks.DISPENSER, Blocks.ENCHANTING_TABLE,
            Blocks.WHITE_SHULKER_BOX, Blocks.ORANGE_SHULKER_BOX, Blocks.MAGENTA_SHULKER_BOX,
            Blocks.LIGHT_BLUE_SHULKER_BOX, Blocks.YELLOW_SHULKER_BOX, Blocks.LIME_SHULKER_BOX,
            Blocks.PINK_SHULKER_BOX, Blocks.GRAY_SHULKER_BOX, Blocks.CYAN_SHULKER_BOX,
            Blocks.PURPLE_SHULKER_BOX, Blocks.BLUE_SHULKER_BOX, Blocks.BROWN_SHULKER_BOX,
            Blocks.GREEN_SHULKER_BOX, Blocks.RED_SHULKER_BOX, Blocks.BLACK_SHULKER_BOX);

    public static Block getBlock(BlockPos pos) {
        return mc.world.getBlockState(pos).getBlock();
    }

    public static List<Entity> getEntities(AxisAlignedBB box) {
        return mc.world.getEntitiesWithinAABB(Entity.class, box, entity -> entity != null);
    }

    public static List<EnderCrystalEntity> getEndCrystals(AxisAlignedBB box) {
        return mc.world.getEntitiesWithinAABB(EnderCrystalEntity.class, box, entity -> entity != null);
    }


    public static boolean hasEntity(BlockPos pos, boolean ignoreCrystal) {
        return hasEntity(pos, ignoreCrystal, false);
    }

    public static boolean hasEntity(BlockPos pos, boolean ignoreCrystal, boolean ignoreItem) {
        for (Entity entity : getEntities(new AxisAlignedBB(pos))) {
            if (!entity.isAlive()) {
                continue;
            }
            if (ignoreItem && (entity instanceof ItemEntity || entity instanceof ExperienceOrbEntity)) {
                continue;
            }
            if (entity instanceof AbstractArrowEntity) {
                continue;
            }
            if (ignoreCrystal && entity instanceof EnderCrystalEntity) {
                continue;
            }
            return true;
        }
        return false;
    }


    public static boolean canPlace(BlockPos pos) {
        return canPlace(pos, 1000.0D, false);
    }

    public static boolean canPlace(BlockPos pos, double distance) {
        return canPlace(pos, distance, false);
    }

    public static boolean canPlace(BlockPos pos, double distance, boolean ignoreCrystal) {
        if (getPlaceSide(pos, distance) == null) {
            return false;
        }
        if (!canReplace(pos)) {
            return false;
        }
        return !hasEntity(pos, ignoreCrystal);
    }

    




    public static boolean placeRaw(BlockPos pos, boolean rotate, Hand hand) {
        if (!canReplace(pos)) {
            return false;
        }
        Direction side = getPlaceSide(pos);
        if (side == null) {
            return false;
        }
        return clickBlock(pos.offset(side), side.getOpposite(), rotate, hand);
    }

    public static boolean placeRaw(BlockPos pos, boolean rotate) {
        return placeRaw(pos, rotate, Hand.MAIN_HAND);
    }


    public static boolean clientCanPlace(BlockPos pos, boolean ignoreCrystal) {
        return canReplace(pos) && !hasEntity(pos, ignoreCrystal);
    }

    




    public static Direction getPlaceSide(BlockPos pos, double distance) {
        if (mc.player == null || !validPos(pos) || distance < 0.0D || Double.isNaN(distance)) return null;
        if (airPlaceMode) {
            return mc.player.getEyePosition(1.0F).distanceTo(faceCenter(pos.down(), Direction.UP)) <= distance
                    ? Direction.DOWN : null;
        }
        Direction visible = nearestNeighbourFace(pos, true, distance);
        return visible != null ? visible : nearestNeighbourFace(pos, false, distance);
    }

    public static double distanceToXZ(double x, double z, double x2, double z2) {
        double dx = x2 - x;
        double dz = z2 - z;
        return Math.sqrt(dx * dx + dz * dz);
    }


    public static List<BlockPos> getSphere(float range) {
        return getSphere(range, mc.player.getEyePosition(1.0F));
    }
}
