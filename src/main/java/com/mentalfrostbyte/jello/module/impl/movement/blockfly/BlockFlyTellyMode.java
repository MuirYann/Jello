package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.impl.movement.SafeWalk;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.world.pathing.BlockCache;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.network.play.client.CPlayerPacket;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HigherPriority;
import team.sdhq.eventBus.annotations.priority.LowerPriority;

public class BlockFlyTellyMode extends Module {
    private final NumberSetting<Float> blocksPerJump;
    private final NumberSetting<Float> extend;
    private float yaw;
    private float pitch;
    private BlockPos edgePos;
    private BlockCache currentTarget;
    private BlockCache pendingTowerTarget;
    private int offGroundTicks;
    private int blocksPlacedThisJump;
    private Hand hand;
    private BlockFly blockFly;
    private boolean shouldJump;
    private boolean useRotation;

    public BlockFlyTellyMode() {
        super(ModuleCategory.MOVEMENT, "Telly", "Automated telly bridging - sprints forward and places blocks behind");
        this.registerSetting(this.blocksPerJump = new NumberSetting<>("Blocks", "Blocks placed per jump", 3.0F, 1.0F, 6.0F, 1.0F));
        this.registerSetting(this.extend = new NumberSetting<>("Extend", "Extend distance", 0.0F, 0.0F, 3.0F, 0.1F));
    }

    @Override
    public void initialize() {
        this.blockFly = (BlockFly) this.getParent();
    }

    @Override
    public void onEnable() {
        this.yaw = this.pitch = 999.0F;
        this.edgePos = null;
        this.currentTarget = null;
        this.pendingTowerTarget = null;
        this.offGroundTicks = -1;
        this.blocksPlacedThisJump = 0;
        this.shouldJump = false;
        this.useRotation = false;
        this.blockFly.resetItemSpoofState();
    }

    @Override
    public void onDisable() {
        BlockFlyHelper.releaseRotations(this.yaw, this.pitch);
        this.blockFly.finishItemSpoofOnDisable();

        MovementUtil.moveInDirection(MovementUtil.getSmartSpeed() * 0.9);
        mc.timer.timerSpeed = 1.0F;
    }

    @EventTarget
    public void onSafeWalk(EventSafeWalk event) {
        if (this.isEnabled() && mc.player.isOnGround()
                && Client.getInstance().moduleManager.getModuleByClass(SafeWalk.class).isEnabled()) {
            event.setSafe(true);
        }
    }

    private float getForwardYaw() {
        return MathHelper.wrapDegrees(mc.player.rotationYaw);
    }

    @EventTarget
    @HigherPriority
    public void onMove(EventMove event) {
        if (!this.isEnabled() || this.blockFly.getValidItemCount() == 0) return;

        if (this.blockFly == null) {
            this.blockFly = (BlockFly) this.getParent();
        }

        if (this.blockFly.getBooleanValueFromSettingName("No Sprint")) {
            mc.player.setSprinting(false);
        }

        if (mc.player.isOnGround()) {
            this.offGroundTicks = 0;
        } else if (this.offGroundTicks >= 0) {
            this.offGroundTicks++;
        }

        boolean groundedJumpLaunch = mc.player.isOnGround()
                && this.shouldJump
                && mc.player.getMotion().y > 0.0;

        if (mc.player.isOnGround() && !groundedJumpLaunch) {
            this.shouldJump = false;
            this.edgePos = null;
            this.currentTarget = null;
            BlockPos below = new BlockPos(
                    mc.player.getPosX(), mc.player.getPosY() - 1.0, mc.player.getPosZ()
            );
            boolean atEdge = !BlockUtil.isValidBlockPosition(below);
            boolean movingForward = mc.player.movementInput.moveForward > 0.0F;
            boolean jumpKeyDown = mc.gameSettings.keyBindJump.isKeyDown();
            boolean jumpRequested = jumpKeyDown
                    && this.blockFly.getStringSettingValueByName("Tower Mode").equalsIgnoreCase("None");

            if (movingForward && atEdge) {
                this.startTellyJump(below);
                if (!this.blockFly.getBooleanValueFromSettingName("No Sprint")) {
                    mc.player.setSprinting(true);
                }
                mc.player.jump();
                event.setY(mc.player.getMotion().y);
            } else if (movingForward && jumpRequested) {
                this.startTellyJump(this.getBlockAhead(below));
                mc.player.jump();
                event.setY(mc.player.getMotion().y);
            }

            this.useRotation = false;
        } else if (this.shouldJump && (this.offGroundTicks > 0 || groundedJumpLaunch)) {
            if (!this.blockFly.getBooleanValueFromSettingName("No Sprint")) {
                mc.player.setSprinting(true);
            }

        }

        this.blockFly.performTower(event);
    }

    @EventTarget
    @LowerPriority
    public void onMotion(EventMotion event) {
        boolean towerPlacement = this.isTowerPlacementRequested();
        if (!this.shouldJump && !towerPlacement
                && this.blockFly.getStringSettingValueByName("Tower Mode").equalsIgnoreCase("None")
                && mc.player.movementInput.moveForward > 0.0F
                && !mc.player.isOnGround()
                && mc.player.getMotion().y > 0.0) {
            BlockPos below = new BlockPos(event.getX(), event.getY() - 1.0, event.getZ());
            this.startTellyJump(BlockUtil.isValidBlockPosition(below) ? this.getBlockAhead(below) : below);
        }
        if (!this.isEnabled() || this.blockFly.getValidItemCount() == 0 || (!this.shouldJump && !towerPlacement)) return;

        if (towerPlacement && !this.shouldJump) {
            if (event.isPre()) {
                event.setMoving(true);
                this.placePreparedTowerBlock(event);
            } else {
                this.prepareTowerBlock(event);
            }
            return;
        }

        if (event.isPre()) {
            event.setMoving(true);
            if (this.useRotation && this.yaw != 999.0F) {
                event.setYaw(this.yaw);
                event.setPitch(this.pitch);
                RotationCore.currentYaw = this.yaw;
                RotationCore.currentPitch = this.pitch;
            }
            this.placeTellyBlock(event);
        } else {
            this.prepareTellyBlock(event);
        }
    }

    private void prepareTellyBlock(EventMotion event) {
        if (!this.shouldJump || this.blocksPlacedThisJump >= this.blocksPerJump.currentValue.intValue()) {
            this.currentTarget = null;
            return;
        }

        this.hand = Hand.MAIN_HAND;
        if (InvManagerUtil.shouldPlaceItem(mc.player.getHeldItem(Hand.OFF_HAND).getItem())
                && (mc.player.getHeldItem(this.hand).isEmpty()
                || !InvManagerUtil.shouldPlaceItem(mc.player.getHeldItem(this.hand).getItem()))) {
            this.hand = Hand.OFF_HAND;
        }
        if (!this.blockFly.canPlaceItem(this.hand)) {
            this.currentTarget = null;
            return;
        }

        BlockPos targetPos = this.getTargetBlockPos();
        if (targetPos == null || BlockUtil.isValidBlockPosition(targetPos)) {
            this.currentTarget = null;
            return;
        }

        BlockCache cache = BlockUtil.findValidBlockCache(targetPos, false);
        if (cache == null || !BlockUtil.isValidBlockPosition(cache.position)) {
            this.currentTarget = null;
            return;
        }

        float referenceYaw = this.yaw == 999.0F ? this.getForwardYaw() : this.yaw;
        float referencePitch = this.pitch == 999.0F ? mc.player.rotationPitch : this.pitch;
        float[] rotations = BlockFlyHelper.getStablePlacementRotations(
                cache.position, cache.direction, referenceYaw, referencePitch, this.yaw != 999.0F, false);
        if (rotations == null) {
            rotations = BlockFlyHelper.getImmediatePlacementRotations(
                    cache.position, cache.direction, referenceYaw, referencePitch);
        }
        if (rotations == null) {
            this.currentTarget = null;
            return;
        }

        this.yaw = rotations[0];
        this.pitch = rotations[1];
        this.currentTarget = cache;
        this.useRotation = true;
        RotationCore.currentYaw = this.yaw;
        RotationCore.currentPitch = this.pitch;
        mc.getConnection().sendPacket(
                new CPlayerPacket.RotationPacket(this.yaw, this.pitch, mc.player.isOnGround()));
    }

    private void placeTellyBlock(EventMotion event) {
        if (this.currentTarget == null || this.blocksPlacedThisJump >= this.blocksPerJump.currentValue.intValue()
                || !this.blockFly.canPlaceItem(this.hand)) {
            return;
        }

        BlockRayTraceResult hit = BlockFlyHelper.getPlacementRayTrace(
                this.currentTarget.position, this.currentTarget.direction, this.yaw, this.pitch);
        if (hit == null) return;

        ActionResultType result = this.blockFly.placeBlockWithSpoof(this.hand, hit);
        if (!result.isSuccessOrConsume()) return;

        this.blocksPlacedThisJump++;
        this.currentTarget = null;
    }

    private void startTellyJump(BlockPos firstTarget) {
        this.edgePos = firstTarget;
        this.blocksPlacedThisJump = 0;
        this.currentTarget = null;
        this.shouldJump = true;
        this.useRotation = false;
    }

    private boolean isTowerPlacementRequested() {
        return this.isEnabled()
                && !this.blockFly.getStringSettingValueByName("Tower Mode").equalsIgnoreCase("None")
                && mc.gameSettings.keyBindJump.isKeyDown();
    }

    private void prepareTowerBlock(EventMotion event) {
        this.hand = Hand.MAIN_HAND;
        if (InvManagerUtil.shouldPlaceItem(mc.player.getHeldItem(Hand.OFF_HAND).getItem())
                && (mc.player.getHeldItem(this.hand).isEmpty()
                || !InvManagerUtil.shouldPlaceItem(mc.player.getHeldItem(this.hand).getItem()))) {
            this.hand = Hand.OFF_HAND;
        }
        if (!this.blockFly.canPlaceItem(this.hand)) {
            this.pendingTowerTarget = null;
            return;
        }

        BlockPos target = new BlockPos(event.getX(), event.getY() - 1.0, event.getZ());
        if (BlockUtil.isValidBlockPosition(target)) {
            this.pendingTowerTarget = null;
            return;
        }

        BlockCache cache = BlockUtil.findValidBlockCache(target, false);
        if (cache == null || !BlockUtil.isValidBlockPosition(cache.position)) {
            this.pendingTowerTarget = null;
            return;
        }

        Vector3d rayOrigin = new Vector3d(event.getX(), event.getY(), event.getZ());
        float[] rotations = BlockFlyHelper.getStablePlacementRotations(
                cache.position, cache.direction, this.yaw, this.pitch, this.yaw != 999.0F, false, rayOrigin);
        if (rotations == null) {
            float referenceYaw = this.yaw == 999.0F ? event.getYaw() : this.yaw;
            float referencePitch = this.pitch == 999.0F ? event.getPitch() : this.pitch;
            rotations = BlockFlyHelper.getImmediatePlacementRotations(
                    cache.position, cache.direction, referenceYaw, referencePitch, rayOrigin, rayOrigin);
        }
        if (rotations == null) {
            this.pendingTowerTarget = null;
            return;
        }

        this.yaw = rotations[0];
        this.pitch = rotations[1];
        this.pendingTowerTarget = cache;
        RotationCore.currentYaw = this.yaw;
        RotationCore.currentPitch = this.pitch;
        mc.getConnection().sendPacket(
                new CPlayerPacket.RotationPacket(this.yaw, this.pitch, mc.player.isOnGround()));
    }

    private void placePreparedTowerBlock(EventMotion event) {
        if (this.pendingTowerTarget == null || !this.blockFly.canPlaceItem(this.hand)) return;

        event.setYaw(this.yaw);
        event.setPitch(this.pitch);
        RotationCore.currentYaw = this.yaw;
        RotationCore.currentPitch = this.pitch;
        Vector3d rayOrigin = new Vector3d(event.getX(), event.getY(), event.getZ());

        BlockRayTraceResult hit = BlockFlyHelper.getPlacementRayTrace(
                this.pendingTowerTarget.position,
                this.pendingTowerTarget.direction,
                this.yaw,
                this.pitch,
                rayOrigin);
        if (hit != null) {
            this.blockFly.placeBlockWithSpoof(this.hand, hit);
            this.pendingTowerTarget = null;
        }
    }

    private BlockPos getTargetBlockPos() {
        if (this.edgePos == null) return null;

                                                                                           
        return this.getBridgePosition(this.edgePos, this.blocksPlacedThisJump + this.extend.currentValue);
    }

    private BlockPos getBlockAhead(BlockPos base) {
        return this.getBridgePosition(base, 1.0);
    }

    private BlockPos getBridgePosition(BlockPos base, double step) {
        float movementYaw = MovementUtil.getDirection(
                mc.player.movementInput.moveForward,
                mc.player.movementInput.moveStrafe,
                this.getForwardYaw());
        double directionX = -MathHelper.sin(movementYaw * ((float) Math.PI / 180.0F));
        double directionZ = MathHelper.cos(movementYaw * ((float) Math.PI / 180.0F));
        double total = Math.abs(directionX) + Math.abs(directionZ);
        if (total == 0.0) return base;

        int steps = (int) Math.round(step);
        int xSteps = (int) Math.round(steps * Math.abs(directionX) / total);
        int zSteps = steps - xSteps;
        return base.add(
                (int) Math.signum(directionX) * xSteps,
                0,
                (int) Math.signum(directionZ) * zSteps);
    }

    @EventTarget
    public void onJump(EventJump event) {
        if (!this.isEnabled()) return;

        String towerMode = this.blockFly.getStringSettingValueByName("Tower Mode");
        if (!this.shouldJump && towerMode.equalsIgnoreCase("None")
                && mc.player.isOnGround()
                && mc.player.movementInput.moveForward > 0.0F) {
            BlockPos below = new BlockPos(
                    mc.player.getPosX(), mc.player.getPosY() - 1.0, mc.player.getPosZ());
            boolean atEdge = !BlockUtil.isValidBlockPosition(below);
            this.startTellyJump(atEdge ? below : this.getBlockAhead(below));
        }

        if (this.shouldJump && towerMode.equalsIgnoreCase("Vanilla")
                && (!MovementUtil.isMoving() || this.blockFly.getBooleanValueFromSettingName("Tower while moving"))) {
            event.cancelled = true;
        }
    }
}
