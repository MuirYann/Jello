package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicReference;

/** Keeps the Netty route closed until the client actually replaces its player after Join/Respawn. */
public final class WorldChangeGate {
    private final AtomicReference<Transition> pending = new AtomicReference<>();

    /** Netty: invalidate routing immediately, before vanilla enqueues the world boundary. */
    public Transition begin() {
        Transition transition = new Transition();
        pending.set(transition);
        return transition;
    }

    /** Client thread, in a task submitted before vanilla's boundary handler task. */
    public void beforeProcessing(Transition transition, Object oldPlayer) {
        transition.oldPlayer = new WeakReference<>(oldPlayer);
        transition.recorded = true;
    }

    /** Packet data/atomic state only: safe for Netty. */
    public boolean isPending() {
        return pending.get() != null;
    }

    /** Client thread: reopening requires an actual new player, not merely a later tick. */
    public boolean blocks(Object currentPlayer) {
        Transition transition = pending.get();
        if (transition == null) {
            return false;
        }
        if (!transition.recorded || currentPlayer == null || currentPlayer == transition.oldPlayer.get()) {
            return true;
        }
        // A newer boundary must not be cleared by finishing an older boundary.
        return !pending.compareAndSet(transition, null);
    }

    public void clear() {
        pending.set(null);
    }

    public static final class Transition {
        private WeakReference<Object> oldPlayer;
        private volatile boolean recorded;

        private Transition() {
        }
    }
}
