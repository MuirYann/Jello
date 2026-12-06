package com.mentalfrostbyte.jello.module.impl.item;

/** Dependency-free behavioral regressions for kit scoring, cap retention and merging capacity. */
public final class InventoryDecisionCheck {
    private static int checks;

    public static void main(String[] args) {
        near(ArmorRating.modernReduction(6, 20, 8, 0), 0.74, "diamond kit damage model");
        near(ArmorRating.modernReduction(6, 20, 0, 0), 0.68, "toughness changes damage reduction");
        near(ArmorRating.legacyReduction(20, 0), 0.8, "legacy armor cap");
        near(ArmorRating.legacyReduction(100, 100), 0.96, "separate armor and enchantment caps");
        near(ArmorRating.modernReduction(6, 20, 8, 100),
                ArmorRating.modernReduction(6, 20, 8, 20), "modern EPF cap");
        check(ArmorRating.legacyProtection(0) == 0 && ArmorRating.legacyProtection(1) == 1
                && ArmorRating.legacyProtection(4) == 5, "legacy protection contribution");
        check(ArmorRating.modernReduction(6, 6, 0, 4) > ArmorRating.modernReduction(6, 8, 2, 0),
                "enchanted iron may beat diamond without other armor");
        check(ArmorRating.modernReduction(6, 18, 6, 4) < ArmorRating.modernReduction(6, 20, 8, 0),
                "same candidate comparison changes when the other kit pieces are included");
        for (int cap = 0; cap <= 512; cap++) {
            int kept = 0;
            int[] stacks = {64, 64, 32, 63, 1, 64, 64, 64, 64, 64};
            for (int count : stacks) {
                if (InventoryDecision.keepStack(kept, cap)) kept += count;
            }
            check(cap == 0 ? kept == 0 : kept >= cap && kept < cap + 64,
                    "retain enough whole stacks without discarding the final needed stack: " + cap);
        }
        check(InventoryDecision.mergeCapacity(63, 64) == 1, "full inventory can merge one item");
        check(InventoryDecision.mergeCapacity(64, 64) == 0, "full stack has no merge space");
        check(InventoryDecision.mergeCapacity(100, 64) == 0, "overfull server stack has no negative capacity");
        check(InventoryDecision.better(10, 5, 2, 9, 9, 100, 0, 5), "defense wins over durability");
        check(InventoryDecision.better(10, 50, 2, 9, 10, 5, 0, 5), "durability breaks equal defense");
        check(!InventoryDecision.better(10, 50, 1, 36, 10, 50, 0, 5), "equipped equal piece does not thrash");
        check(InventoryDecision.better(10, 50, 1, 36, 10, 50, 2, 9), "hotbar equal piece precedes inventory");
        System.out.println("InventoryDecisionCheck: " + checks + " assertions passed");
    }

    private static void near(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < 1.0e-9, message + ": " + actual);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
