package com.mentalfrostbyte.jello.module.impl.combat.criticals;

/** Old name preserved as the LB Down preset; no coupling to AntiKnockback or movement ticks. */
public class MinemenCriticals extends PacketCriticals {
    public MinemenCriticals() {
        super("Minemen", "Compatibility preset for LB Down packet criticals", "Down");
    }
}
