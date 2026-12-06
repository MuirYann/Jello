package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;

/** Inactive legacy branch. Its old config key and the OldAACSpeed compatibility field remain. */
public final class AACAntiKB extends InactiveAntiKB {
    public static int ticks = 20;

    public AACAntiKB() {
        super("AAC");
        registerSetting(new NumberSetting<>("Strength", "Legacy setting (inactive)", 0.7F, 0.0F, 1.0F, 0.01F));
    }

    @Override
    public void reset(boolean releasePending) {
        ticks = 20;
    }
}
