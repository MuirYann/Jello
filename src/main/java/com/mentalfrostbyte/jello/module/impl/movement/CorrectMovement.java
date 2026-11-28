package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveFlying;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;

public class CorrectMovement extends Module {
    private float movementYaw;

    public CorrectMovement() {
        super(ModuleCategory.MOVEMENT, "Movement Fix", "Fixes movement and jump yaw while rotating.");
    }

    @EventTarget
    @HighestPriority
    public void onInput(EventMoveInput event) {
        movementYaw = RotationCore.currentYaw;
        MovementUtil.silentStrafe(event, movementYaw);
    }

    @EventTarget
    @HighestPriority
    public void onStrafe(EventMoveFlying event) {
        event.yaw = movementYaw;
    }

    @EventTarget
    @HighestPriority
    public void onJump(EventJump event) {
        event.yaw = movementYaw;
    }
}
