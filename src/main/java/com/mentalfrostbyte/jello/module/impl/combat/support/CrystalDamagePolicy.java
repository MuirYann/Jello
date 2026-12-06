/*
 * Adapted from LiquidBounce CrystalAuraDamageOptions.kt.
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.combat.support;

/** Shared, independently testable crystal damage constraints. */
public final class CrystalDamagePolicy {
    private CrystalDamagePolicy() { }

    public static boolean accepts(float enemyDamage, float selfDamage, float health,
                                  float minimumEnemyDamage, float maximumSelfDamage,
                                  float healthFloor, boolean safety, boolean efficient) {
        if (!Float.isFinite(enemyDamage) || !Float.isFinite(selfDamage) || !Float.isFinite(health)
                || enemyDamage <= 0 || selfDamage < 0 || health <= 0 || enemyDamage < minimumEnemyDamage) return false;
        if (safety && (selfDamage >= health || selfDamage > maximumSelfDamage || health - selfDamage < healthFloor)) return false;
        return !efficient || enemyDamage > selfDamage;
    }
}
