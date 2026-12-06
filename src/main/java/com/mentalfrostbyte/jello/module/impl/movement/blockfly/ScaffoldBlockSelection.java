/*
 * Behaviour adapted from LiquidBounce's ScaffoldBlockItemSelection and ItemStackComparators,
 * revision 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335. Copyright (c) 2015 - 2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FallingBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;

/** Behaviour adapter for LiquidBounce's ScaffoldBlockItemSelection and block preference chain. */
public final class ScaffoldBlockSelection {
    private static final double IDEAL_HARDNESS = 1.7D;
    private static final double GOOD_HARDNESS_MIN = 0.8D;
    private static final double GOOD_HARDNESS_MAX = 2.0D;

    private ScaffoldBlockSelection() { }

    /**
     * Whether a stack may be used at all. Unfavourable blocks are deliberately not rejected here: they remain
     * available as a fallback when no more favourable legal block is present.
     */
    public static boolean isValid(ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.world == null || mc.player == null || stack == null || stack.isEmpty()
                || !(stack.getItem() instanceof BlockItem)) {
            return false;
        }
        Block block = ((BlockItem) stack.getItem()).getBlock();
        return isAllowedBlock(block)
                && block.getDefaultState().isTopSolid(mc.world, BlockPos.ZERO, mc.player, Direction.UP);
    }

    /** Package-private so legality can be checked without bootstrapping a Minecraft world. */
    static boolean isAllowedBlock(Block block) {
        return block != null && !(block instanceof FallingBlock) && block != Blocks.TNT && block != Blocks.COBWEB
                && block != Blocks.NETHER_PORTAL;
    }

    /** Positive means candidate is preferable; the comparison is lexicographic, not a weighted score. */
    public static int compare(ItemStack candidate, ItemStack current) {
        if (candidate == null || candidate.isEmpty() || !(candidate.getItem() instanceof BlockItem)) {
            return current == null || current.isEmpty() ? 0 : -1;
        }
        if (current == null || current.isEmpty() || !(current.getItem() instanceof BlockItem)) return 1;

        Minecraft mc = Minecraft.getInstance();
        if (mc.world == null) {
            return Integer.compare(candidate.getCount(), current.getCount());
        }
        return comparePreferences(preference(candidate, mc), preference(current, mc));
    }

    private static Preference preference(ItemStack stack, Minecraft mc) {
        Block block = ((BlockItem) stack.getItem()).getBlock();
        BlockState state = block.getDefaultState();
        BlockPos pos = BlockPos.ZERO;
        boolean fullCube = Block.isOpaque(state.getCollisionShape(mc.world, pos));
        boolean favourable = block.getSlipperiness() <= 0.6F && block.getSpeedFactor() >= 1.0F
                && block.getJumpFactor() >= 1.0F && !block.isTileEntityProvider() && fullCube
                && block != Blocks.CRAFTING_TABLE && block != Blocks.JIGSAW && block != Blocks.SMITHING_TABLE
                && block != Blocks.FLETCHING_TABLE && block != Blocks.ENCHANTING_TABLE
                && block != Blocks.CAULDRON && block != Blocks.MAGMA_BLOCK;
        return new Preference(favourable, state.isNormalCube(mc.world, pos), fullCube,
                block.getSlipperiness(), block.getJumpFactor(), block.getSpeedFactor(),
                state.getBlockHardness(mc.world, pos), stack.getCount());
    }

    /**
     * LiquidBounce's ModuleScaffold evaluates this chain with maxWithOrNull. This helper keeps the intended ordering
     * explicit while exposing the positive-means-preferred contract used by the Jello callers.
     */
    static int comparePreferences(Preference candidate, Preference current) {
        int result = Boolean.compare(candidate.favourable, current.favourable);
        if (result != 0) return result;
        result = Boolean.compare(candidate.solid, current.solid);
        if (result != 0) return result;
        result = Boolean.compare(candidate.fullCube, current.fullCube);
        if (result != 0) return result;

        // Prefer walkable surfaces: least slipperiness, then jump/speed modifiers nearest to 1.0.
        result = compareSmallerBetter(candidate.slipperiness, current.slipperiness);
        if (result != 0) return result;
        result = compareSmallerBetter(Math.abs(candidate.jumpFactor - 1.0D),
                Math.abs(current.jumpFactor - 1.0D));
        if (result != 0) return result;
        result = compareSmallerBetter(Math.abs(candidate.speedFactor - 1.0D),
                Math.abs(current.speedFactor - 1.0D));
        if (result != 0) return result;

        result = compareSmallerBetter(hardnessDistance(candidate.hardness, true),
                hardnessDistance(current.hardness, true));
        if (result != 0) return result;
        result = Integer.compare(candidate.count, current.count);
        if (result != 0) return result;
        return compareSmallerBetter(hardnessDistance(candidate.hardness, false),
                hardnessDistance(current.hardness, false));
    }

    private static int compareSmallerBetter(double candidate, double current) {
        return Double.compare(current, candidate);
    }

    private static double hardnessDistance(double hardness, boolean neutralRange) {
        if (neutralRange && hardness >= GOOD_HARDNESS_MIN && hardness <= GOOD_HARDNESS_MAX) return 0.0D;
        return Math.abs(IDEAL_HARDNESS - hardness);
    }

    /** Pure ranking input used by the standalone regression check. */
    static record Preference(boolean favourable, boolean solid, boolean fullCube, double slipperiness,
                             double jumpFactor, double speedFactor, double hardness, int count) { }
}
