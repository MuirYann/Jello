package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.player.EventGetFovModifier;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.impl.movement.SafeWalk;
import com.mentalfrostbyte.jello.module.impl.movement.speed.AACSpeed;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.world.PositionFacing;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.network.play.server.SPlayerPositionLookPacket;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.util.List;

public class BlockFlyAACMode extends Module {
    private float yaw;
    private float pitch;
    private int placeY = 0;
    private int previousSlot = 0;
    private int field23524;
                                                                        
    private int speedValue;
    private double field23526;
    private boolean useRotation;
    private BlockPos rotationTarget;
    private Direction rotationFace;
    private BlockRayTraceResult rotationHit;
    private Vector3d rotationRayOrigin;
    private boolean hasPlacementRotation;
    private int rotationHoldTicks;

    public BlockFlyAACMode() {
        super(ModuleCategory.MOVEMENT, "AAC", "Places block underneath if it is in hand");
        this.registerSetting(new BooleanSetting("Haphe (AACAP)", "Never let's you touch the ground.", false));
    }

    @Override
    public void onEnable() {
        this.previousSlot = mc.player.inventory.currentItem;
        this.yaw = mc.player.rotationYaw;
        this.pitch = mc.player.rotationPitch;
        this.placeY = (int) mc.player.getPosY();
        this.speedValue = -1;
        this.useRotation = false;
        this.rotationTarget = null;
        this.rotationFace = null;
        this.rotationHit = null;
        this.rotationRayOrigin = null;
        this.hasPlacementRotation = false;
        this.rotationHoldTicks = 0;
        ((BlockFly) this.getParent()).resetItemSpoofState();
    }

    @Override
    public void onDisable() {
        BlockFlyHelper.releaseRotations(this.yaw, this.pitch);
        this.rotationRayOrigin = null;
        this.rotationHit = null;
        this.hasPlacementRotation = false;
        this.rotationHoldTicks = 0;
        ((BlockFly) this.getParent()).finishItemSpoofOnDisable();
        this.previousSlot = -1;
        mc.timer.timerSpeed = 1.0F;
    }

    @EventTarget
    public void method16203(EventReceivePacket event) {
        if (this.isEnabled()) {
            if (event.packet instanceof SPlayerPositionLookPacket) {
                this.speedValue = 0;
            }
        }
    }

    @EventTarget
    public void method16204(EventSafeWalk var1) {
        if (this.isEnabled()) {
            if (mc.player.isOnGround() && Client.getInstance().moduleManager.getModuleByClass(SafeWalk.class).isEnabled()) {
                var1.setSafe(true);
            }
        }
    }

    @EventTarget
    public void method16205(EventMove var1) {
        if (this.isEnabled()) {
            if (this.getParent().getBooleanValueFromSettingName("No Sprint")) {
                mc.player.setSprinting(false);
            } else if (mc.player.movementInput.moveForward > 0.0F) {
                mc.player.setSprinting(true);
            }

            if (!this.getBooleanValueFromSettingName("Haphe (AACAP)")) {
                mc.gameSettings.keyBindSprint.setPressed(false);
                mc.player.setSprinting(false);
            }

            ((BlockFly) this.getParent()).performTower(var1);
            if (this.getBooleanValueFromSettingName("Haphe (AACAP)")) {
                if (!mc.player.isOnGround() || mc.player.moveForward == 0.0F && mc.player.moveStrafing == 0.0F) {
                    if (this.field23524 >= 0) {
                        this.field23524++;
                    }
                } else {
                    this.field23524 = 0;
                    mc.player.jump();
                    var1.setY(0.419998 + (double) MovementUtil.getJumpBoost() * 0.1);
                    if (this.speedValue < 3) {
                        this.speedValue++;
                    }
                }

                if (mc.player.moveForward == 0.0F && mc.player.moveStrafing == 0.0F || mc.player.collidedHorizontally) {
                    this.speedValue = 0;
                }

                this.field23526 = AACSpeed.method16016(this.field23524, this.speedValue, () -> this.speedValue = 0);
                if (this.field23524 >= 0) {
                    MovementUtil.setMotion(var1, this.field23526);
                }
            }
        }
    }

    @EventTarget
    public void onFOV(EventGetFovModifier var1) {
        if (this.isEnabled() && mc.world != null && mc.player != null) {
            if (this.getBooleanValueFromSettingName("Haphe (AACAP)") && MovementUtil.isMoving() && !mc.player.isSprinting()) {
                var1.fovModifier *= 1.14F;
            }
        }
    }

    private boolean method16207() {
        BlockRayTraceResult var3 = this.rotationHit;
        this.rotationHit = null;
        boolean var4 = false;
        if (var3 != null && var3.getType() == RayTraceResult.Type.BLOCK) {
            if (!((BlockFly) this.getParent()).canPlaceItem(Hand.MAIN_HAND)) {
                return false;
            }

            if (this.getBooleanValueFromSettingName("Haphe (AACAP)") && !mc.player.isJumping && !mc.player.isOnGround()) {
                if (var3.getFace() == Direction.UP) {
                    return false;
                }

                if (var3.getPos().getY() != this.placeY - 1) {
                    return false;
                }
            }

            if (var3.getFace() == Direction.UP
                    && (double) (var3.getPos().getY() + 2) > mc.player.getPosY()
                    && BlockUtil.isValidBlockPosition(var3.getPos())) {
                return false;
            }

            if ((double) var3.getPos().getY() == mc.player.getPosY()) {
                return false;
            }

            ActionResultType var6 = ((BlockFly) this.getParent()).placeBlockWithSpoof(Hand.MAIN_HAND, var3);

            if (var6 == ActionResultType.SUCCESS) {
                if (var3.getFace() == Direction.UP) {
                    this.placeY = var3.getPos().getY() + 2;
                }

                var4 = true;
            }
        }

        return var4;
    }

    public List<PositionFacing> method16208(Block var1, BlockPos var2) {
        return BlockFlyHelper.method35030(var1, var2, (int) mc.playerController.getBlockReachDistance());
    }

    private PositionFacing chooseForwardPlacement(List<PositionFacing> placements, double targetX, double targetZ,
                                                   int targetY) {
        PositionFacing best = null;
        double bestScore = Double.MAX_VALUE;

        for (PositionFacing candidate : placements) {
            BlockPos placedBlock = candidate.blockPos().offset(candidate.direction());
            double dx = placedBlock.getX() + 0.5 - targetX;
            double dz = placedBlock.getZ() + 0.5 - targetZ;
            double dy = placedBlock.getY() - targetY;
            double score = Math.abs(dy) * 1_000_000.0 + dx * dx + dz * dz;
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }

        return best;
    }

    private void publishRotations() {
        RotationCore.currentYaw = this.yaw;
        RotationCore.currentPitch = this.pitch;
    }

    private void releasePlacementRotation() {
        BlockFlyHelper.releaseRotations(this.yaw, this.pitch);
        this.yaw = mc.player.rotationYaw;
        this.pitch = mc.player.rotationPitch;
        this.rotationTarget = null;
        this.rotationFace = null;
        this.rotationHit = null;
    }

    private void holdOrReleasePlacementRotation() {
        this.rotationTarget = null;
        this.rotationFace = null;
        this.rotationHit = null;
        if (this.hasPlacementRotation && this.rotationHoldTicks > 0) {
            this.rotationHoldTicks--;
            this.useRotation = true;
            return;
        }

        this.hasPlacementRotation = false;
        this.releasePlacementRotation();
    }

    private void updatePlacementRotations(EventMotion event) {
        this.useRotation = false;
        this.rotationHit = null;

        Vector3d rayOrigin = new Vector3d(event.getX(), event.getY(), event.getZ());
        this.rotationRayOrigin = rayOrigin;
        double targetY = event.getY();
        if (!mc.player.isJumping && this.getBooleanValueFromSettingName("Haphe (AACAP)")) {
            targetY = this.placeY;
        }

        double targetX = event.getX();
        double targetZ = event.getZ();
        int targetBlockY = (int) Math.round(targetY - 1.0);
        double directionX = mc.player.getMotion().x;
        double directionZ = mc.player.getMotion().z;
        double directionLength = Math.sqrt(directionX * directionX + directionZ * directionZ);

        if (directionLength <= 1.0E-4) {
            float forward = (mc.gameSettings.keyBindForward.isKeyDown() ? 1.0F : 0.0F)
                    - (mc.gameSettings.keyBindBack.isKeyDown() ? 1.0F : 0.0F);
            float strafe = (mc.gameSettings.keyBindLeft.isKeyDown() ? 1.0F : 0.0F)
                    - (mc.gameSettings.keyBindRight.isKeyDown() ? 1.0F : 0.0F);
            double radians = Math.toRadians(mc.player.rotationYaw);
            directionX = -Math.sin(radians) * forward + Math.cos(radians) * strafe;
            directionZ = Math.cos(radians) * forward + Math.sin(radians) * strafe;
            directionLength = Math.sqrt(directionX * directionX + directionZ * directionZ);
        }

        if (directionLength > 1.0E-4) {
            directionX /= directionLength;
            directionZ /= directionLength;
            BlockPos underPlayer = new BlockPos(targetX, targetBlockY, targetZ);

            if (BlockUtil.isValidBlockPosition(underPlayer)) {
                double projectedX = event.getX() + directionX * 0.45;
                double projectedZ = event.getZ() + directionZ * 0.45;
                targetX = projectedX;
                targetZ = projectedZ;
            }
        }

        BlockPos blockPos = new BlockPos(targetX, targetBlockY, targetZ);
        List<PositionFacing> placements = this.method16208(Blocks.STONE, blockPos);
        if (placements.isEmpty()) {
            this.holdOrReleasePlacementRotation();
            return;
        }

        PositionFacing placement = this.chooseForwardPlacement(
                placements, targetX, targetZ, targetBlockY);
        if (placement == null) {
            this.holdOrReleasePlacementRotation();
            return;
        }
        this.rotationTarget = placement.blockPos();
        this.rotationFace = placement.direction();
        this.useRotation = true;
        this.hasPlacementRotation = true;
        this.rotationHoldTicks = 2;

        BlockRayTraceResult rayTrace = BlockUtil.rayTrace(
                this.yaw, this.pitch, BlockUtil.getBlockReachDistance(), rayOrigin);
        if (rayTrace != null && rayTrace.getPos().equals(placement.blockPos())
                && rayTrace.getFace().equals(placement.direction())) {
            this.rotationHit = rayTrace;
            return;
        }

        float[] rotations = BlockFlyHelper.getStablePlacementRotations(
                placement.blockPos(), placement.direction(), this.yaw, this.pitch,
                this.yaw != 999.0F, false, rayOrigin);
        if (rotations == null) {
            rotations = BlockFlyHelper.getImmediatePlacementRotations(
                    placement.blockPos(), placement.direction(), this.yaw, this.pitch, rayOrigin, rayOrigin);
        }

        if (rotations == null) {
            this.holdOrReleasePlacementRotation();
            return;
        }

        this.yaw = rotations[0];
        this.pitch = rotations[1];
        rayTrace = BlockUtil.rayTrace(this.yaw, this.pitch, BlockUtil.getBlockReachDistance(), rayOrigin);
        if (rayTrace != null && rayTrace.getPos().equals(placement.blockPos())
                && rayTrace.getFace() == placement.direction()) {
            this.rotationHit = rayTrace;
        }
    }

    @EventTarget
    @LowestPriority
    public void onUpdate(EventMotion event) {
        if (this.isEnabled()) {
            if (event.isPre()) {
                this.updatePlacementRotations(event);
                if (this.useRotation) {
                    this.publishRotations();
                    event.setYaw(this.yaw);
                    event.setPitch(this.pitch);
                } else {
                    this.yaw = mc.player.rotationYaw;
                    this.pitch = mc.player.rotationPitch;
                }
                if (this.rotationHit == null && this.rotationTarget != null && this.rotationRayOrigin != null) {
                    this.rotationHit = BlockUtil.rayTrace(
                            this.yaw, this.pitch, BlockUtil.getBlockReachDistance(), this.rotationRayOrigin);
                }
            } else {
                if (MovementUtil.isMoving() && mc.player.isOnGround() && this.getBooleanValueFromSettingName("Haphe (AACAP)") && !mc.player.isJumping) {
                    mc.player.jump();
                }

                this.method16207();
            }
        }
    }

    @EventTarget
    public void method16211(EventJump var1) {
        if (this.isEnabled()) {
            if (this.getParent().getStringSettingValueByName("Tower Mode").equalsIgnoreCase("Vanilla")
                    && (!MovementUtil.isMoving() || this.getParent().getBooleanValueFromSettingName("Tower while moving"))) {
                var1.cancelled = true;
            }
        }
    }
}
