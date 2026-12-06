package com.mentalfrostbyte.jello.util.game.world.pathing;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.IChunk;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Optional native acceleration for below-roof Nether flight; never predicts End terrain. */
public final class ToGoNetherPathfinder {
    private static final Object LOCK = new Object();
    private static final int PACK_RADIUS = 4;
    private static final int BLOCKS_PER_CHUNK = 16 * 16 * 128;
    private static boolean nativeChecked;
    private static boolean nativeAvailable;
    private static boolean modernApi;
    private static Method newContext;
    private static Method freeContext;
    private static Method insertChunkData;
    private static Method pathFind;
    private static Field segmentFinished;
    private static Field segmentPacked;
    private static long context;

    private ToGoNetherPathfinder() { }

    public static void reset() {
        synchronized (LOCK) {
            free();
        }
    }

    private static void free() {
        if (context != 0L) {
            try {
                freeContext.invoke(null, context);
            } catch (ReflectiveOperationException ignored) {
            }
        }
        context = 0L;
    }

    public static boolean isAvailable() {
        synchronized (LOCK) {
            return checkNative();
        }
    }

    public static ToGoPath plan(BlockPos start, BlockPos goal) {
        Minecraft mc = Minecraft.getInstance();
        if (start == null || goal == null || mc.world == null
                || mc.world.getDimensionKey() != World.THE_NETHER
                || start.getY() < 0 || start.getY() >= 126 || goal.getY() < 0 || goal.getY() >= 126
                || !isAvailable()) {
            return null;
        }
        synchronized (LOCK) {
            try {
                // Repack a fresh context so unloaded chunks and previous servers cannot survive in its cache.
                free();
                context = (Long) (modernApi
                        ? newContext.invoke(null, 0L, null, 1, 128, false)
                        : newContext.invoke(null, 0L));
                if (context == 0L) {
                    return null;
                }
                packChunks(mc.world, start);
                Object segment = modernApi
                        ? pathFind.invoke(null, context, start.getX(), start.getY(), start.getZ(),
                        goal.getX(), goal.getY(), goal.getZ(), true, false, 1500, true, 1000000.0D)
                        : pathFind.invoke(null, context, start.getX(), start.getY(), start.getZ(),
                        goal.getX(), goal.getY(), goal.getZ(), true, false, 1500, true);
                if (segment == null) {
                    return null;
                }
                long[] packed = (long[]) segmentPacked.get(segment);
                if (packed == null || packed.length == 0) {
                    return null;
                }
                List<BlockPos> points = new ArrayList<>(packed.length);
                for (long value : packed) {
                    ToGoSearch.Point point = ToGoSearch.unpackNative(value);
                    BlockPos pos = new BlockPos(point.x(), point.y(), point.z());
                    if (points.isEmpty() || !points.get(points.size() - 1).equals(pos)) {
                        points.add(pos);
                    }
                }
                return new ToGoPath(points, segmentFinished.getBoolean(segment));
            } catch (ReflectiveOperationException | LinkageError exception) {
                ToGoLog.warn("Native pathfinder unavailable, using Java search: "
                        + exception.getClass().getSimpleName());
                return null;
            } finally {
                free();
            }
        }
    }

    private static boolean checkNative() {
        if (nativeChecked) {
            return nativeAvailable;
        }
        nativeChecked = true;
        try {
            Class<?> type = Class.forName("dev.babbaj.pathfinder.NetherPathfinder");
            if (!Boolean.TRUE.equals(type.getMethod("isThisSystemSupported").invoke(null))) {
                return false;
            }
            try {
                newContext = type.getMethod("newContext", long.class, String.class,
                        int.class, int.class, boolean.class);
                pathFind = type.getMethod("pathFind", long.class, int.class, int.class, int.class,
                        int.class, int.class, int.class, boolean.class, boolean.class,
                        int.class, boolean.class, double.class);
                modernApi = true;
            } catch (NoSuchMethodException olderApi) {
                newContext = type.getMethod("newContext", long.class);
                pathFind = type.getMethod("pathFind", long.class, int.class, int.class, int.class,
                        int.class, int.class, int.class, boolean.class, boolean.class,
                        int.class, boolean.class);
                modernApi = false;
            }
            freeContext = type.getMethod("freeContext", long.class);
            insertChunkData = type.getMethod("insertChunkData", long.class,
                    int.class, int.class, boolean[].class);
            Class<?> segmentClass = Class.forName("dev.babbaj.pathfinder.PathSegment");
            segmentFinished = segmentClass.getField("finished");
            segmentPacked = segmentClass.getField("packed");
            nativeAvailable = true;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            nativeAvailable = false;
        }
        return nativeAvailable;
    }

    private static void packChunks(World world, BlockPos center) throws ReflectiveOperationException {
        int centerX = center.getX() >> 4;
        int centerZ = center.getZ() >> 4;
        for (int dx = -PACK_RADIUS; dx <= PACK_RADIUS; dx++) {
            for (int dz = -PACK_RADIUS; dz <= PACK_RADIUS; dz++) {
                int chunkX = centerX + dx;
                int chunkZ = centerZ + dz;
                // getChunk(x,z) returns an EmptyChunk for misses on the client. Never pack that as air.
                IChunk loaded = world.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (!(loaded instanceof Chunk) || !world.chunkExists(chunkX, chunkZ)) {
                    continue;
                }
                insertChunkData.invoke(null, context, chunkX, chunkZ, readChunk((Chunk) loaded));
            }
        }
    }

    private static boolean[] readChunk(Chunk chunk) {
        boolean[] data = new boolean[BLOCKS_PER_CHUNK];
        ChunkSection[] sections = chunk.getSections();
        for (int sectionY = 0; sectionY < 8; sectionY++) {
            int index = com.mentalfrostbyte.jello.util.game.world.WorldHeightHelper.blockYToSectionIndex(sectionY << 4);
            if (index < 0 || index >= sections.length) {
                continue;
            }
            ChunkSection section = sections[index];
            if (section == null || section.isEmpty()) {
                continue;
            }
            int baseY = sectionY << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        data[((baseY + y) << 8) | (z << 4) | x] = state.getBlock() != Blocks.AIR
                                && state.getBlock() != Blocks.CAVE_AIR && state.getBlock() != Blocks.VOID_AIR;
                    }
                }
            }
        }
        return data;
    }
}
