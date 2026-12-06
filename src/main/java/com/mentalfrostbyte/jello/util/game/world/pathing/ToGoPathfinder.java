package com.mentalfrostbyte.jello.util.game.world.pathing;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Direction;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** ToGo owns its search policy; it never changes the shared teleport pathfinder's static flags. */
public final class ToGoPathfinder {
    private static final int SEARCH_BUDGET = 12000;

    private ToGoPathfinder() { }

    public static ToGoPath plan(BlockPos start, BlockPos goal) {
        return planSolid(start, goal);
    }

    /** Kept for callers selecting the native elytra planner. False means ground travel. */
    public static ToGoPath plan(BlockPos start, BlockPos goal, boolean flying) {
        return plan(start, goal, flying ? ToGoSearch.Travel.FLY : ToGoSearch.Travel.WALK);
    }

    public static ToGoPath planSolid(BlockPos start, BlockPos goal) {
        return plan(start, goal, ToGoSearch.Travel.WALK);
    }

    public static ToGoPath plan(BlockPos start, BlockPos goal, boolean nativeFirst, boolean requireSupport) {
        return plan(start, goal, requireSupport ? ToGoSearch.Travel.WALK
                : nativeFirst ? ToGoSearch.Travel.FLY : ToGoSearch.Travel.BRIDGE);
    }

    public static ToGoPath plan(BlockPos start, BlockPos goal, ToGoSearch.Travel travel) {
        Minecraft mc = Minecraft.getInstance();
        if (start == null || goal == null || mc.world == null || mc.player == null) {
            return ToGoPath.empty();
        }
        World world = mc.world;
        BlockPos destination = travel == ToGoSearch.Travel.WALK ? ToGoGoal.bestLanding(goal) : goal;
        if (travel == ToGoSearch.Travel.FLY) {
            ToGoPath nativePath = ToGoNetherPathfinder.plan(start, destination);
            if (nativePath != null && !nativePath.isEmpty()) {
                ToGoPath checked = validateNative(nativePath, start, destination);
                if (!checked.isEmpty()) {
                    return checked.bind(world, destination, travel);
                }
            }
        }
        LiveTerrain terrain = new LiveTerrain(world);
        ToGoSearch.Result result = ToGoSearch.find(terrain,
                point(start), point(destination), travel, SEARCH_BUDGET);
        List<BlockPos> points = new ArrayList<>(result.points().size());
        for (ToGoSearch.Point point : result.points()) {
            points.add(new BlockPos(point.x(), point.y(), point.z()));
        }
        // Keep ground nodes dense: smoothing can turn a safe stair/ledge route into a fall.
        return new ToGoPath(points, result.complete()).bind(world, destination, travel);
    }

    private static ToGoSearch.Point point(BlockPos position) {
        return new ToGoSearch.Point(position.getX(), position.getY(), position.getZ());
    }

    private static ToGoPath validateNative(ToGoPath path, BlockPos start, BlockPos goal) {
        List<BlockPos> valid = new ArrayList<>();
        valid.add(start);
        BlockPos previous = start;
        for (BlockPos point : path.getPoints()) {
            if (!canTraverse(previous, point, false)) {
                break;
            }
            if (!previous.equals(point)) {
                valid.add(point);
                previous = point;
            }
        }
        if (valid.size() < 2) {
            return ToGoPath.empty();
        }
        return new ToGoPath(valid, path.isComplete() && previous.equals(goal));
    }

    public static boolean isLoaded(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        return pos != null && mc.world != null && inBounds(mc.world, pos)
                && mc.world.getWorldBorder().contains(pos)
                && mc.world.chunkExists(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean inBounds(World world, BlockPos pos) {
        return pos.getY() >= com.mentalfrostbyte.jello.util.game.world.WorldHeightHelper.getMinY() && pos.getY() + 2L < com.mentalfrostbyte.jello.util.game.world.WorldHeightHelper.getMaxY();
    }

    public static boolean canOccupy(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !isLoaded(pos)) {
            return false;
        }
        World world = mc.world;
        if (hazard(world.getBlockState(pos)) || hazard(world.getBlockState(pos.up()))) {
            return false;
        }
        AxisAlignedBB bounds = mc.player.getBoundingBox();
        double radius = Math.max(0.3D, bounds.getXSize() / 2.0D);
        double height = Math.max(1.8D, bounds.getYSize());
        AxisAlignedBB space = new AxisAlignedBB(pos.getX() + 0.5D - radius, pos.getY(),
                pos.getZ() + 0.5D - radius, pos.getX() + 0.5D + radius, pos.getY() + height,
                pos.getZ() + 0.5D + radius);
        return !world.getCollisionShapes(mc.player, space).findAny().isPresent();
    }

    public static boolean hasSupport(BlockPos feet) {
        Minecraft mc = Minecraft.getInstance();
        if (!isLoaded(feet) || feet.getY() <= com.mentalfrostbyte.jello.util.game.world.WorldHeightHelper.getMinY()) {
            return false;
        }
        BlockPos below = feet.down();
        BlockState state = mc.world.getBlockState(below);
        return !hazard(state) && state.isSolidSide(mc.world, below, Direction.UP);
    }

    public static boolean isSafeFooting(BlockPos feet) {
        return canOccupy(feet) && hasSupport(feet);
    }

    /** Checks every crossed cell, including both cells touched at diagonal corners. */
    public static boolean canTraverse(BlockPos from, BlockPos to, boolean requireSupport) {
        if (from == null || to == null) {
            return false;
        }
        double dx = (double) to.getX() - from.getX();
        double dy = (double) to.getY() - from.getY();
        double dz = (double) to.getZ() - from.getZ();
        int steps = (int) Math.ceil(Math.max(Math.max(Math.abs(dx), Math.abs(dy)), Math.abs(dz)) * 4.0D);
        if (steps > 4096) {
            return false;
        }
        for (int i = 0; i <= Math.max(1, steps); i++) {
            double t = (double) i / Math.max(1, steps);
            double x = from.getX() + 0.5D + dx * t;
            double y = from.getY() + dy * t;
            double z = from.getZ() + 0.5D + dz * t;
            for (double ox : new double[]{-0.29D, 0.29D}) {
                for (double oz : new double[]{-0.29D, 0.29D}) {
                    BlockPos cell = new BlockPos(x + ox, y + 0.001D, z + oz);
                    if (!canOccupy(cell) || requireSupport && !hasSupport(cell)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    public static boolean hazard(BlockState state) {
        Material material = state.getMaterial();
        return material.isLiquid() || material == Material.FIRE || material == Material.PORTAL
                || state.getBlock() == Blocks.CACTUS || state.getBlock() == Blocks.MAGMA_BLOCK
                || state.getBlock() == Blocks.CAMPFIRE || state.getBlock() == Blocks.SOUL_CAMPFIRE
                || state.getBlock() == Blocks.SWEET_BERRY_BUSH || state.getBlock() == Blocks.COBWEB;
    }

    private static final class LiveTerrain implements ToGoSearch.Terrain {
        private final World world;
        private final Map<BlockPos, Boolean> clear = new HashMap<>();
        private final Map<BlockPos, Boolean> support = new HashMap<>();

        private LiveTerrain(World world) {
            this.world = world;
        }

        @Override
        public boolean clear(int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            return Minecraft.getInstance().world == this.world
                    && clear.computeIfAbsent(pos, ToGoPathfinder::canOccupy);
        }

        @Override
        public boolean supported(int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            return Minecraft.getInstance().world == this.world
                    && support.computeIfAbsent(pos, ToGoPathfinder::hasSupport);
        }
    }
}
