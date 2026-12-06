package net.minecraft.entity;

import com.mentalfrostbyte.jello.event.impl.game.world.EventBlockCollision;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventStep;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.shapes.ISelectionContext;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.shapes.VoxelShapes;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.IBlockReader;
import net.minecraft.world.ICollisionReader;
import team.sdhq.eventBus.EventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** Native 1.8.9 (protocol 47) collision rules for the translated local player. */
public final class Legacy18Movement {
    private Legacy18Movement() { }

    public static boolean appliesTo(Entity entity) {
        return entity instanceof ClientPlayerEntity player
                && ProtocolVersion.v1_8.equals(player.connection.getNetworkManager().getTargetProtocolVersion());
    }

    /** Query shapes without changing global BlockState caches or other protocol targets. */
    public static VoxelShape blockShape(IBlockReader world, BlockPos pos, BlockState state, ISelectionContext context) {
        Block block = state.getBlock();
        if (block instanceof LilyPadBlock) return VoxelShapes.create(0, 0, 0, 1, 0.015625D, 1);
        if (block instanceof SoulSandBlock) return VoxelShapes.create(0, 0, 0, 1, 0.875D, 1);
        if (block instanceof LadderBlock) return ladderShape(state.get(LadderBlock.FACING));
        if (block instanceof WallBlock) {
            return wallShape(connectsToWall(world, pos.north()), connectsToWall(world, pos.south()),
                    connectsToWall(world, pos.west()), connectsToWall(world, pos.east()));
        }
        return state.getCollisionShape(world, pos, context);
    }

    /** 1.8 ladders protrude 2/16 of a block, rather than the native 3/16. */
    public static VoxelShape ladderShape(Direction facing) {
        return switch (facing) {
            case NORTH -> VoxelShapes.create(0, 0, 0.875D, 1, 1, 1);
            case SOUTH -> VoxelShapes.create(0, 0, 0, 1, 1, 0.125D);
            case WEST -> VoxelShapes.create(0.875D, 0, 0, 1, 1, 1);
            case EAST -> VoxelShapes.create(0, 0, 0, 0.125D, 1, 1);
            default -> throw new IllegalArgumentException("Ladders must face horizontally");
        };
    }

    public static VoxelShape wallShape(boolean north, boolean south, boolean west, boolean east) {
        double minX = west ? 0 : 0.25D, maxX = east ? 1 : 0.75D;
        double minZ = north ? 0 : 0.25D, maxZ = south ? 1 : 0.75D;
        if (north && south && !west && !east) { minX = 0.3125D; maxX = 0.6875D; }
        else if (!north && !south && west && east) { minZ = 0.3125D; maxZ = 0.6875D; }
        return VoxelShapes.create(minX, 0, minZ, maxX, 1.5D, maxZ);
    }

    private static boolean connectsToWall(IBlockReader world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        Block block = state.getBlock();
        if (block == Blocks.BARRIER) return false;
        if (block instanceof WallBlock || block instanceof FenceGateBlock) return true;
        return state.getMaterial().isOpaque() && state.getMaterial() != Material.GOURD
                && Block.isOpaque(state.getCollisionShape(world, pos, ISelectionContext.dummy()));
    }

    /** Same x/z and y-1 scan as World.getCollidingBoundingBoxes in 1.8.9. */
    public static List<AxisAlignedBB> blockCollisions(ICollisionReader world, Entity entity, AxisAlignedBB query) {
        List<AxisAlignedBB> boxes = new ArrayList<>();
        ISelectionContext context = entity == null ? ISelectionContext.dummy() : ISelectionContext.forEntity(entity);
        boolean insideBorder = entity == null || world.getWorldBorder().contains(entity.getBoundingBox());
        for (int x = MathHelper.floor(query.minX); x < MathHelper.floor(query.maxX + 1); ++x) {
            for (int z = MathHelper.floor(query.minZ); z < MathHelper.floor(query.maxZ + 1); ++z) {
                IBlockReader chunk = world.getBlockReader(x >> 4, z >> 4);
                if (chunk == null) continue;
                for (int y = MathHelper.floor(query.minY) - 1; y < MathHelper.floor(query.maxY + 1); ++y) {
                    BlockPos pos = new BlockPos(x, y, z);
                    VoxelShape shape = insideBorder && !world.getWorldBorder().contains(pos)
                            ? VoxelShapes.fullCube() : blockShape(world, pos, chunk.getBlockState(pos), context);
                    // Keep collision-changing modules on the same event path as native movement.
                    EventBlockCollision event = new EventBlockCollision(pos, shape);
                    EventBus.call(event);
                    for (AxisAlignedBB local : event.getVoxelShape().toBoundingBoxList()) {
                        AxisAlignedBB box = local.offset(x, y, z);
                        if (box.intersects(query)) boxes.add(box);
                    }
                }
            }
        }
        return boxes;
    }

    public static List<AxisAlignedBB> collisions(ICollisionReader world, Entity entity, AxisAlignedBB query,
                                                Predicate<Entity> predicate) {
        List<AxisAlignedBB> boxes = blockCollisions(world, entity, query);
        world.func_230318_c_(entity, query, predicate).forEach(shape -> boxes.addAll(shape.toBoundingBoxList()));
        return boxes;
    }

    public static Vector3d collide(Entity entity, Vector3d requested) {
        Function<AxisAlignedBB, List<AxisAlignedBB>> query = box -> collisions(entity.world, entity, box, other -> true);
        Vector3d normal = clip(entity.getBoundingBox(), requested, query.apply(entity.getBoundingBox().expand(requested)));
        Vector3d resolved = resolveStep(entity.getBoundingBox(), requested, entity.onGround, entity.stepHeight, query, normal);
        if (resolved != normal && horizontalSquared(resolved) > horizontalSquared(normal) && resolved.y != 0) {
            EventStep event = new EventStep(resolved.y, normal);
            EventBus.call(event);
            if (event.cancelled) return normal;
        }
        return resolved;
    }

    /** Vanilla Y -> X -> Z clipping, followed by the two original step alternatives. */
    public static Vector3d collide(AxisAlignedBB box, Vector3d requested, boolean onGround, float stepHeight,
                                   Function<AxisAlignedBB, List<AxisAlignedBB>> query) {
        Vector3d normal = clip(box, requested, query.apply(box.expand(requested)));
        return resolveStep(box, requested, onGround, stepHeight, query, normal);
    }

    private static Vector3d resolveStep(AxisAlignedBB box, Vector3d requested, boolean onGround, float stepHeight,
                                        Function<AxisAlignedBB, List<AxisAlignedBB>> query, Vector3d normal) {
        if (stepHeight <= 0 || !(onGround || normal.y != requested.y && requested.y < 0)
                || normal.x == requested.x && normal.z == requested.z) return normal;
        List<AxisAlignedBB> hits = query.apply(box.expand(requested.x, stepHeight, requested.z));
        double up1 = offset(Direction.Axis.Y, box.expand(requested.x, 0, requested.z), hits, stepHeight);
        Vector3d first = horizontalStep(box, requested, hits, up1);
        double up2 = offset(Direction.Axis.Y, box, hits, stepHeight);
        Vector3d second = horizontalStep(box, requested, hits, up2);
        Vector3d step = horizontalSquared(first) > horizontalSquared(second) ? first : second;
        // Descend by the actual permitted rise, which can be less than stepHeight under a ceiling.
        double down = offset(Direction.Axis.Y, box.offset(step), hits, -step.y);
        step = step.add(0, down, 0);
        return horizontalSquared(normal) >= horizontalSquared(step) ? normal : step;
    }

    private static Vector3d horizontalStep(AxisAlignedBB box, Vector3d requested, List<AxisAlignedBB> hits, double up) {
        AxisAlignedBB raised = box.offset(0, up, 0);
        double x = offset(Direction.Axis.X, raised, hits, requested.x);
        double z = offset(Direction.Axis.Z, raised.offset(x, 0, 0), hits, requested.z);
        return new Vector3d(x, up, z);
    }

    public static Vector3d clip(AxisAlignedBB box, Vector3d requested, List<AxisAlignedBB> hits) {
        double y = offset(Direction.Axis.Y, box, hits, requested.y);
        box = box.offset(0, y, 0);
        double x = offset(Direction.Axis.X, box, hits, requested.x);
        double z = offset(Direction.Axis.Z, box.offset(x, 0, 0), hits, requested.z);
        return new Vector3d(x, y, z);
    }

    /** Exact comparisons from AxisAlignedBB.calculate*Offset; no voxel epsilon or tiny-motion cutoff. */
    public static double offset(Direction.Axis axis, AxisAlignedBB box, List<AxisAlignedBB> hits, double desired) {
        Direction.Axis first = axis == Direction.Axis.X ? Direction.Axis.Y : Direction.Axis.X;
        Direction.Axis second = axis == Direction.Axis.Z ? Direction.Axis.Y : Direction.Axis.Z;
        for (AxisAlignedBB hit : hits) {
            if (box.getMax(first) <= hit.getMin(first) || box.getMin(first) >= hit.getMax(first)
                    || box.getMax(second) <= hit.getMin(second) || box.getMin(second) >= hit.getMax(second)) continue;
            if (desired > 0 && box.getMax(axis) <= hit.getMin(axis)) desired = Math.min(desired, hit.getMin(axis) - box.getMax(axis));
            else if (desired < 0 && box.getMin(axis) >= hit.getMax(axis)) desired = Math.max(desired, hit.getMax(axis) - box.getMin(axis));
        }
        return desired;
    }

    private static double horizontalSquared(Vector3d vec) { return vec.x * vec.x + vec.z * vec.z; }

    /** Old expand was symmetric; modern expand is directional and modern contract shrinks just one face. */
    public static AxisAlignedBB waterBox(AxisAlignedBB box) {
        return box.grow(0, -0.4000000059604645D, 0).shrink(0.001D);
    }

    /** Convert modern source/flow levels (8..1) to BlockLiquid's old 0..7 levels. */
    public static double waterSurfaceY(int blockY, int modernFluidLevel, boolean falling) {
        int level = falling ? 0 : 8 - modernFluidLevel;
        return (double) ((float) (blockY + 1) - (float) (level + 1) / 9.0F);
    }

    /** 1.8 normalizes the total current, including for players; it has no minimum push. */
    public static Vector3d waterPush(Vector3d summedFlow, double speed) {
        return summedFlow.normalize().scale(speed);
    }

    public static BlockPos frictionPosition(double x, double feetY, double z) {
        return new BlockPos(x, feetY - 1.0D, z);
    }

    public static Vector3d soulSandMotion(Vector3d motion) { return motion.mul(0.4D, 1, 0.4D); }
}
