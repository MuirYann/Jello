package com.mentalfrostbyte.jello.util.game;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;

/**
 * Client-side tick counter for modules that need to reason in ticks instead of wall-clock time.
 *
 * <p>Advanced from {@link EventUpdate}, so it follows the real client tick rate (including Timer). It is reset on
 * world change so a stale counter from the previous server never leaks into a new session. There is intentionally
 * one instance for the whole client: {@link #register()} is called once at startup and {@link #ticks} is read from
 * anywhere.</p>
 */
public final class TickCounter {

    private static int ticks;
    private static boolean registered;

    private TickCounter() {
    }

    /** Idempotent. Call once after the event bus is up. */
    public static void register() {
        if (!registered) {
            EventBus.register(new TickCounter());
            registered = true;
        }
    }

    /** Ticks since the current world was loaded. */
    public static int ticks() {
        return ticks;
    }

    /**
     * Highest priority so the counter is already advanced when any module handler reads it in the same tick.
     * Otherwise {@code elapsed} computed by a module would lag one tick behind.
     */
    @EventTarget
    @HighestPriority
    public void onUpdate(EventUpdate event) {
        ticks++;
    }

    @EventTarget
    public void onWorldLoad(EventLoadWorld event) {
        ticks = 0;
    }
}
