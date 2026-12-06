package net.minecraft.entity;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LadderBlock;
import net.minecraft.fluid.FluidState;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Direction;
import net.minecraft.util.SharedConstants;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.shapes.ISelectionContext;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.registry.Registry;
import net.minecraft.world.IBlockReader;

import java.util.Collections;
import java.util.List;

/**
 * Standalone production-helper and block-shape regressions; run with the dependency
 * classpath described in src/test/README.md. No Minecraft instance, window or world
 * is constructed. The water scan assertions check geometry and layer boundaries,
 * not Entity.handleFluidAcceleration or LivingEntity's cached-water tick dispatch.
 */
public final class Legacy18EnvironmentCheck {
    private static int checks;

    private Legacy18EnvironmentCheck() { }

    public static void main(String[] args) {
        testWaterBox();
        testWaterExitScanBoundary();
        testWaterSurfaces();
        testWaterPush();

        // Initialize the data registries before touching Blocks or Fluids. Starting
        // at either leaf can re-enter their partially initialized static fields.
        // Data fixers are unrelated to these checks and need no background build.
        boolean useDatafixers = SharedConstants.useDatafixers;
        try {
            SharedConstants.useDatafixers = false;
            check(!Registry.BLOCK.keySet().isEmpty(), "block data registry initialized");
            testLilyPadLandingAndWaterSeparation();
            testLadderShapesAndGrazing();
            testBlockShapeFallback();
        } finally {
            SharedConstants.useDatafixers = useDatafixers;
        }
        System.out.println("Legacy18EnvironmentCheck: " + checks + " checks passed");
        System.out.println("Scope: real helpers, blockShape wiring and clip; full fluid/jump/travel ticks require an in-game check.");
    }

    private static void testWaterBox() {
        AxisAlignedBB entityBox = new AxisAlignedBB(0.2D, 10.0D, 0.3D, 0.8D, 11.8D, 0.9D);
        AxisAlignedBB waterBox = Legacy18Movement.waterBox(entityBox);
        box(waterBox, new AxisAlignedBB(0.201D, 10.401000005960464D, 0.301D,
                0.799D, 11.398999994039536D, 0.899D), "water scan contracts both Y faces");
        box(entityBox, new AxisAlignedBB(0.2D, 10.0D, 0.3D, 0.8D, 11.8D, 0.9D),
                "water scan leaves the entity collision box unchanged");
        check(waterBox.minY > entityBox.minY && waterBox.maxY < entityBox.maxY,
                "old symmetric negative expansion must not grow or contract only one Y face");
    }

    private static void testWaterExitScanBoundary() {
        AxisAlignedBB beforeExit = Legacy18Movement.waterBox(playerAt(0.59D));
        AxisAlignedBB afterExit = Legacy18Movement.waterBox(playerAt(0.61D));
        near(beforeExit.minY, 0.9910000059604645D, "water jump before exit scan minimum");
        near(afterExit.minY, 1.0110000059604645D, "water jump after exit scan minimum");
        check(MathHelper.floor(beforeExit.minY) == 0,
                "feet at 0.59 still scan the water block at Y=0");
        check(MathHelper.floor(afterExit.minY) == 1,
                "feet at 0.61 stop scanning the water block at Y=0");
        check(MathHelper.floor(Legacy18Movement.waterBox(playerAt(0.59899D)).minY) == 0,
                "exit threshold retains water just below feet Y=0.5989999940395355");
        check(MathHelper.floor(Legacy18Movement.waterBox(playerAt(0.59901D)).minY) == 1,
                "exit threshold releases water just above feet Y=0.5989999940395355");
        check(beforeExit.minY > Legacy18Movement.waterSurfaceY(0, 8, false),
                "legacy water exit follows the scanned block layer, not a modern surface-overlap test");

        AxisAlignedBB belowZero = Legacy18Movement.waterBox(playerAt(-0.41D));
        AxisAlignedBB aboveZero = Legacy18Movement.waterBox(playerAt(-0.39D));
        check(MathHelper.floor(belowZero.minY) == -1 && MathHelper.floor(aboveZero.minY) == 0,
                "negative-coordinate water exit uses floor rather than integer truncation");
    }

    private static void testWaterSurfaces() {
        // Fixed float-rounded 1.8 BlockLiquid surface fixtures, indexed by modern
        // level 8 down to 1. Do not reproduce the level-conversion formula here.
        double[] surfaces = {
                0.8888888955116272D, 0.7777777910232544D,
                0.6666666269302368D, 0.5555555820465088D,
                0.4444444179534912D, 0.3333333134651184D,
                0.2222222089767456D, 0.1111111044883728D
        };
        for (int index = 0; index < surfaces.length; index++) {
            int modernLevel = 8 - index;
            exact(Legacy18Movement.waterSurfaceY(0, modernLevel, false), surfaces[index],
                    "legacy surface for modern level " + modernLevel);
            exact(Legacy18Movement.waterSurfaceY(0, modernLevel, true), surfaces[0],
                    "falling water uses source height at modern level " + modernLevel);
        }
        exact(Legacy18Movement.waterSurfaceY(64, 8, false), 64.88888549804688D,
                "source surface retains old float rounding at world height");
        exact(Legacy18Movement.waterSurfaceY(64, 1, false), 64.11111450195312D,
                "shallow surface retains old float rounding at world height");
        exact(Legacy18Movement.waterSurfaceY(-1, 8, false), -0.1111111119389534D,
                "source surface below zero");
        exact(Legacy18Movement.waterSurfaceY(-1, 1, true), -0.1111111119389534D,
                "falling surface below zero");
    }

    private static void testWaterPush() {
        vector(Legacy18Movement.waterPush(new Vector3d(1, 0, 0), 0.014D),
                new Vector3d(0.014D, 0, 0), "one flow has the legacy water speed");
        vector(Legacy18Movement.waterPush(new Vector3d(2, 0, 0), 0.014D),
                new Vector3d(0.014D, 0, 0), "two equal flows do not double the push");
        vector(Legacy18Movement.waterPush(new Vector3d(0.25D, 0, 0), 0.014D),
                new Vector3d(0.014D, 0, 0), "a partial summed flow is normalized before scaling");
        Vector3d diagonal = Legacy18Movement.waterPush(new Vector3d(3, 4, 0), 0.014D);
        vector(diagonal, new Vector3d(0.0084D, 0.0112D, 0),
                "the summed current is normalized in three dimensions");
        vector(Legacy18Movement.waterPush(new Vector3d(6, 8, 0), 0.014D), diagonal,
                "repeating an unequal flow mixture preserves its direction and speed");
        vector(Legacy18Movement.waterPush(new Vector3d(0, -6, 8), 0.014D),
                new Vector3d(0, -0.0084D, 0.0112D), "falling currents retain their vertical component");
        vector(Legacy18Movement.waterPush(Vector3d.ZERO, 0.014D), Vector3d.ZERO,
                "zero or exactly cancelled currents do not manufacture a minimum push");
        vector(Legacy18Movement.waterPush(new Vector3d(9.9E-5D, 0, 0), 0.014D), Vector3d.ZERO,
                "the old vector normalization cutoff suppresses sub-1e-4 currents");
        vector(Legacy18Movement.waterPush(new Vector3d(1.01E-4D, 0, 0), 0.014D),
                new Vector3d(0.014D, 0, 0), "a current above the old normalization cutoff is normalized");
        vector(Legacy18Movement.waterPush(new Vector3d(1, 0, 0), 0.001D),
                new Vector3d(0.001D, 0, 0), "small requested speeds have no modern 0.0045 minimum push");
        vector(Legacy18Movement.waterPush(new Vector3d(1, 0, 0), 0), Vector3d.ZERO,
                "zero speed applies no push");
    }

    private static void testLilyPadLandingAndWaterSeparation() {
        BlockPos pos = new BlockPos(0, 1, 0);
        BlockState state = Blocks.LILY_PAD.getDefaultState();
        IBlockReader reader = new SingleBlockReader(pos, state);
        ISelectionContext context = ISelectionContext.dummy();
        VoxelShape legacy = Legacy18Movement.blockShape(reader, pos, state, context);
        shape(legacy, new AxisAlignedBB(0, 0, 0, 1, 0.015625D, 1),
                "lily pad blockShape uses the full-width 1/64 legacy collision box");
        shape(state.getCollisionShape(reader, pos, context),
                new AxisAlignedBB(0.0625D, 0, 0.0625D, 0.9375D, 0.09375D, 0.9375D),
                "querying legacy lily shape preserves the native collision shape");

        AxisAlignedBB pad = legacy.getBoundingBox().offset(pos);
        AxisAlignedBB falling = playerAt(1.2D);
        Vector3d landing = Legacy18Movement.clip(falling, new Vector3d(0, -0.5D, 0),
                Collections.singletonList(pad));
        vector(landing, new Vector3d(0, -0.184375D, 0), "clip lands on the actual legacy lily pad");
        AxisAlignedBB standing = falling.offset(landing);
        near(standing.minY, 1.015625D, "feet land at the legacy lily pad top");
        vector(Legacy18Movement.clip(standing, new Vector3d(0, -0.08D, 0),
                        Collections.singletonList(pad)), Vector3d.ZERO,
                "a player standing on the lily pad does not sink");

        AxisAlignedBB scan = Legacy18Movement.waterBox(standing);
        near(scan.minY, 1.4166250059604645D, "lily pad water scan starts above its collision surface");
        check(MathHelper.floor(scan.minY) == 1,
                "lily pad standing box excludes the water block below at Y=0 from the scan");
        check(!scan.intersects(new AxisAlignedBB(0, 0, 0, 1, 1, 1)),
                "lily pad standing water scan does not intersect the underlying water block");
    }

    private static void testLadderShapesAndGrazing() {
        ladder(Direction.NORTH,
                new AxisAlignedBB(0, 0, 0.875D, 1, 1, 1),
                new AxisAlignedBB(0, 0, 0.8125D, 1, 1, 1),
                new AxisAlignedBB(0.2D, 0, 0.15D, 0.8D, 1.8D, 0.75D),
                new Vector3d(0.1D, 0, 0.1D), new Vector3d(0.1D, 0, 0.0625D));
        ladder(Direction.SOUTH,
                new AxisAlignedBB(0, 0, 0, 1, 1, 0.125D),
                new AxisAlignedBB(0, 0, 0, 1, 1, 0.1875D),
                new AxisAlignedBB(0.2D, 0, 0.25D, 0.8D, 1.8D, 0.85D),
                new Vector3d(0.1D, 0, -0.1D), new Vector3d(0.1D, 0, -0.0625D));
        ladder(Direction.WEST,
                new AxisAlignedBB(0.875D, 0, 0, 1, 1, 1),
                new AxisAlignedBB(0.8125D, 0, 0, 1, 1, 1),
                new AxisAlignedBB(0.15D, 0, 0.2D, 0.75D, 1.8D, 0.8D),
                new Vector3d(0.1D, 0, 0.1D), new Vector3d(0.0625D, 0, 0.1D));
        ladder(Direction.EAST,
                new AxisAlignedBB(0, 0, 0, 0.125D, 1, 1),
                new AxisAlignedBB(0, 0, 0, 0.1875D, 1, 1),
                new AxisAlignedBB(0.25D, 0, 0.2D, 0.85D, 1.8D, 0.8D),
                new Vector3d(-0.1D, 0, 0.1D), new Vector3d(-0.0625D, 0, 0.1D));

        List<AxisAlignedBB> east = Legacy18Movement.ladderShape(Direction.EAST).toBoundingBoxList();
        AxisAlignedBB touching = new AxisAlignedBB(0.125D, 0, 0.2D, 0.725D, 1.8D, 0.8D);
        Vector3d sliding = Legacy18Movement.clip(touching, new Vector3d(-1.0E-9D, 0, 0.2D), east);
        exact(sliding.x, 0.0D, "touching ladder clips tiny penetration without an epsilon cutoff");
        vector(sliding, new Vector3d(0, 0, 0.2D), "touching ladder still permits tangential sliding");
        vector(Legacy18Movement.clip(touching.offset(0, 1, 0), new Vector3d(-0.1D, 0, 0.2D), east),
                new Vector3d(-0.1D, 0, 0.2D), "touching only a ladder's top face does not block horizontal motion");
    }

    private static void ladder(Direction facing, AxisAlignedBB legacyBounds, AxisAlignedBB nativeBounds,
                               AxisAlignedBB player, Vector3d requested, Vector3d nativeClipped) {
        shape(Legacy18Movement.ladderShape(facing), legacyBounds, facing + " ladder helper bounds");
        BlockPos pos = new BlockPos(0, 0, 0);
        for (boolean waterlogged : new boolean[]{false, true}) {
            BlockState state = Blocks.LADDER.getDefaultState().with(LadderBlock.FACING, facing)
                    .with(LadderBlock.WATERLOGGED, waterlogged);
            IBlockReader reader = new SingleBlockReader(pos, state);
            ISelectionContext context = ISelectionContext.dummy();
            VoxelShape wired = Legacy18Movement.blockShape(reader, pos, state, context);
            String label = facing + " waterlogged=" + waterlogged;
            shape(wired, legacyBounds, label + " blockShape wiring");
            VoxelShape nativeShape = state.getCollisionShape(reader, pos, context);
            shape(nativeShape, nativeBounds, label + " native shape remains 3/16");
            vector(Legacy18Movement.clip(player, requested, wired.toBoundingBoxList()), requested,
                    label + " permits grazing past the old 1/8 ladder");
            vector(Legacy18Movement.clip(player, requested, nativeShape.toBoundingBoxList()), nativeClipped,
                    label + " control fixture detects the modern 3/16 ladder collision");
        }
    }

    private static void testBlockShapeFallback() {
        BlockPos pos = new BlockPos(4, 12, -3);
        ISelectionContext context = ISelectionContext.dummy();
        BlockState stone = Blocks.STONE.getDefaultState();
        shape(Legacy18Movement.blockShape(new SingleBlockReader(pos, stone), pos, stone, context),
                new AxisAlignedBB(0, 0, 0, 1, 1, 1), "ordinary blocks retain their collision shape");
        BlockState air = Blocks.AIR.getDefaultState();
        check(Legacy18Movement.blockShape(new SingleBlockReader(pos, air), pos, air, context).isEmpty(),
                "air still has no collision shape");
        BlockState soulSand = Blocks.SOUL_SAND.getDefaultState();
        shape(Legacy18Movement.blockShape(new SingleBlockReader(pos, soulSand), pos, soulSand, context),
                new AxisAlignedBB(0, 0, 0, 1, 0.875D, 1), "soul sand retains its legacy 7/8 collision height");
    }

    private static AxisAlignedBB playerAt(double feetY) {
        return new AxisAlignedBB(0.2D, feetY, 0.2D, 0.8D, feetY + 1.8D, 0.8D);
    }

    private static void shape(VoxelShape actual, AxisAlignedBB expected, String message) {
        check(actual.toBoundingBoxList().size() == 1, message + " is a single collision box");
        box(actual.getBoundingBox(), expected, message);
    }

    private static void box(AxisAlignedBB actual, AxisAlignedBB expected, String message) {
        near(actual.minX, expected.minX, message + " minX");
        near(actual.minY, expected.minY, message + " minY");
        near(actual.minZ, expected.minZ, message + " minZ");
        near(actual.maxX, expected.maxX, message + " maxX");
        near(actual.maxY, expected.maxY, message + " maxY");
        near(actual.maxZ, expected.maxZ, message + " maxZ");
    }

    private static void vector(Vector3d actual, Vector3d expected, String message) {
        // Vector3d.normalize uses the old float-returning MathHelper.sqrt.
        check(Math.abs(actual.x - expected.x) < 1.0E-8D
                        && Math.abs(actual.y - expected.y) < 1.0E-8D
                        && Math.abs(actual.z - expected.z) < 1.0E-8D,
                message + "; expected " + expected + ", got " + actual);
    }

    private static void exact(double actual, double expected, String message) {
        check(Double.compare(actual, expected) == 0, message + "; expected " + expected + ", got " + actual);
    }

    private static void near(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < 1.0E-12D,
                message + "; expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static final class SingleBlockReader implements IBlockReader {
        private final BlockPos pos;
        private final BlockState state;

        private SingleBlockReader(BlockPos pos, BlockState state) {
            this.pos = pos;
            this.state = state;
        }

        @Override
        public TileEntity getTileEntity(BlockPos query) {
            throw new AssertionError("shape unexpectedly queried a tile entity at " + query);
        }

        @Override
        public BlockState getBlockState(BlockPos query) {
            check(pos.equals(query), "single-block reader must not query a neighbor");
            return state;
        }

        @Override
        public FluidState getFluidState(BlockPos query) {
            throw new AssertionError("shape unexpectedly queried live world fluid at " + query);
        }
    }
}
