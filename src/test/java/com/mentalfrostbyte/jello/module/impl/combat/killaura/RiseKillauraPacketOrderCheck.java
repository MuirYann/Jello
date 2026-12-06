package com.mentalfrostbyte.jello.module.impl.combat.killaura;

import java.util.ArrayList;
import java.util.List;

/** Dependency-free regression check for Rise-style Intave packet dispatch order. */
public final class RiseKillauraPacketOrderCheck {
    private RiseKillauraPacketOrderCheck() { }

    public static void main(String[] args) {
        List<String> sent = new ArrayList<>();
        AutoBlockPacketSequence.runIntave(
                () -> sent.add("release:event"),
                () -> sent.add("movement:no-event"),
                () -> sent.add("use-item:event"),
                () -> sent.add("release:event"));

        List<String> expected = List.of(
                "release:event", "movement:no-event", "use-item:event", "release:event");
        if (!expected.equals(sent)) {
            throw new AssertionError("Expected " + expected + " but got " + sent);
        }
        System.out.println("RiseKillauraPacketOrderCheck: PASS");
    }
}
