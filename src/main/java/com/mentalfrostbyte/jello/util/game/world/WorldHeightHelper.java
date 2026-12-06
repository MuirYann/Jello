package com.mentalfrostbyte.jello.util.game.world;

import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;

/**
 * Build-height and raw-packet layout helpers for the native 1.16.4 world shell.
 *
 * <p>The client stores 24 sections for 1.18+ targets: section index 0 is section
 * Y=-4 and index 4 is the legacy Y=0 section. Native packets remain 1.16.4;
 * extended chunk/light data is captured before ViaBackwards clips it.</p>
 */
public final class WorldHeightHelper {
    private static final int LEGACY_MIN_Y = 0;
    private static final int LEGACY_MAX_Y = 256;
    private static final int LEGACY_SECTION_COUNT = 16;
    private static final int EXTENDED_MIN_Y = -64;
    private static final int EXTENDED_MAX_Y = 320;
    private static final int EXTENDED_SECTION_COUNT = 24;
    private static final int EXTENDED_SECTION_OFFSET = 4;

    private WorldHeightHelper() { }

    public static ProtocolVersion getTargetVersionSafe() {
        try {
            ProtocolVersion version = JelloPortal.getVersion();
            return version == null ? ProtocolVersion.v1_16_4 : version;
        } catch (Throwable ignored) {
            return ProtocolVersion.v1_16_4;
        }
    }

    public static boolean isExtendedHeight() {
        return isSupportedExtendedTarget(getTargetVersionSafe());
    }

    public static boolean isSupportedExtendedTarget(ProtocolVersion version) {
        return version != null && version.newerThanOrEqualTo(ProtocolVersion.v1_18)
                && !version.getName().startsWith("26.3");
    }

    public static boolean canUseRawExtendedChunks() {
        return isExtendedHeight() && isRawPacketSupported();
    }

    public static boolean isRawPacketSupported() {
        return isWithinSupportedRawRange(getTargetVersionSafe());
    }

    public static boolean isWithinSupportedRawRange(ProtocolVersion version) {
        return isSupportedExtendedTarget(version);
    }

    public static boolean hasExtendedPacketLayout(ProtocolVersion version) {
        return isSupportedExtendedTarget(version);
    }

    public static boolean isRawChunkPacket(int packetId) {
        return canUseRawExtendedChunks() && packetId == getRawChunkPacketId(getTargetVersionSafe());
    }

    public static boolean isRawLightPacket(int packetId) {
        return canUseRawExtendedChunks() && packetId == getRawLightPacketId(getTargetVersionSafe());
    }

    public static boolean isRawBlockUpdatePacket(int packetId) {
        return canUseRawExtendedChunks() && packetId == getRawBlockUpdatePacketId(getTargetVersionSafe());
    }

    public static boolean isRawSectionBlocksUpdatePacket(int packetId) {
        return canUseRawExtendedChunks() && packetId == getRawSectionBlocksUpdatePacketId(getTargetVersionSafe());
    }

    public static boolean isRawBlockDestructionPacket(int packetId) {
        return canUseRawExtendedChunks() && packetId == getRawBlockDestructionPacketId(getTargetVersionSafe());
    }

    /** Clientbound PLAY packet ID for LEVEL_CHUNK_WITH_LIGHT. */
    public static int getRawChunkPacketId(ProtocolVersion version) {
        if (is26_1OrNewer(version)) return 45; // 26.1 and 26.2 share the 26.1 packet table.
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_9)) return 44;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_5)) return 39;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_2)) return 40;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_5)) return 39;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_2)) return 37;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_4)) return 36;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_3)) return 32;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_1)) return 33;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19)) return 31;
        return 34;
    }

    /** Clientbound PLAY packet ID for LIGHT_UPDATE. */
    public static int getRawLightPacketId(ProtocolVersion version) {
        if (is26_1OrNewer(version)) return 48;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_9)) return 47;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_5)) return 42;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_2)) return 43;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_5)) return 42;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_2)) return 40;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_4)) return 39;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_3)) return 35;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_1)) return 36;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19)) return 34;
        return 37;
    }

    public static int getRawBlockUpdatePacketId(ProtocolVersion version) {
        if (is26_1OrNewer(version)) return 8;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_5)) return 8;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_2)) return 9;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_5)) return 9;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_3)) return 9;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_2)) return 9;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_4)) return 10;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_1)) return 9;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19)) return 9;
        return 12;
    }

    public static int getRawSectionBlocksUpdatePacketId(ProtocolVersion version) {
        if (is26_1OrNewer(version)) return 84;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_9)) return 82;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_5)) return 77;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_2)) return 78;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_5)) return 73;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_3)) return 71;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_2)) return 69;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_4)) return 67;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_3)) return 63;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_1)) return 64;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19)) return 61;
        return 63;
    }

    public static int getRawBlockDestructionPacketId(ProtocolVersion version) {
        if (is26_1OrNewer(version)) return 5;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_5)) return 5;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_21_2)) return 6;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_5)) return 6;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_3)) return 6;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_20_2)) return 6;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_4)) return 7;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19_1)) return 6;
        if (version.newerThanOrEqualTo(ProtocolVersion.v1_19)) return 6;
        return 9;
    }

    private static boolean is26_1OrNewer(ProtocolVersion version) {
        if (version == null) return false;
        String name = version.getName();
        return name.startsWith("26.1") || name.startsWith("26.2");
    }

    public static boolean hasSectionBlocksUpdateSuppressLight(ProtocolVersion version) {
        return version.olderThan(ProtocolVersion.v1_20);
    }

    public static boolean isTranslatedBlockYInBounds(int y) {
        return y >= 0 && y <= 255;
    }

    public static boolean isTranslatedSectionInBounds(int sectionY) {
        return sectionY >= 0 && sectionY < LEGACY_SECTION_COUNT;
    }

    public static int blockPosX(long packed) { return (int) (packed >> 38); }
    public static int blockPosY(long packed) { return (int) (packed << 52 >> 52); }
    public static int blockPosZ(long packed) { return (int) (packed << 26 >> 38); }
    public static int sectionPosX(long packed) { return (int) (packed >> 42); }
    public static int sectionPosY(long packed) { return (int) (packed << 44 >> 44); }
    public static int sectionPosZ(long packed) { return (int) (packed << 22 >> 42); }

    public static int getMinY() { return isExtendedHeight() ? EXTENDED_MIN_Y : LEGACY_MIN_Y; }
    public static int getMaxY() { return isExtendedHeight() ? EXTENDED_MAX_Y : LEGACY_MAX_Y; }
    public static int getTotalHeight() { return getMaxY() - getMinY(); }
    public static int getSectionCount() { return isExtendedHeight() ? EXTENDED_SECTION_COUNT : LEGACY_SECTION_COUNT; }
    public static int getSectionOffset() { return isExtendedHeight() ? EXTENDED_SECTION_OFFSET : 0; }
    public static int getMinSection() { return getMinY() >> 4; }
    public static int getMaxSection() { return getMaxY() >> 4; }
    public static boolean isYOutOfBounds(int y) { return y < getMinY() || y >= getMaxY(); }
    public static int sectionToIndex(int sectionY) { return sectionY + getSectionOffset(); }
    public static int blockYToSectionIndex(int y) { return (y >> 4) + getSectionOffset(); }
    public static int sectionToBlockY(int index) { return (index - getSectionOffset()) << 4; }
    public static int sectionToIndexForWorld(int sectionY) { return sectionToIndex(sectionY); }
    public static int blockYToIndex(int y) { return blockYToSectionIndex(y); }
    public static int getIndexForSectionY(int sectionY) { return sectionToIndex(sectionY); }
    public static int getSectionYForIndex(int index) { return index - getSectionOffset(); }
    public static int getBlockYForSectionY(int sectionY) { return sectionY << 4; }
    public static int getSectionYForBlockY(int y) { return y >> 4; }
    public static boolean isSectionIndexInBounds(int index) { return index >= 0 && index < getSectionCount(); }
    public static boolean isSectionYInBounds(int sectionY) { return sectionY >= getMinSection() && sectionY < getMaxSection(); }
    public static int getRawChunkSectionCount() { return getSectionCount(); }
    public static int getRawChunkMinSection() { return getMinSection(); }
    public static int getRawChunkMaxSection() { return getMaxSection(); }
    public static int getLightSectionCount() { return getSectionCount() + 2; }
    public static int getLightMinSection() { return getMinSection() - 1; }
    public static int getTranslatedSectionCount() { return LEGACY_SECTION_COUNT; }
    public static int getTranslatedLightSectionCount() { return LEGACY_SECTION_COUNT + 2; }
    public static int getTranslatedLightMinSection() { return -1; }
    public static int getRawLightBitToSectionY(int bitIndex) { return getLightMinSection() + bitIndex; }
    public static int getRawLightSectionYToBit(int sectionY) { return sectionY - getLightMinSection(); }
    public static int translatedSectionToIndex(int sectionY) { return sectionY + getSectionOffset(); }
    public static int translatedLightSectionY(int bitIndex) { return -1 + bitIndex; }
    public static byte[] fullSkyLightArray() {
        byte[] data = new byte[2048];
        java.util.Arrays.fill(data, (byte) 0xFF);
        return data;
    }
    public static byte[] emptyLightArray() { return new byte[2048]; }
    public static boolean isLightResetMarker(byte[] data) { return data != null && data.length == 0; }
    public static byte[] lightResetMarker() { return new byte[0]; }
    public static int getHeightmapBits() { return 9; }
    public static int getHeightmapSize() { return 256; }
    public static int heightmapStorageValue(int absoluteHeight) { return absoluteHeight - getMinY(); }
    public static int heightmapWorldValue(int storedHeight) { return storedHeight + getMinY(); }
    public static int getHighestBuildY() { return getMaxY() - 1; }
    public static int getLowestBuildY() { return getMinY(); }
    public static boolean isLegacyHeight() { return !isExtendedHeight(); }
    public static boolean is1_20_2OrNewer(ProtocolVersion version) { return version.newerThanOrEqualTo(ProtocolVersion.v1_20_2); }
    public static boolean is1_20_4OrOlder(ProtocolVersion version) { return version.olderThan(ProtocolVersion.v1_20_5); }
    public static int getDefaultBlockGlobalPaletteBits() { return 15; }
    public static int getDefaultBiomeGlobalPaletteBits() { return 6; }
    public static boolean shouldUseChunkType1202(ProtocolVersion version) {
        return version.newerThanOrEqualTo(ProtocolVersion.v1_20_2) && version.olderThan(ProtocolVersion.v1_21_5);
    }
    public static boolean shouldUseChunkType1_21_5(ProtocolVersion version) {
        return version.newerThanOrEqualTo(ProtocolVersion.v1_21_5) && !is26_1OrNewer(version);
    }
    public static boolean shouldUseChunkType26_1(ProtocolVersion version) { return is26_1OrNewer(version); }
    public static boolean isConnectedTo117Plus() { return getTargetVersionSafe().newerThanOrEqualTo(ProtocolVersion.v1_17); }
    public static boolean shouldInjectRawChunkPacket(int id) { return isRawChunkPacket(id) || isRawLightPacket(id); }
    public static boolean isTranslatedNativePacket() { return false; }
}
