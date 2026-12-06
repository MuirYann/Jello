package com.mentalfrostbyte.jello.module.impl.combat.killaura;

/** Small, dependency-free packet-order contract used by Intave autoblock. */
final class AutoBlockPacketSequence {
    private AutoBlockPacketSequence() { }

    static void runIntave(Runnable releaseBefore, Runnable replayMovementWithoutEvent,
                          Runnable useItem, Runnable releaseAfter) {
        releaseBefore.run();
        replayMovementWithoutEvent.run();
        useItem.run();
        releaseAfter.run();
    }
}
