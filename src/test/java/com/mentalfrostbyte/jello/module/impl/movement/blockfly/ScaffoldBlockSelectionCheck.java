package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

import net.minecraft.block.Blocks;

/** Standalone preference/legality checks; does not create a Minecraft world or render context. */
public final class ScaffoldBlockSelectionCheck {
    private ScaffoldBlockSelectionCheck() { }

    public static void main(String[] args) {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.BLOCK.keySet().isEmpty(), "block registry initializes before block constants");
        ScaffoldBlockSelection.Preference base = preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 16);

        check(ScaffoldBlockSelection.comparePreferences(
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 1),
                preference(false, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 64)) > 0,
                "favourable beats an unfavourable stack regardless of count");
        check(ScaffoldBlockSelection.comparePreferences(
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 16),
                preference(true, false, true, 0.6D, 1.0D, 1.0D, 1.2D, 64)) > 0,
                "solid beats non-solid before later preferences");
        check(ScaffoldBlockSelection.comparePreferences(
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 16),
                preference(true, true, false, 0.6D, 1.0D, 1.0D, 1.2D, 64)) > 0,
                "full cube beats a partial collision shape before later preferences");
        check(ScaffoldBlockSelection.comparePreferences(
                preference(true, true, true, 0.4D, 1.0D, 1.0D, 1.2D, 1), base) > 0,
                "less slippery block wins before stack size");
        check(ScaffoldBlockSelection.comparePreferences(
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 1),
                preference(true, true, true, 0.6D, 0.8D, 1.0D, 1.2D, 64)) > 0,
                "jump factor nearest to one wins before stack size");
        check(ScaffoldBlockSelection.comparePreferences(
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 1),
                preference(true, true, true, 0.6D, 1.0D, 1.2D, 1.2D, 64)) > 0,
                "speed factor nearest to one wins before stack size");
        check(ScaffoldBlockSelection.comparePreferences(
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 1),
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 5.0D, 64)) > 0,
                "hardness in the neutral range wins before stack size");
        check(ScaffoldBlockSelection.comparePreferences(
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 64),
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.2D, 1)) > 0,
                "larger stack wins after equal neutral-hardness rank");
        check(ScaffoldBlockSelection.comparePreferences(
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 1.7D, 1),
                preference(true, true, true, 0.6D, 1.0D, 1.0D, 5.0D, 1)) > 0,
                "when neutral rank and count tie, hardness nearer to 1.7 wins");

        ScaffoldBlockSelection.Preference legalFallback = preference(false, false, false, 0.7D, 0.9D, 0.9D, 0.2D, 8);
        check(ScaffoldBlockSelection.comparePreferences(legalFallback, base) < 0,
                "unfavourable blocks remain rankable as lower-priority fallback candidates");
        check(ScaffoldBlockSelection.isAllowedBlock(Blocks.STONE), "stone remains allowed");
        check(!ScaffoldBlockSelection.isAllowedBlock(Blocks.SAND), "falling blocks are not allowed");
        check(!ScaffoldBlockSelection.isAllowedBlock(Blocks.TNT), "TNT is not allowed");
        check(!ScaffoldBlockSelection.isAllowedBlock(Blocks.COBWEB), "cobweb is not allowed");
        check(!ScaffoldBlockSelection.isAllowedBlock(Blocks.NETHER_PORTAL), "nether portal is not allowed");
        check(!ScaffoldBlockSelection.isAllowedBlock(null), "null block is not allowed");

        System.out.println("ScaffoldBlockSelectionCheck: all checks passed");
    }

    private static ScaffoldBlockSelection.Preference preference(boolean favourable, boolean solid, boolean fullCube,
                                                               double slipperiness, double jumpFactor,
                                                               double speedFactor, double hardness, int count) {
        return new ScaffoldBlockSelection.Preference(favourable, solid, fullCube, slipperiness, jumpFactor,
                speedFactor, hardness, count);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
