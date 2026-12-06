package com.mentalfrostbyte.jello.module.impl.item;

/** Pure inventory decisions used by item modules, independent of Minecraft state. */
public final class InventoryDecision {
    private InventoryDecision() { }

    /** Keep complete stacks until the requested amount has been reached. */
    public static boolean keepStack(int alreadyKept, int cap) {
        return alreadyKept < Math.max(0, cap);
    }

    public static int mergeCapacity(int count, int maximum) {
        return Math.max(0, maximum - Math.max(0, count));
    }

    public static boolean better(float score, int durability, int priority, int slot,
                                 float bestScore, int bestDurability, int bestPriority, int bestSlot) {
        int scoreOrder = Float.compare(score, bestScore);
        if (scoreOrder != 0) return scoreOrder > 0;
        if (durability != bestDurability) return durability > bestDurability;
        if (priority != bestPriority) return priority < bestPriority;
        return slot < bestSlot;
    }
}
