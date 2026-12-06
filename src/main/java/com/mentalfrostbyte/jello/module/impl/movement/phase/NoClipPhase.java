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
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.network.play.server.SPlayerPositionLookPacket;
import team.sdhq.eventBus.annotations.EventTarget;

public class NoClipPhase extends Module {
    private ClientPlayerEntity modifiedPlayer;
    private boolean previousNoClip;

    public NoClipPhase() {
        this("NoClip", "NoClip phase");
    }

    protected NoClipPhase(String name, String description) {
        super(ModuleCategory.MOVEMENT, name, description);
        this.registerSetting(new NumberSetting<>("Speed", "Local no-clip speed", 0.32F, 0.1F, 1.0F, 0.01F));
    }

    @Override
    public void onEnable() {
        this.restoreNoClip();
    }

    @Override
    public void onDisable() {
        this.restoreNoClip();
    }

    private void restoreNoClip() {
        if (this.modifiedPlayer != null) {
            this.modifiedPlayer.noClip = this.previousNoClip;
            this.modifiedPlayer = null;
        }
    }

    private boolean applyNoClip() {
        if (!this.isEnabled() || mc.player == null || mc.player.isPassenger()) {
            this.restoreNoClip();
            return false;
        }
        if (this.modifiedPlayer != mc.player) {
            this.restoreNoClip();
            this.modifiedPlayer = mc.player;
            this.previousNoClip = mc.player.noClip;
        }
        mc.player.noClip = true;
        mc.player.fallDistance = 0.0F;
        mc.player.setOnGround(false);
        return true;
    }

    @EventTarget
    public void EventPushBlock(EventPushBlock event) {
        if (this.applyNoClip()) {
            event.cancelled = true;
        }
    }

    @EventTarget
    public void TickEvent(EventBlockCollision event) {
        this.applyNoClip();
    }

    @EventTarget
    public void TickEvent(EventUpdate event) {
        this.applyNoClip();
    }

    @EventTarget
    public void EventMove(EventMove event) {
        if (!this.applyNoClip()) {
            return;
        }
        double speed = this.getNumberValueBySettingName("Speed");
        MovementUtil.setMotion(event, speed);
        event.setY(MovementPhysics.vertical(mc.player.movementInput.jump, mc.player.movementInput.sneaking,
                speed, speed, 0.0));
        mc.player.setMotion(event.getX(), event.getY(), event.getZ());
    }

    @EventTarget
    public void onCorrection(EventReceivePacket event) {
        if (this.isEnabled() && mc.player != null && event.packet instanceof SPlayerPositionLookPacket) {
            this.getParent().setEnabled(false);
        }
    }
}
