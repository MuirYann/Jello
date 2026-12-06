package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;

/** Inactive legacy branch; the old Type and Ticks config keys remain loadable. */
public final class SpartanAntiKB extends InactiveAntiKB {
    public SpartanAntiKB() {
        super("Spartan");
        registerSetting(new NumberSetting<>("Ticks", "Legacy setting (inactive)", 1.0F, 1.0F, 6.0F, 1.0F));
    }
}
