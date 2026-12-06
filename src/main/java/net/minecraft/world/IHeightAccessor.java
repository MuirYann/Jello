package net.minecraft.world;

import com.mentalfrostbyte.jello.util.game.world.WorldHeightHelper;
import net.minecraft.util.math.SectionPos;

/** Vertical build bounds and section-array coordinates for the current connection. */
public interface IHeightAccessor {
    default int getMinBuildHeight() {
        return WorldHeightHelper.getMinY();
    }

    /** Total vertical size, rather than the absolute top Y coordinate. */
    default int getHeight() {
        return WorldHeightHelper.getTotalHeight();
    }

    default int getMaxBuildHeight() {
        return this.getMinBuildHeight() + this.getHeight();
    }

    default int getSectionsCount() {
        return this.getMaxSection() - this.getMinSection();
    }

    default int getMinSection() {
        return SectionPos.toChunk(this.getMinBuildHeight());
    }

    default int getMaxSection() {
        return SectionPos.toChunk(this.getMaxBuildHeight() - 1) + 1;
    }

    default int getSectionIndex(int y) {
        return this.getSectionIndexFromSectionY(SectionPos.toChunk(y));
    }

    default int getSectionIndexFromSectionY(int sectionY) {
        return sectionY - this.getMinSection();
    }

    default int getSectionYFromSectionIndex(int index) {
        return index + this.getMinSection();
    }

    default boolean isOutsideBuildHeight(int y) {
        return y < this.getMinBuildHeight() || y >= this.getMaxBuildHeight();
    }

    default boolean isInsideBuildHeight(int y) {
        return !this.isOutsideBuildHeight(y);
    }
}
