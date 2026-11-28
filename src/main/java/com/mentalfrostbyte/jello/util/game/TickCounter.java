package com.mentalfrostbyte.jello.util.game;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;









public final class TickCounter {

    private static int ticks;
    private static boolean registered;

    private TickCounter() {
    }


    public static void register() {
        if (!registered) {
            EventBus.register(new TickCounter());
            registered = true;
        }
    }


    public static int ticks() {
        return ticks;
    }

    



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
