package com.mentalfrostbyte.jello.util.game.world;

import net.minecraft.util.math.SectionPos;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.lighting.WorldLightManager;

/** Captured 1.18+ chunk sections and light arrays that ViaBackwards clips. */
public final class ExtendedChunkData {
    private final int chunkX;
    private final int chunkZ;
    private final ChunkSection[] sections;
    private final byte[][] skyLight;
    private final byte[][] blockLight;
    private boolean sectionPayload;
    private boolean fullChunkPayload;

    public ExtendedChunkData(int chunkX, int chunkZ) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.sections = new ChunkSection[WorldHeightHelper.getSectionCount()];
        this.skyLight = new byte[WorldHeightHelper.getLightSectionCount()][];
        this.blockLight = new byte[WorldHeightHelper.getLightSectionCount()][];
    }

    public int getChunkX() { return chunkX; }
    public int getChunkZ() { return chunkZ; }

    public void setSection(int sectionIndex, ChunkSection section) {
        if (WorldHeightHelper.isSectionIndexInBounds(sectionIndex)) {
            sections[sectionIndex] = section;
            sectionPayload = true;
        }
    }

    public void setSkyLight(int lightIndex, byte[] data) {
        if (lightIndex >= 0 && lightIndex < skyLight.length) skyLight[lightIndex] = data;
    }

    public void setBlockLight(int lightIndex, byte[] data) {
        if (lightIndex >= 0 && lightIndex < blockLight.length) blockLight[lightIndex] = data;
    }

    public boolean hasSections() { return sectionPayload; }
    public int getSectionPayloadCount() { return sectionPayload ? sections.length : 0; }

    public int getNegativeSectionPayloadCount() {
        return sectionPayload ? Math.min(WorldHeightHelper.getSectionOffset(), sections.length) : 0;
    }

    public int getNonEmptySectionCount() {
        int count = 0;
        for (ChunkSection section : sections) if (!ChunkSection.isEmpty(section)) count++;
        return count;
    }

    public int getNonEmptyNegativeSectionCount() {
        int count = 0;
        for (int i = 0; i < sections.length; i++) {
            if (WorldHeightHelper.getSectionYForIndex(i) < 0 && !ChunkSection.isEmpty(sections[i])) count++;
        }
        return count;
    }

    public String describeNonEmptyNegativeSections(int limit) {
        StringBuilder result = new StringBuilder();
        int written = 0;
        int total = 0;
        for (int i = 0; i < sections.length; i++) {
            int sectionY = WorldHeightHelper.getSectionYForIndex(i);
            if (sectionY >= 0 || ChunkSection.isEmpty(sections[i])) continue;
            if (written < limit) {
                if (result.length() > 0) result.append(',');
                result.append(sectionY);
                written++;
            }
            total++;
        }
        if (total > written) result.append(",...");
        return result.length() == 0 ? "none" : result.toString();
    }

    public boolean hasLight() { return hasLight(skyLight) || hasLight(blockLight); }
    public int getLightPayloadCount() { return countLight(skyLight) + countLight(blockLight); }

    private static boolean hasLight(byte[][] light) {
        for (byte[] data : light) if (data != null) return true;
        return false;
    }

    private static int countLight(byte[][] light) {
        int count = 0;
        for (byte[] data : light) if (data != null) count++;
        return count;
    }

    /** Merge a later light update or a partial chunk packet without replacing unrelated sections. */
    public synchronized void mergeFrom(ExtendedChunkData other) {
        if (other.sectionPayload) {
            for (int i = 0; i < sections.length && i < other.sections.length; i++) {
                if (other.sections[i] != null) sections[i] = other.sections[i];
            }
            sectionPayload = true;
        }
        mergeLight(skyLight, other.skyLight);
        mergeLight(blockLight, other.blockLight);
    }

    private static void mergeLight(byte[][] target, byte[][] source) {
        for (int i = 0; i < target.length && i < source.length; i++) {
            if (source[i] != null) target[i] = source[i];
        }
    }

    /** Apply captured extended sections after the ordinary 16-section Via packet is decoded. */
    public int applySections(Chunk chunk) {
        ChunkSection[] target = chunk.getSections();
        int changed = 0;
        for (int i = 0; i < target.length && i < sections.length; i++) {
            if (sections[i] == null) continue;
            target[i] = sections[i];
            changed++;
        }
        return changed;
    }

    /** Apply signed-section light data to the now-extended native light manager. */
    public int applyLight(WorldLightManager manager) {
        return applyLightArray(manager, LightType.SKY, skyLight)
                + applyLightArray(manager, LightType.BLOCK, blockLight);
    }

    private int applyLightArray(WorldLightManager manager, LightType type, byte[][] light) {
        int changed = 0;
        for (int i = 0; i < light.length; i++) {
            byte[] data = light[i];
            if (data == null) continue;
            int sectionY = WorldHeightHelper.getRawLightBitToSectionY(i);
            NibbleArray nibble = WorldHeightHelper.isLightResetMarker(data)
                    ? new NibbleArray() : new NibbleArray(data.clone());
            manager.setData(type, SectionPos.of(chunkX, sectionY, chunkZ), nibble, true);
            changed++;
        }
        return changed;
    }
}
