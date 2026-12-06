package com.mentalfrostbyte.jello.module.impl.combat.antikb;

/** Keeps old Type values and their settings loadable without running unverified packet tricks. */
public abstract class InactiveAntiKB extends AntiKBMode {
    protected InactiveAntiKB(String name) {
        super(name, "Inactive legacy mode retained for saved configs; select Basic, Delay, JumpReset or AttackReduce");
    }

    @Override
    public final boolean isOperational() {
        return false;
    }
}
