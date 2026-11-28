package com.mentalfrostbyte.jello.module.impl.gui.jello.minimap;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.impl.gui.jello.MiniMap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.Heightmap;
import org.lwjgl.BufferUtils;

import java.nio.Buffer;
import java.nio.ByteBuffer;

public class MinimapChunkHandler {
    public Chunk chunk;
    public ByteBuffer chunkBuffer;
    public boolean isBufferUpdated;
    private int lastSampleY = Integer.MIN_VALUE;

    public MinimapChunkHandler(Chunk var1) {
        this.chunk = var1;
        this.chunkBuffer = BufferUtils.createByteBuffer(768);
        this.updateChunkBuffer();
    }

    public void updateChunkBuffer() {
        this.chunkBuffer = BufferUtils.createByteBuffer(768);
        int chunkPosX = this.chunk.getPos().x * 16;
        int chunkPosZ = this.chunk.getPos().z * 16;
        boolean slicedByPlayer = MiniMap.mc.world.getDimensionKey() == net.minecraft.world.World.THE_NETHER
                && MiniMap.mc.player != null;
        int sampleY = slicedByPlayer
                ? (int) Math.floor(MiniMap.mc.player.getPosY())
                : 64;
        this.lastSampleY = sampleY;

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (!slicedByPlayer) {
                    sampleY = this.chunk.getHeightmap(Heightmap.Type.WORLD_SURFACE).getHeight(x, z) - 1;
                }
                BlockPos blockPos = new BlockPos(chunkPosX + x, sampleY, chunkPosZ + z);
                int waypoint = Client.getInstance().waypointsManager
                        .getWaypointHeight(blockPos, true);
                this.chunkBuffer.put((byte) (waypoint >> 16 & 0xFF));
                this.chunkBuffer.put((byte) (waypoint >> 8 & 0xFF));
                this.chunkBuffer.put((byte) (waypoint & 0xFF));
            }
        }

        ((Buffer) this.chunkBuffer).flip();
        this.isBufferUpdated = this.areNeighboringChunksLoaded();
    }

    public void checkAndUpdateBuffer() {
        if (MiniMap.mc.world.getDimensionKey() == net.minecraft.world.World.THE_NETHER
                && MiniMap.mc.player != null) {
            int playerY = (int) Math.floor(MiniMap.mc.player.getPosY());
            if (playerY != this.lastSampleY) {
                this.lastSampleY = playerY;
                this.updateChunkBuffer();
                return;
            }
        }
        if (!this.isBufferUpdated && this.areNeighboringChunksLoaded()) {
            this.updateChunkBuffer();
        }
    }

    private boolean areNeighboringChunksLoaded() {
        Chunk chunkNorth = MiniMap.mc.world.getChunk(this.chunk.getPos().x, this.chunk.getPos().z + 1);
        Chunk chunkSouth = MiniMap.mc.world.getChunk(this.chunk.getPos().x, this.chunk.getPos().z - 1);
        return chunkNorth != null && chunkNorth.loaded && chunkSouth != null && chunkSouth.loaded;
    }

    public boolean matchesChunk(Chunk otherChunk) {
        return otherChunk.getPos().x == this.chunk.getPos().x && otherChunk.getPos().z == this.chunk.getPos().z;
    }
}
