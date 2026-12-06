package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;

/**
 * Inactive: rotation alignment alone does not validate velocity prediction across versions.
 * Keep the user's saved settings, but never hold transactions or assert an anticheat bypass.
 */
public final class PredictionAntiKB extends InactiveAntiKB {
    public PredictionAntiKB() {
        super("Prediction");
        registerSetting(new NumberSetting<>("Hold Ticks", "Legacy setting (inactive)", 4.0F, 1.0F, 12.0F, 1.0F));
        registerSetting(new NumberSetting<>("Release Angle", "Legacy setting (inactive)", 30.0F, 5.0F, 90.0F, 5.0F));
        registerSetting(new BooleanSetting("Transactions", "Legacy setting (inactive)", true));
        registerSetting(new BooleanSetting("Only Airborne", "Legacy setting (inactive)", true));
        registerSetting(new BooleanSetting("Jump Predict", "Legacy setting (inactive)", true));
        registerSetting(new NumberSetting<>("Horizontal", "Legacy setting (inactive)", 1.0F, 0.0F, 1.0F, 0.05F));
    }
}
