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

/**
 * 1.16.5 port of the placement helpers the crystal modules are built on.
 *
 * <p>Deliberately free of module dependencies: the anti-cheat knobs live in public static flags so a settings
 * group can bind them later without touching this class.</p>
 */
public final class BlockPlace {

    private static final Minecraft mc = Minecraft.getInstance();

    /** Send {@code CPlayerTryUseItemOnBlockPacket} instead of going through {@code PlayerController}. */
    public static boolean packetPlace = true;
    /** Place against the bottom face of the target position instead of searching for a neighbour. */
    public static boolean airPlaceMode = false;
    /** When set, interactions and placements also walk the visible camera onto the click point. */
    public static boolean visual = false;

    private BlockPlace() {
    }

    // ------------------------------------------------------------------ state helpers

    public static BlockState state(BlockPos pos) {
        return mc.world.getBlockState(pos);
    }

    public static boolean canReplace(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        return state.getMaterial().isReplaceable();
    }

    public static boolean canClick(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        if (state.getMaterial().isReplaceable()) {
            return false;
        }
        return state.getMaterial().isSolid();
    }

    public static boolean isAir(BlockPos pos) {
        return mc.world.getBlockState(pos).isAir();
    }

    // ------------------------------------------------------------------ side search

    /** Nearest neighbour face that can be clicked to place into {@code pos}. */
    public static Direction getPlaceSide(BlockPos pos) {
        if (airPlaceMode) {
            return Direction.DOWN;
        }

        Direction visible = nearestNeighbourFace(pos, true);
        return visible != null ? visible : nearestNeighbourFace(pos, false);
    }

    /**
     * @param requireSight when true only faces the server would accept as a line-of-sight click are considered
     */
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

    /** Nearest face of {@code pos} that is actually visible from the eye. */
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

    /** Same as {@link #getClickSide} but also requires the face to fall inside the eye's block axis range. */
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

    /**
     * Requires the eye to sit outside the plane of the clicked face. Without this a "through the block" click can
     * resolve on strict servers because the ray origin is already inside the collision shape.
     */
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

    // ------------------------------------------------------------------ placing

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

    /**
     * Right-clicks an existing block through the vanilla controller, so the client runs its own prediction and
     * sends the use packet with the held item already resolved. Used for interactions, not for placement.
     */
    public static boolean interact(BlockPos clickedPos, Direction face, boolean rotate, Hand hand) {
        if (clickedPos == null || face == null) {
            return false;
        }
        Vector3d hit = faceCenter(clickedPos, face);
        if (rotate) {
            Rotations.look(hit, visual);
        }
        mc.playerController.processRightClickBlock(mc.player, mc.world, clickedPos, face, hit, hand);
        mc.player.swingArm(hand);
        return true;
    }

    public static boolean clickBlock(BlockPos clickedPos, Direction face, boolean rotate, Hand hand) {
        if (clickedPos == null || face == null) {
            return false;
        }

        Vector3d hit = faceCenter(clickedPos, face);
        if (rotate) {
            // Sends a rotation packet; with BlockPlace.visual on, the camera walks onto the same point.
            Rotations.look(hit, visual);
        }

        BlockRayTraceResult result = new BlockRayTraceResult(hit, face, clickedPos, false);
        if (packetPlace) {
            mc.getConnection().sendPacket(new CPlayerTryUseItemOnBlockPacket(hand, result));
        } else {
            mc.playerController.processRightClickBlock(mc.player, mc.world, clickedPos, face, hit, hand);
        }

        mc.player.swingArm(hand);
        return true;
    }

    // ------------------------------------------------------------------ crystal

    /**
     * @param crystalPos the air position the crystal would occupy, i.e. one block above the base block
     */
    public static boolean canPlaceCrystal(BlockPos crystalPos) {
        BlockPos base = crystalPos.down();
        BlockState baseState = mc.world.getBlockState(base);
        if (baseState.getBlock() != net.minecraft.block.Blocks.OBSIDIAN
                && baseState.getBlock() != net.minecraft.block.Blocks.BEDROCK) {
            return false;
        }

        // 1.16.5 EnderCrystalItem only requires the single block above the base to be air; there is no second
        // block clearance check (that arrived with later versions). The entity box it tests is two blocks tall.
        if (!canReplace(crystalPos)) {
            return false;
        }

        return !hasBlockingEntity(crystalPos, false, 2);
    }

    public static boolean placeCrystal(BlockPos crystalPos, boolean rotate) {
        BlockPos base = crystalPos.down();
        if (!canPlaceCrystal(crystalPos)) {
            return false;
        }

        // Vanilla ignores the clicked face entirely (it uses the clicked block position), so any visible face of the
        // base works. Prefer the top face only because it is the cheapest for the server to verify.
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

    // ------------------------------------------------------------------ search space

    /** Distance-sorted block positions around {@code origin}; the list is reused by every placement search. */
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

    // ------------------------------------------------------------------ geometry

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

    // ------------------------------------------------------------------ entity queries

    /**
     * Blocks the server refuses to let you place against unless sneaking, so a placement next to them needs a
     * sneak first. 1.16.5 set; the cherry / bamboo trapdoors of 1.20 are intentionally absent.
     */
    public static final List<Block> SHIFT_BLOCKS = Arrays.asList(
            Blocks.ENDER_CHEST, Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.CRAFTING_TABLE,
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

    /** One block column. Item / orb / arrow entities never block a placement, crystals only if asked. */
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

    /** Full placement check: a reachable face, a replaceable cell and no blocking entity. */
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

    /**
     * Places into {@code pos} ignoring entity overlap. Vanilla lets you put a block where a player stands — the
     * entity gets pushed and trapped — so cobweb / trap modules must not use the entity-checked
     * {@link #canPlace}.
     */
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

    /** Replaceable and empty, without requiring a face to click: a purely client-side legality test. */
    public static boolean clientCanPlace(BlockPos pos, boolean ignoreCrystal) {
        return canReplace(pos) && !hasEntity(pos, ignoreCrystal);
    }

    /**
     * Clickable neighbour face within {@code distance}. Sight is preferred, but a geometric face is accepted as the
     * fallback: the module sends its own rotation packet right before the click, so the server sees a hit that
     * matches the face even when the live camera is looking somewhere else.
     */
    public static Direction getPlaceSide(BlockPos pos, double distance) {
        if (airPlaceMode) {
            return Direction.DOWN;
        }
        Direction visible = nearestNeighbourFace(pos, true, distance);
        return visible != null ? visible : nearestNeighbourFace(pos, false, distance);
    }

    public static double distanceToXZ(double x, double z, double x2, double z2) {
        double dx = x2 - x;
        double dz = z2 - z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Distance-sorted positions around the eye. */
    public static List<BlockPos> getSphere(float range) {
        return getSphere(range, mc.player.getEyePosition(1.0F));
    }
}
