/*
 * Adapted from LiquidBounce ModuleNoClip, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.phase;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventBlockCollision;
import com.mentalfrostbyte.jello.event.impl.game.world.EventPushBlock;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import team.sdhq.eventBus.annotations.EventTarget;

/** Keeps the existing default FullBlock configuration name with the basic local no-clip controller. */
public class FullBlockPhase extends NoClipPhase {
    public FullBlockPhase() {
        super("FullBlock", "Basic phase");
    }

    // The Jello event bus registers declared methods, so forward the inherited controller explicitly.
    @Override
    @EventTarget
    public void EventMove(EventMove event) {
        super.EventMove(event);
    }

    @Override
    @EventTarget
    public void EventPushBlock(EventPushBlock event) {
        super.EventPushBlock(event);
    }

    @Override
    @EventTarget
    public void TickEvent(EventUpdate event) {
        super.TickEvent(event);
    }

    @Override
    @EventTarget
    public void TickEvent(EventBlockCollision event) {
        super.TickEvent(event);
    }

    @Override
    @EventTarget
    public void onCorrection(EventReceivePacket event) {
        super.onCorrection(event);
    }

    @EventTarget
    public void EventUpdate(EventMotion event) {
        if (this.isEnabled() && mc.player != null && !mc.player.isPassenger()) {
            event.setOnGround(false);
        }
    }
}
