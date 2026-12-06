/*
 * Basic/None path adapted from LiquidBounce ModuleLongJump and LongJumpNCP3161Boost,
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 * Other speed/glide selections retain their historical Jello implementations.
 */
package com.mentalfrostbyte.jello.module.impl.movement.longjump;


import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.LongJump;
import com.mentalfrostbyte.jello.module.impl.movement.Step;
import com.mentalfrostbyte.jello.module.impl.player.NoFall;

import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.player.ServerUtil;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;

public class NCPLongJump extends Module {
    private final com.mentalfrostbyte.jello.module.impl.movement.compat.JumpCycle basicCycle =
            new com.mentalfrostbyte.jello.module.impl.movement.compat.JumpCycle();
    private int groundTicks;
    private int airTicks;
    private boolean jumpEventTriggered;
    private double strafeSpeed;

    public NCPLongJump() {
        super(ModuleCategory.MOVEMENT, "NCP", "Longjump for NoCheatPlus.");
        this.registerSetting(new NumberSetting<>("Boost", "Longjump boost", 3.0F, 1.0F, 5.0F, 0.01F));
        this.registerSetting(new NumberSetting<>("Duration", "Speed duration", 10.0F, 7.0F, 200.0F, 1.0F));
        this.registerSetting(new ModeSetting("Glide Mode", "The way you will glide", 0, "None", "Basic", "High"));
        this.registerSetting(new ModeSetting("Speed Mode", "The way you will speed", 0, "Basic", "Funcraft", "Hypixel"));
    }

    @Override
    public void onDisable() {
        this.basicCycle.reset();
        this.jumpEventTriggered = false;
        mc.timer.timerSpeed = 1.0F;
        if (mc.player != null && !this.basicMode()) {
            MovementUtil.moveInDirection(MovementUtil.getDumberSpeed() * 0.7);
        }
    }

    @Override
    public void onEnable() {
        this.basicCycle.reset();
        this.jumpEventTriggered = false;
        this.groundTicks = 0;
    }

    private boolean basicMode() {
        return "Basic".equals(this.getStringSettingValueByName("Speed Mode"))
                && "None".equals(this.getStringSettingValueByName("Glide Mode"));
    }

    @EventTarget
    public void onInput(com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput event) {
        if (!this.isEnabled() || !this.basicMode() || mc.player == null || mc.world == null
                || !mc.player.isOnGround() || mc.player.isPassenger() || mc.player.isInWater()
                || mc.player.isInLava() || mc.player.isOnLadder() || event.sneaking
                || !com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics.moving(event.forward, event.strafe)) {
            return;
        }
        boolean jump = this.getParent().getBooleanValueFromSettingName("Auto Jump");
        if (!jump && this.getParent().getBooleanValueFromSettingName("BorderJump")) {
            var direction = com.mentalfrostbyte.jello.module.impl.movement.compat.MovementPhysics.strafe(
                    0.0, 0.0, mc.player.rotationYaw, event.forward, event.strafe,
                    Math.max(0.15, Math.hypot(mc.player.getMotion().x, mc.player.getMotion().z)), 1.0);
            jump = mc.world.hasNoCollisions(mc.player,
                    mc.player.getBoundingBox().offset(direction.x(), -0.6, direction.z()));
        }
        if (jump && !this.basicCycle.hasJumped()) {
            event.jumping = true;
        }
    }

    private void basicMove(EventMove event) {
        if (mc.player.isPassenger() || mc.player.isInWater() || mc.player.isInLava() || mc.player.isOnLadder()) {
            this.basicCycle.reset();
            return;
        }
        if (this.basicCycle.updateGround(mc.player.isOnGround())) {
            if (this.getParent().getBooleanValueFromSettingName("Auto Disable")) {
                this.getParent().setEnabled(false);
            }
            return;
        }
        if (this.basicCycle.consumeBoost()) {
            double boost = this.getNumberValueBySettingName("Boost");
            event.setX(event.getX() * boost);
            event.setZ(event.getZ() * boost);
            mc.player.setMotion(event.getX(), mc.player.getMotion().y, event.getZ());
        }
        if (this.basicCycle.hasJumped() && !MovementUtil.isMoving()) {
            event.setX(0.0);
            event.setZ(0.0);
            mc.player.setMotion(0.0, mc.player.getMotion().y, 0.0);
        }
    }

    @EventTarget
    public void onMove(EventMove e) {
        if (this.isEnabled() && mc.player != null && this.basicMode()) {
            this.basicMove(e);
            return;
        }
        if (this.isEnabled() && mc.player != null) {
            if (mc.player.isOnGround()) {
                this.airTicks = 0;
                this.groundTicks++;
                if (this.jumpEventTriggered && e.getY() != 0.599 && this.getParent().getBooleanValueFromSettingName("Auto Disable")) {
                    this.getParent().toggle();
                    MovementUtil.setMotion(e, MovementUtil.getDumberSpeed() * 0.8);
                    return;
                }

                BlockPos bp = new BlockPos(mc.player.getPosX(), mc.player.getPosY() - 0.4, mc.player.getPosZ());
                if (Step.updateTicksBeforeStep > 1) {
                    if (this.getParent().getBooleanValueFromSettingName("BorderJump") && !BlockUtil.isValidBlockPosition(bp) && this.groundTicks > 0 && MovementUtil.isMoving()) {
                        mc.player.jump();
                        e.setX(mc.player.getMotion().x);
                        e.setY(mc.player.getMotion().y);
                        e.setZ(mc.player.getMotion().z);
                    } else if (this.getParent().getBooleanValueFromSettingName("Auto Jump") && this.groundTicks > (this.jumpEventTriggered ? 1 : 0) && MovementUtil.isMoving()) {
                        mc.player.jump();
                        e.setX(mc.player.getMotion().x);
                        e.setY(mc.player.getMotion().y);
                        e.setZ(mc.player.getMotion().z);
                    }
                }
            } else {
                this.airTicks++;
                this.groundTicks = 0;
                if (this.jumpEventTriggered) {
                    double newStrafeSpeed = MovementUtil.getDumberSpeed() * 0.95;
                    if (this.airTicks == 1) {
                        this.strafeSpeed = (double) this.getNumberValueBySettingName("Boost") * 0.4 + (double) MovementUtil.getSpeedBoost() * 0.05;
                    } else if ((float) this.airTicks > this.getNumberValueBySettingName("Duration") + (float) MovementUtil.getSpeedBoost()) {
                        this.strafeSpeed = newStrafeSpeed;
                    } else if (this.strafeSpeed > newStrafeSpeed) {
                        String var7 = this.getStringSettingValueByName("Speed Mode");
                        switch (var7) {
                            case "Basic":
                                this.strafeSpeed *= 0.987;
                                break;
                            case "Funcraft":
                                this.strafeSpeed -= 0.0075;
                                break;
                            case "Hypixel":
                                this.strafeSpeed -= 0.0079;
                        }

                        if (this.strafeSpeed < newStrafeSpeed) {
                            this.strafeSpeed = newStrafeSpeed;
                        }
                    }

                    if (mc.player.collidedHorizontally || !MovementUtil.isMoving()) {
                        this.strafeSpeed = newStrafeSpeed;
                    }

                    MovementUtil.setMotion(e, this.strafeSpeed);
                    if (MovementUtil.getJumpBoost() == 0) {
                        String glideMode = this.getStringSettingValueByName("Glide Mode");
                        switch (glideMode) {
                            case "Basic":
                                e.setY(((LongJump) this.getParent()).getNCPBasicY(this.airTicks));
                                break;
                            case "High":
                                e.setY(((LongJump) this.getParent()).getNCPHighY(this.airTicks));
                                if (ServerUtil.isHypixel()
                                        && Client.getInstance().moduleManager.getModuleByClass(NoFall.class).isEnabled()
                                        && (this.airTicks == 8 || this.airTicks == 21)) {
                                    double absoluteY = mc.player.getPosY() + e.getY();
                                    double downY = absoluteY - (double) ((int) (absoluteY + 0.001));
                                    if (Math.abs(downY) < 0.001) {
                                        e.setY(e.getY() - downY);
                                    } else {
                                        downY = absoluteY - (double) ((int) absoluteY) - 0.25;
                                        if (Math.abs(downY) < 0.007) {
                                            e.setY(e.getY() - downY);
                                        }
                                    }
                                }
                        }
                    }
                }

                if (this.groundTicks == 1 && mc.player.getMotion().y < 0.0 && this.getParent().getBooleanValueFromSettingName("Auto Jump")) {
                    MovementUtil.setMotion(e, MovementUtil.getDumberSpeed() * 0.2);
                }
            }

            mc.player.setMotion(mc.player.getMotion().x, e.getY(), mc.player.getMotion().z);
        }
    }

    @EventTarget
    public void onJump(EventJump event) {
        if (this.isEnabled() && mc.player != null && this.basicMode()) {
            this.basicCycle.jump();
            return;
        }
        if (this.isEnabled() && mc.player != null) {
            this.jumpEventTriggered = true;
            this.strafeSpeed = MovementUtil.getDumberSpeed();
            event.setStrafeSpeed(this.strafeSpeed);
            event.vector.y = 0.425 + (double) MovementUtil.getJumpBoost() * 0.1;
            if (this.getStringSettingValueByName("Glide Mode").equals("High") && MovementUtil.getJumpBoost() == 0) {
                event.vector.y = 0.599;
                event.setStrafeSpeed(0.0);
                if ((double) this.getNumberValueBySettingName("Boost") > 1.5) {
                    event.setStrafeSpeed(0.28 + (double) this.getNumberValueBySettingName("Boost") * 0.1 + MovementUtil.getSmartSpeed() * 0.05);
                }

                if (this.getStringSettingValueByName("Speed Mode").equals("Hypixel") && (double) this.getNumberValueBySettingName("Boost") > 1.75) {
                    MovementUtil.sendRandomizedPlayerPositionPackets(true);
                }

                mc.getConnection()
                        .sendPacket(
                                new CPlayerPacket.PositionPacket(mc.player.getPosX(), mc.player.getPosY() + 0.425, mc.player.getPosZ(), false)
                        );
                mc.getConnection()
                        .sendPacket(
                                new CPlayerPacket.PositionPacket(mc.player.getPosX(), mc.player.getPosY() + 0.425 + 0.396, mc.player.getPosZ(), false)
                        );
                mc.getConnection()
                        .sendPacket(
                                new CPlayerPacket.PositionPacket(
                                        mc.player.getPosX(), mc.player.getPosY() + 0.425 + 0.396 - 0.122, mc.player.getPosZ(), false
                                )
                        );
            }
        }
    }
}
