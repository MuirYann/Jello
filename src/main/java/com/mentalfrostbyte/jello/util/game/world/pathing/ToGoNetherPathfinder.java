package com.mentalfrostbyte.jello.util.game.world.pathing;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Optional nether pathfinder bridge.
 *
 * <p>The native jar is not a compile-time dependency: it is looked up at
 * runtime, so the project still compiles on any IDE/platform without the
 * library.  If the native bridge is missing or fails to load, ToGo falls back
 * to Sigma's pure-Java A* planner.</p>
 *
 * <p>The bundled native jar contains x86_64/aarch64 natives for Windows,
 * Linux and macOS, so this path is not Windows-only.</p>
 */
public final class ToGoNetherPathfinder {
    private static final Object LOCK = new Object();
    private static final int PACK_RADIUS = 4;
    private static final int BLOCKS_PER_CHUNK = 16 * 16 * 128;

    private static boolean nativeChecked;
    private static boolean nativeAvailable;
    private static Method isSupported;
    private static Method newContext;
    private static Method freeContext;
    private static Method insertChunkData;
    private static Method cullFarChunks;
    private static Method pathFind;
    private static Field segmentFinished;
    private static Field segmentPacked;

    private static long context = 0L;
    private static boolean contextFailed = false;

    private ToGoNetherPathfinder() {
    }

    public static void reset() {
        synchronized (LOCK) {
            if (context != 0L) {
                try {
                    if (freeContext != null) {
                        freeContext.invoke(null, context);
                    }
                } catch (Throwable ignored) {
                }
            }
            context = 0L;
            contextFailed = false;
        }
    }

    public static boolean isAvailable() {
        synchronized (LOCK) {
            return checkNative();
        }
    }

    /**
     * Returns {@code null} when the optional native planner is unavailable or
     * the world is not the nether, so the caller can fall back to Sigma's A*.
     */
    public static ToGoPath plan(BlockPos start, BlockPos goal) {
        if (start == null || goal == null || !isAvailable()) {
            return null;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.world == null || mc.world.getDimensionKey() != World.THE_NETHER) {
            return null;
        }

        synchronized (LOCK) {
            try {
                ensureContext();
                packChunks(mc.world, start);
                Object segment = pathFind.invoke(null, context,
                        start.getX(), start.getY(), start.getZ(),
                        goal.getX(), goal.getY(), goal.getZ(),
                        true,
                        false,
                        1500,
                        true);
                if (segment == null) {
                    return ToGoPath.empty();
                }

                boolean finished = segmentFinished.getBoolean(segment);
                long[] packed = (long[]) segmentPacked.get(segment);
                if (packed == null || packed.length == 0) {
                    return ToGoPath.empty();
                }

                List<BlockPos> points = new ArrayList<>(packed.length);
                for (long value : packed) {
                    BlockPos pos = unpack(value);
                    if (points.isEmpty() || !points.get(points.size() - 1).equals(pos)) {
                        points.add(pos);
                    }
                }

                // Older native segment packing leaves Y at zero for legacy
                // callers.  Keep the native X/Z route but restore a usable
                // vertical profile between the requested Y values.
                boolean yMissing = true;
                for (BlockPos point : points) {
                    if (point.getY() != 0) {
                        yMissing = false;
                        break;
                    }
                }
                if (yMissing && !points.isEmpty()) {
                    int startY = start.getY();
                    int goalY = goal.getY();
                    for (int i = 0; i < points.size(); i++) {
                        double t = points.size() == 1 ? 1.0D : (double) i / (double) (points.size() - 1);
                        int y = (int) Math.round(startY + (goalY - startY) * t);
                        BlockPos point = points.get(i);
                        points.set(i, new BlockPos(point.getX(), y, point.getZ()));
                    }
                }
                return new ToGoPath(points, finished);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    private static boolean checkNative() {
        if (nativeChecked) {
            return nativeAvailable;
        }
        nativeChecked = true;
        try {
            Class<?> clazz = Class.forName("dev.babbaj.pathfinder.NetherPathfinder");
            isSupported = clazz.getMethod("isThisSystemSupported");
            nativeAvailable = Boolean.TRUE.equals(isSupported.invoke(null));
            if (!nativeAvailable) {
                return false;
            }

            newContext = clazz.getMethod("newContext", long.class);
            freeContext = clazz.getMethod("freeContext", long.class);
            insertChunkData = clazz.getMethod("insertChunkData", long.class, int.class, int.class, boolean[].class);
            cullFarChunks = clazz.getMethod("cullFarChunks", long.class, int.class, int.class, int.class);
            pathFind = clazz.getMethod("pathFind", long.class,
                    int.class, int.class, int.class,
                    int.class, int.class, int.class,
                    boolean.class, boolean.class, int.class, boolean.class);

            Class<?> segmentClass = Class.forName("dev.babbaj.pathfinder.PathSegment");
            segmentFinished = segmentClass.getField("finished");
            segmentPacked = segmentClass.getField("packed");
            return true;
        } catch (Throwable ignored) {
            nativeAvailable = false;
            return false;
        }
    }

    private static void ensureContext() throws Exception {
        if (context != 0L || contextFailed) {
            return;
        }
        context = (Long) newContext.invoke(null, 0L);
        if (context == 0L) {
            contextFailed = true;
        }
    }

    private static void packChunks(World world, BlockPos center) throws Exception {
        int centerX = center.getX() >> 4;
        int centerZ = center.getZ() >> 4;
        for (int dx = -PACK_RADIUS; dx <= PACK_RADIUS; dx++) {
            for (int dz = -PACK_RADIUS; dz <= PACK_RADIUS; dz++) {
                int chunkX = centerX + dx;
                int chunkZ = centerZ + dz;
                Chunk chunk = world.getChunk(chunkX, chunkZ);
                if (chunk == null || chunk.getSections() == null) {
                    continue;
                }
                boolean[] data = readChunk(chunk);
                insertChunkData.invoke(null, context, chunkX, chunkZ, data);
            }
        }

        try {
            cullFarChunks.invoke(null, context, centerX, centerZ, 512);
        } catch (Throwable ignored) {
        }
    }

    private static boolean[] readChunk(Chunk chunk) {
        boolean[] data = new boolean[BLOCKS_PER_CHUNK];
        ChunkSection[] sections = chunk.getSections();
        for (int sectionY = 0; sectionY < sections.length && sectionY < 8; sectionY++) {
            ChunkSection section = sections[sectionY];
            if (section == null || section.isEmpty()) {
                continue;
            }
            int baseY = sectionY << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        boolean solid = state.getBlock() != Blocks.AIR
                                && state.getBlock() != Blocks.CAVE_AIR
                                && state.getBlock() != Blocks.VOID_AIR;
                        if (solid) {
                            data[((baseY + y) << 8) | (z << 4) | x] = true;
                        }
                    }
                }
            }
        }
        return data;
    }

    private static BlockPos unpack(long packed) {
        int x = (int) (packed >> 38);
        int y = (int) ((packed >> 12) & 0xFFFL);
        int z = (int) (packed & 0x3FFFFFFL);
        if (z >= 0x2000000) {
            z -= 0x4000000;
        }
        return new BlockPos(x, y, z);
    }
}
