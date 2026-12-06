/*
 * Adapted from LiquidBounce FlyGeneric.kt/FlyVanilla, Copyright (c) 2015-2026 CCBlueX.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.movement.fly;

import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.action.EventMouseHover;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import team.sdhq.eventBus.annotations.EventTarget;

public class VanillaFly extends Module {
    private int ticksInAir;
    private int lastTick = -1;
    private boolean descending;

    public VanillaFly() {
        super(ModuleCategory.MOVEMENT, "Vanilla", "Regular vanilla fly");
        this.registerSetting(new NumberSetting<>("Speed", "Fly speed", 4.0F, 0.28F, 10.0F, 0.01F));
        this.registerSetting(new BooleanSetting("Kick bypass", "Periodic downward motion for vanilla flight checks", true));
    }

    @Override
    public void onEnable() {
        this.ticksInAir = 0;
        this.lastTick = -1;
        this.descending = false;
    }

    @Override
    public void onDisable() {
        this.ticksInAir = 0;
        this.descending = false;
        if (mc.player != null) {
            mc.player.setMotion(mc.player.getMotion().x, 0.0, mc.player.getMotion().z);
        }
    }

    // Public handlers are retained for integrations. Input is read continuously below.
    @EventTarget
    public void onKeyPress(EventKeyPress event) {
        if (this.isEnabled() && event.getKey() == mc.gameSettings.keyBindSneak.keyCode.getKeyCode()) {
            this.descending = true;
        }
    }

    public void onMouseHover(EventMouseHover event) {
        if (this.isEnabled() && event.getMouseButton() == mc.gameSettings.keyBindSneak.keyCode.getKeyCode()) {
            this.descending = false;
        }
    }

    @EventTarget
    public void onInput(EventMoveInput event) {
        if (this.isEnabled() && mc.player != null && !mc.player.isPassenger()) {
            this.descending = event.sneaking;
            event.sneaking = false;
        }
    }

    @EventTarget
    public void onUpdate(EventMotion event) {
        if (!this.isEnabled() || mc.player == null || !event.isPre() || this.lastTick == mc.player.ticksExisted) {
            return;
        }
        this.lastTick = mc.player.ticksExisted;
        this.ticksInAir = mc.player.isOnGround() ? 0 : this.ticksInAir + 1;
    }

    @EventTarget
    public void onMove(EventMove event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null || mc.player.isPassenger()) {
            return;
        }
        double speed = this.getNumberValueBySettingName("Speed");
        double y = MovementPhysics.vertical(mc.player.movementInput.jump,
                this.descending || mc.gameSettings.keyBindSneak.isKeyDown(), speed / 2.0, speed / 2.0, 0.0);
        // LiquidBounce's basic downward pulse; it is not an anti-cheat bypass guarantee.
        if (this.getBooleanValueFromSettingName("Kick bypass") && this.ticksInAir > 0
                && this.ticksInAir % 40 == 0) {
            y = -0.04;
        }
        MovementUtil.setMotion(event, speed);
        event.setY(y);
        mc.player.setMotion(event.getX(), y, event.getZ());
        mc.player.fallDistance = 0.0F;
    }
}
