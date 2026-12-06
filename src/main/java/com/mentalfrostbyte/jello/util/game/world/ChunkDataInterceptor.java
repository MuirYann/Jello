package com.mentalfrostbyte.jello.util.game.world;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.data.MappingData;
import com.viaversion.viaversion.api.minecraft.chunks.Chunk;
import com.viaversion.viaversion.api.minecraft.chunks.ChunkSection;
import com.viaversion.viaversion.api.minecraft.chunks.DataPalette;
import com.viaversion.viaversion.api.minecraft.chunks.PaletteType;
import com.viaversion.viaversion.api.protocol.ProtocolPathEntry;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType1_18;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType1_20_2;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType1_21_5;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType26_1;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Snapshots extended sections and their light before ViaBackwards reduces a modern
 * chunk to the legacy 0..255 packet format.
 */
public final class ChunkDataInterceptor extends ChannelInboundHandlerAdapter {
    public static final String HANDLER_NAME = "sigma-extended-chunk-interceptor";

    private final UserConnection user;
    private final ConcurrentHashMap<Integer, Integer> blockStateCache = new ConcurrentHashMap<>();
    private volatile ProtocolVersion mappingTarget;
    private volatile List<ProtocolPathEntry> mappingPath;

    public ChunkDataInterceptor(UserConnection user) {
        this.user = user;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
        if (!(message instanceof ByteBuf) || user == null) {
            super.channelRead(ctx, message);
            return;
        }

        ByteBuf input = (ByteBuf) message;
        int readerIndex = input.readerIndex();
        try {
            ProtocolVersion target = user.getProtocolInfo().serverProtocolVersion();
            if (target == null || !WorldHeightHelper.isSupportedExtendedTarget(target)) {
                super.channelRead(ctx, message);
                return;
            }
            int packetId = readVarInt(input);
            if (packetId == WorldHeightHelper.getRawChunkPacketId(target)) {
                ExtendedChunkData data = readChunkWithLight(input, target);
                if (data != null) ExtendedChunkDataStore.put(user, data);
            } else if (packetId == WorldHeightHelper.getRawLightPacketId(target)) {
                ExtendedChunkData data = readLightUpdate(input);
                if (data != null) ExtendedChunkDataStore.put(user, data);
            } else if (packetId == WorldHeightHelper.getRawBlockUpdatePacketId(target)) {
                readBlockUpdate(input);
            } else if (packetId == WorldHeightHelper.getRawSectionBlocksUpdatePacketId(target)) {
                readSectionBlocksUpdate(input);
            }
        } catch (Throwable ignored) {
            // This is an observer, not a decoder. Never consume or cancel a packet if
            // a future server alters its payload layout; the ordinary Via path remains authoritative.
        } finally {
            input.readerIndex(readerIndex);
        }
        super.channelRead(ctx, message);
    }

    private ExtendedChunkData readChunkWithLight(ByteBuf input, ProtocolVersion target) throws Exception {
        Chunk chunk = createChunkType(target).read(input);
        ExtendedChunkData data = new ExtendedChunkData(chunk.getX(), chunk.getZ());
        ChunkSection[] sections = chunk.getSections();
        int rawMinSection = WorldHeightHelper.getRawChunkMinSection();

        for (int i = 0; i < sections.length && i < WorldHeightHelper.getRawChunkSectionCount(); i++) {
            int sectionY = rawMinSection + i;
            // Sections 0..15 are already translated by Via into the normal native chunk packet.
            if (WorldHeightHelper.isTranslatedSectionInBounds(sectionY)) continue;
            data.setSection(WorldHeightHelper.sectionToIndex(sectionY), convertSection(sections[i], sectionY));
        }

        if (input.isReadable()) readLightPayload(input, data);
        return data;
    }

    private Type<Chunk> createChunkType(ProtocolVersion target) {
        if (WorldHeightHelper.shouldUseChunkType26_1(target)) {
            return new ChunkType26_1(WorldHeightHelper.getRawChunkSectionCount(),
                    WorldHeightHelper.getDefaultBlockGlobalPaletteBits(),
                    WorldHeightHelper.getDefaultBiomeGlobalPaletteBits());
        }
        if (WorldHeightHelper.shouldUseChunkType1_21_5(target)) {
            return new ChunkType1_21_5(WorldHeightHelper.getRawChunkSectionCount(),
                    WorldHeightHelper.getDefaultBlockGlobalPaletteBits(),
                    WorldHeightHelper.getDefaultBiomeGlobalPaletteBits());
        }
        if (WorldHeightHelper.shouldUseChunkType1202(target)) {
            return new ChunkType1_20_2(WorldHeightHelper.getRawChunkSectionCount(),
                    WorldHeightHelper.getDefaultBlockGlobalPaletteBits(),
                    WorldHeightHelper.getDefaultBiomeGlobalPaletteBits());
        }
        return new ChunkType1_18(WorldHeightHelper.getRawChunkSectionCount(),
                WorldHeightHelper.getDefaultBlockGlobalPaletteBits(),
                WorldHeightHelper.getDefaultBiomeGlobalPaletteBits());
    }

    private net.minecraft.world.chunk.ChunkSection convertSection(ChunkSection source, int sectionY) {
        if (source == null) return null;
        DataPalette palette = source.palette(PaletteType.BLOCKS);
        if (palette == null) return null;

        net.minecraft.world.chunk.ChunkSection target = new net.minecraft.world.chunk.ChunkSection(sectionY << 4);
        boolean nonAir = false;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int rawId = palette.idAt(x, y, z);
                    BlockState state = nativeState(rawId);
                    if (!state.isAir()) {
                        target.setBlockState(x, y, z, state, false);
                        nonAir = true;
                    }
                }
            }
        }
        return nonAir ? target : null;
    }

    private BlockState nativeState(int sourceStateId) {
        int stateId = blockStateCache.computeIfAbsent(sourceStateId, this::mapStateIdToNative);
        BlockState state = Block.BLOCK_STATE_IDS.getByValue(stateId);
        return state == null ? Blocks.STONE.getDefaultState() : state;
    }

    private int mapStateIdToNative(int sourceStateId) {
        ProtocolVersion target = user.getProtocolInfo().serverProtocolVersion();
        if (target == null) return sourceStateId;
        List<ProtocolPathEntry> path = mappingPath;
        if (!target.equals(mappingTarget) || path == null) {
            synchronized (this) {
                if (!target.equals(mappingTarget) || mappingPath == null) {
                    mappingTarget = target;
                    mappingPath = Via.getManager().getProtocolManager().getProtocolPath(ProtocolVersion.v1_16_4, target);
                }
                path = mappingPath;
            }
        }
        if (path == null) return sourceStateId;

        int stateId = sourceStateId;
        // Via stores the negotiated route from the native protocol toward the server;
        // clientbound block-state mappings are applied in the opposite direction.
        for (int i = path.size() - 1; i >= 0; i--) {
            MappingData mappingData = path.get(i).protocol().getMappingData();
            if (mappingData == null || mappingData.getBlockStateMappings() == null) continue;
            int mapped = mappingData.getNewBlockStateId(stateId);
            if (mapped >= 0) stateId = mapped;
        }
        return stateId;
    }

    private void readBlockUpdate(ByteBuf input) {
        long packedPosition = input.readLong();
        int stateId = readVarInt(input);
        applyRawBlockState(packedPosition, stateId);
    }

    private void readSectionBlocksUpdate(ByteBuf input) {
        long packedSection = input.readLong();
        input.readBoolean(); // suppress light updates
        int count = readVarInt(input);
        if (count < 0 || count > 4096) throw new IllegalArgumentException("Invalid section block update count " + count);
        int sectionX = WorldHeightHelper.sectionPosX(packedSection);
        int sectionY = WorldHeightHelper.sectionPosY(packedSection);
        int sectionZ = WorldHeightHelper.sectionPosZ(packedSection);
        for (int i = 0; i < count; ++i) {
            long encoded = readVarLong(input);
            int local = (int) (encoded & 4095L);
            int stateId = (int) (encoded >>> 12);
            long packedPosition = (((long) (sectionX * 16 + (local & 15))) & 0x3FFFFFFL) << 38
                    | (((long) (sectionZ * 16 + ((local >>> 4) & 15))) & 0x3FFFFFFL) << 12
                    | (((long) (sectionY * 16 + ((local >>> 8) & 15))) & 0xFFFL);
            applyRawBlockState(packedPosition, stateId);
        }
    }

    private void applyRawBlockState(long packedPosition, int sourceStateId) {
        int y = WorldHeightHelper.blockPosY(packedPosition);
        if (y >= 0 || WorldHeightHelper.isYOutOfBounds(y)) return;
        BlockState state = nativeState(sourceStateId);
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        if (client == null) return;
        Runnable update = () -> {
            if (client.world != null) {
                client.world.invalidateRegionAndSetBlock(new net.minecraft.util.math.BlockPos(
                        WorldHeightHelper.blockPosX(packedPosition), y,
                        WorldHeightHelper.blockPosZ(packedPosition)), state);
            }
        };
        client.execute(update);
    }
    private ExtendedChunkData readLightUpdate(ByteBuf input) {
        int chunkX = readVarInt(input);
        int chunkZ = readVarInt(input);
        ExtendedChunkData data = new ExtendedChunkData(chunkX, chunkZ);
        readLightPayload(input, data);
        return data;
    }

    private static void readLightPayload(ByteBuf input, ExtendedChunkData data) {
        if (!input.isReadable()) return;
        input.readBoolean(); // trust edges
        long[] skyMask = readLongArray(input);
        long[] blockMask = readLongArray(input);
        long[] emptySkyMask = readLongArray(input);
        long[] emptyBlockMask = readLongArray(input);
        applyResetMask(data, true, emptySkyMask);
        applyResetMask(data, false, emptyBlockMask);
        readLightArrays(input, data, true, skyMask);
        readLightArrays(input, data, false, blockMask);
    }

    private static void applyResetMask(ExtendedChunkData data, boolean sky, long[] mask) {
        for (int i = 0; i < WorldHeightHelper.getLightSectionCount(); i++) {
            if (!isBitSet(mask, i)) continue;
            if (sky) data.setSkyLight(i, WorldHeightHelper.lightResetMarker());
            else data.setBlockLight(i, WorldHeightHelper.lightResetMarker());
        }
    }

    private static void readLightArrays(ByteBuf input, ExtendedChunkData data, boolean sky, long[] mask) {
        int count = readVarInt(input);
        int read = 0;
        for (int i = 0; i < WorldHeightHelper.getLightSectionCount() && read < count; i++) {
            if (!isBitSet(mask, i)) continue;
            byte[] light = readByteArray(input);
            if (light.length == 2048) {
                if (sky) data.setSkyLight(i, light);
                else data.setBlockLight(i, light);
            }
            read++;
        }
        while (read < count) {
            readByteArray(input);
            read++;
        }
    }

    private static long[] readLongArray(ByteBuf input) {
        int length = readVarInt(input);
        if (length < 0 || length > 64) throw new IllegalArgumentException("Invalid light mask length " + length);
        long[] result = new long[length];
        for (int i = 0; i < length; i++) result[i] = input.readLong();
        return result;
    }

    private static byte[] readByteArray(ByteBuf input) {
        int length = readVarInt(input);
        if (length < 0 || length > 2048) throw new IllegalArgumentException("Invalid light array length " + length);
        byte[] result = new byte[length];
        input.readBytes(result);
        return result;
    }

    private static boolean isBitSet(long[] mask, int bit) {
        int index = bit >> 6;
        return index >= 0 && index < mask.length && (mask[index] & (1L << (bit & 63))) != 0;
    }

    private static long readVarLong(ByteBuf input) {
        long value = 0L;
        int shift = 0;
        byte current;
        do {
            current = input.readByte();
            value |= (long) (current & 0x7F) << shift;
            shift += 7;
            if (shift >= 70) throw new IllegalArgumentException("VarLong too long");
        } while ((current & 0x80) != 0);
        return value;
    }

    private static int readVarInt(ByteBuf input) {
        int value = 0;
        int shift = 0;
        byte current;
        do {
            current = input.readByte();
            value |= (current & 0x7f) << shift;
            shift += 7;
            if (shift >= 35) throw new IllegalArgumentException("VarInt too long");
        } while ((current & 0x80) != 0);
        return value;
    }
}
