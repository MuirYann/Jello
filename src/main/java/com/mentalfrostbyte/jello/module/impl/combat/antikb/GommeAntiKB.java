package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;

/** Inactive legacy branch; saved Delay and Boost values are retained. */
public final class GommeAntiKB extends InactiveAntiKB {
    public GommeAntiKB() {
        super("Gomme");
        registerSetting(new NumberSetting<>("Delay", "Legacy setting (inactive)", 0.5F, 0.0F, 1.0F, 0.01F));
        registerSetting(new NumberSetting<>("Boost", "Legacy setting (inactive)", 0.1F, 0.05F, 0.25F, 0.01F));
    }
}
