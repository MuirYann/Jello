package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.action.EventMouseHover;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2D;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.data.ModuleWithModuleSettings;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.impl.movement.Fly;
import com.mentalfrostbyte.jello.module.impl.movement.SafeWalk;
import com.mentalfrostbyte.jello.module.impl.movement.Speed;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.world.pathing.BlockCache;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HigherPriority;
import team.sdhq.eventBus.annotations.priority.LowerPriority;

public class BlockFlyHypixelMode extends Module {
    private final NumberSetting<Float> constantSpeed;
    private float pitch;
    private float yaw;
    private BlockCache blockCache;
    private int field23469 = -1;
    private int rotationStabilityCounter;
    private int offGroundTicks;
    private Hand hand;
    private BlockFly blockFly = null;
    private boolean field23474;
    private boolean field23475 = false;
    private double field23476;

    private boolean useRotation;
    private BlockRayTraceResult pendingPlacement;

    public BlockFlyHypixelMode() {
        super(ModuleCategory.MOVEMENT, "Hypixel", "Places block underneath");
        this.registerSetting(new ModeSetting("Speed Mode", "Speed mode", 0, "None", "Jump", "Constant", "AAC", "Cubecraft", "Slow", "Sneak"));
        this.registerSetting(new BooleanSetting("KeepRotations", "Keeps your rotations.", true));
        this.registerSetting(new BooleanSetting("Downwards", "Allows you to go down when sneaking.", true));
        this.registerSetting(this.constantSpeed = new NumberSetting<>("Constant Speed", "Constant speed", 0.0F, 0.0F, 6.0F, 0.1F));
    }

    public static Vector3d method16116(BlockPos var0, Direction var1) {
        double var4 = (double) var0.getX() + 0.5;
        double var6 = (double) var0.getY() + 0.5;
        double var8 = (double) var0.getZ() + 0.5;
        var4 += (double) var1.getXOffset() / 2.0;
        var8 += (double) var1.getZOffset() / 2.0;
        var6 += (double) var1.getYOffset() / 2.0;
        double var10 = 0.2;
        if (var1 != Direction.UP && var1 != Direction.DOWN) {
            var6 += method16117(var10, -var10);
        } else {
            var4 += method16117(var10, -var10);
            var8 += method16117(var10, -var10);
        }

        if (var1 == Direction.WEST || var1 == Direction.EAST) {
            var8 += method16117(var10, -var10);
        }

        if (var1 == Direction.SOUTH || var1 == Direction.NORTH) {
            var4 += method16117(var10, -var10);
        }

        return new Vector3d(var4, var6, var8);
    }

    public static double method16117(double var0, double var2) {
        return Math.random() * (var0 - var2) + var2;
    }

    @Override
    public void initialize() {
        this.blockFly = (BlockFly) this.getParent();
    }

    @Override
    public void onEnable() {
        this.field23469 = mc.player.inventory.currentItem;
        this.yaw = this.pitch = 999.0F;
        ((BlockFly) this.getParent()).resetItemSpoofState();
        if (mc.gameSettings.keyBindSneak.isKeyDown() && this.getBooleanValueFromSettingName("Downwards")) {
            mc.gameSettings.keyBindSneak.setPressed(false);
            this.field23474 = true;
        }

        if (!mc.gameSettings.keyBindSneak.isKeyDown()) {
            this.field23474 = false;
        }

        this.field23476 = -1.0;
        this.field23475 = false;
        if (mc.player.isOnGround()) {
            this.field23476 = mc.player.getPosY();
        }

        this.offGroundTicks = -1;

        this.useRotation = false;
    }

    @Override
    public void onDisable() {
        BlockFlyHelper.releaseRotations(this.yaw, this.pitch);
        ((BlockFly) this.getParent()).finishItemSpoofOnDisable();
        this.field23469 = -1;

        MovementUtil.moveInDirection(MovementUtil.getSmartSpeed() * 0.9);
        mc.timer.timerSpeed = 1.0F;
        if (this.getStringSettingValueByName("Speed Mode").equals("Cubecraft") && this.offGroundTicks == 0) {
            mc.player.setMotion(mc.player.getMotion().x, -0.0789, mc.player.getMotion().z);
        }
    }

    @EventTarget
    public void method16108(EventSafeWalk var1) {
        if (this.isEnabled()) {
            if (this.getStringSettingValueByName("Speed Mode").equals("Cubecraft") && !Client.getInstance().moduleManager.getModuleByClass(Fly.class).isEnabled()) {
                if (mc.world
                        .getCollisionShapes(
                                mc.player,
                                mc.player.getBoundingBox().expand(0.0, -1.5, 0.0).contract(0.05, 0.0, 0.05).contract(-0.05, 0.0, -0.05)
                        )
                        .count()
                        == 0L
                        && mc.player.fallDistance < 1.0F) {
                    var1.setSafe(true);
                }
            } else if (mc.player.isOnGround()
                    && Client.getInstance().moduleManager.getModuleByClass(SafeWalk.class).isEnabled()
                    && (!this.field23474 || !this.getBooleanValueFromSettingName("Downwards"))) {
                var1.setSafe(true);
            }
        }
    }

    @EventTarget
    public void onKeyPress(EventKeyPress var1) {
        if (this.isEnabled() && this.getBooleanValueFromSettingName("Downwards")) {
            if (var1.getKey() == mc.gameSettings.keyBindSneak.keyCode.getKeyCode()) {
                var1.cancelled = true;
                this.field23474 = true;
            }
        }
    }

    @EventTarget
    public void onHover(EventMouseHover var1) {
        if (this.isEnabled() && this.getBooleanValueFromSettingName("Downwards")) {
            if (var1.getMouseButton() == mc.gameSettings.keyBindSneak.keyCode.getKeyCode()) {
                var1.cancelled = true;
                this.field23474 = false;
            }
        }
    }

    @EventTarget
    @LowerPriority
    public void onUpdate(EventMotion event) {
        if (this.isEnabled() && this.blockFly.getValidItemCount() != 0) {
            ModuleWithModuleSettings var4 = (ModuleWithModuleSettings) Client.getInstance().moduleManager.getModuleByClass(Fly.class);
            if (!var4.isEnabled() || !var4.getStringSettingValueByName("Type").equalsIgnoreCase("Hypixel") || !var4.getModWithTypeSetToName().getStringSettingValueByName("Bypass").equals("Blink")) {
                if (!event.isPre()) {
                    if (this.pendingPlacement != null) {
                        this.blockFly.placeBlockWithSpoof(this.hand, this.pendingPlacement);
                        this.pendingPlacement = null;
                    }
                } else {
                    this.pendingPlacement = null;
                    this.refreshGroundPlacement(event);
                    event.setMoving(true);

                    if (this.useRotation) {
                        event.setYaw(this.yaw);
                        event.setPitch(this.pitch);
                    } else {
                        if (this.getBooleanValueFromSettingName("KeepRotations") && this.pitch != 999.0F) {
                            event.setYaw(this.yaw);
                            event.setPitch(this.pitch);
                        }
                    }

                    if (this.blockCache != null) {
                        Vector3d rayOrigin = new Vector3d(event.getX(), event.getY(), event.getZ());
                        this.pendingPlacement = BlockFlyHelper.getPlacementRayTrace(
                                this.blockCache.position,
                                this.blockCache.direction,
                                event.getYaw(),
                                event.getPitch(),
                                rayOrigin
                        );
                    }

                    if (mc.player.rotationYaw != event.getYaw() && mc.player.rotationPitch != event.getPitch()) {
                        this.rotationStabilityCounter = 0;
                    }
                }
            }
        }
    }

    private void refreshGroundPlacement(EventMotion event) {
        if (!event.isOnGround() || !MovementUtil.isMoving() || this.field23474 || !this.blockFly.canPlaceItem(this.hand)) {
            return;
        }

        double targetX = event.getX();
        double targetZ = event.getZ();
        BlockPos underPlayer = new BlockPos(targetX, event.getY() - 1.0, targetZ);
        if (BlockUtil.isValidBlockPosition(underPlayer)) {
            double moveX = mc.player.getMotion().x;
            double moveZ = mc.player.getMotion().z;
            double moveLength = Math.sqrt(moveX * moveX + moveZ * moveZ);
            if (moveLength < 1.0E-4) {
                double forward = mc.player.movementInput.moveForward;
                double strafe = mc.player.movementInput.moveStrafe;
                double radians = Math.toRadians(event.getYaw());
                moveX = -Math.sin(radians) * forward + Math.cos(radians) * strafe;
                moveZ = Math.cos(radians) * forward + Math.sin(radians) * strafe;
                moveLength = Math.sqrt(moveX * moveX + moveZ * moveZ);
            }
            if (moveLength > 1.0E-4) {
                targetX += moveX / moveLength * 0.45;
                targetZ += moveZ / moveLength * 0.45;
            }
        }

        BlockPos target = new BlockPos(targetX, event.getY() - 1.0, targetZ);
        if (BlockUtil.isValidBlockPosition(target)) {
            this.blockCache = null;
            this.useRotation = false;
            return;
        }

        BlockCache cache = BlockUtil.findValidBlockCache(
                target, !this.field23474 && this.getBooleanValueFromSettingName("Downwards"));
        this.blockCache = cache;
        if (cache == null) {
            this.useRotation = false;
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
            this.blockCache = null;
            this.useRotation = false;
            return;
        }

        this.yaw = rotations[0];
        this.pitch = rotations[1];
        this.useRotation = true;
        RotationCore.currentYaw = this.yaw;
        RotationCore.currentPitch = this.pitch;
    }

    @EventTarget
    @LowerPriority
    public void onUpdate(EventUpdate event) {
        this.useRotation = false;
        if (this.isEnabled() && this.blockFly.getValidItemCount() != 0) {
            ModuleWithModuleSettings var4 = (ModuleWithModuleSettings) Client.getInstance().moduleManager.getModuleByClass(Fly.class);
            if (!var4.isEnabled() || !var4.getStringSettingValueByName("Type").equalsIgnoreCase("Hypixel") || !var4.getModWithTypeSetToName().getStringSettingValueByName("Bypass").equals("Blink")) {
                this.rotationStabilityCounter++;
                this.hand = Hand.MAIN_HAND;
                if (InvManagerUtil.shouldPlaceItem(mc.player.getHeldItem(Hand.OFF_HAND).getItem())
                        && (
                        mc.player.getHeldItem(this.hand).isEmpty()
                                || !InvManagerUtil.shouldPlaceItem(mc.player.getHeldItem(this.hand).getItem())
                )) {
                    this.hand = Hand.OFF_HAND;
                }

                double var5 = mc.player.getPosX();
                double var7 = mc.player.getPosZ();
                double var9 = mc.player.getPosY();
                if (mc.player.isOnGround() && MovementUtil.isMoving() && !this.field23474) {
                    double moveX = mc.player.getMotion().x;
                    double moveZ = mc.player.getMotion().z;
                    double moveLength = Math.sqrt(moveX * moveX + moveZ * moveZ);
                    if (moveLength < 1.0E-4) {
                        double forward = mc.player.movementInput.moveForward;
                        double strafe = mc.player.movementInput.moveStrafe;
                        double radians = Math.toRadians(mc.player.rotationYaw);
                        moveX = -Math.sin(radians) * forward + Math.cos(radians) * strafe;
                        moveZ = Math.cos(radians) * forward + Math.sin(radians) * strafe;
                        moveLength = Math.sqrt(moveX * moveX + moveZ * moveZ);
                    }
                    if (moveLength > 1.0E-4) {
                        var5 += moveX / moveLength * 0.45;
                        var7 += moveZ / moveLength * 0.45;
                    }
                }
                if (mc.player.getMotion().y < 0.0
                        && mc.player.fallDistance > 1.0F
                        && BlockUtil.rayTrace(0.0F, 90.0F, 3.0F).getType() == RayTraceResult.Type.MISS) {
                    var9 += Math.min(mc.player.getMotion().y * 2.0, 4.0);
                } else if (this.field23474 && this.getBooleanValueFromSettingName("Downwards")) {
                    var9--;
                } else if ((this.getStringSettingValueByName("Speed Mode").equals("Jump") || this.getStringSettingValueByName("Speed Mode").equals("Cubecraft"))
                        && !mc.gameSettings.keyBindJump.isKeyDown()) {
                    var9 = this.field23476;
                }

                if (!BlockUtil.isValidBlockPosition(
                        new BlockPos(
                                mc.player.getPositionVec().getX(),
                                mc.player.getPositionVec().getY() - 1.0,
                                mc.player.getPositionVec().getZ()
                        )
                )) {
                    var5 = mc.player.getPositionVec().getX();
                    var7 = mc.player.getPositionVec().getZ();
                }

                BlockPos var11 = new BlockPos(var5, var9 - 1.0, var7);
                if (!BlockUtil.isValidBlockPosition(var11) && this.blockFly.canPlaceItem(this.hand)) {
                    BlockCache var12 = BlockUtil.findValidBlockCache(var11, !this.field23474 && this.getBooleanValueFromSettingName("Downwards"));
                    this.blockCache = var12;
                    if (var12 != null) {
                        float[] var13 = BlockFlyHelper.getStablePlacementRotations(
                                this.blockCache.position,
                                this.blockCache.direction,
                                this.yaw,
                                this.pitch,
                                this.yaw != 999.0F,
                                false,
                                mc.player.getPositionVec()
                        );
                        if (var13 == null) {
                            float referenceYaw = this.yaw == 999.0F ? mc.player.rotationYaw : this.yaw;
                            float referencePitch = this.pitch == 999.0F ? mc.player.rotationPitch : this.pitch;
                            var13 = BlockFlyHelper.getImmediatePlacementRotations(
                                    this.blockCache.position,
                                    this.blockCache.direction,
                                    referenceYaw,
                                    referencePitch,
                                    mc.player.getPositionVec(),
                                    mc.player.getPositionVec()
                            );
                        }
                        if (var13 != null) {
                            this.yaw = var13[0];
                            this.pitch = var13[1];
                            this.useRotation = true;
                            RotationCore.currentYaw = this.yaw;
                            RotationCore.currentPitch = this.pitch;
                        } else {
                            this.blockCache = null;
                        }
                    }
                } else {
                    if (this.getBooleanValueFromSettingName("KeepRotations") && this.pitch != 999.0F) {
                        float[] rotations = BlockFlyHelper.getStableKeepRotations(this.yaw, this.pitch, true);
                        this.yaw = rotations[0];
                        this.pitch = rotations[1];
                        this.useRotation = true;
                        RotationCore.currentYaw = this.yaw;
                        RotationCore.currentPitch = this.pitch;
                    }

                    this.blockCache = null;
                }
            }
        }
    }

    @EventTarget
    @HigherPriority
    public void method16112(EventMove event) {
        if (this.isEnabled() && this.blockFly.getValidItemCount() != 0) {
            if (mc.player.isOnGround() || BlockUtil.isAboveBounds(mc.player, 0.01F)) {
                this.field23476 = mc.player.getPosY();
            }

            if (this.getParent().getBooleanValueFromSettingName("No Sprint")) {
                mc.player.setSprinting(false);
            } else if (mc.player.movementInput.moveForward > 0.0F) {
                mc.player.setSprinting(true);
            }

            if (mc.player.isOnGround()) {
                this.offGroundTicks = 0;
            } else if (this.offGroundTicks >= 0) {
                this.offGroundTicks++;
            }

            if (this.blockFly == null) {
                this.blockFly = (BlockFly) this.getParent();
            }

            String var4 = this.getStringSettingValueByName("Speed Mode");
            switch (var4) {
                case "Jump":
                    if (mc.player.isOnGround() && MovementUtil.isMoving() && !mc.player.isSneaking() && !this.field23474) {
                        this.field23475 = false;
                        mc.player.jump();
                        ((Speed) Client.getInstance().moduleManager.getModuleByClass(Speed.class)).callHypixelSpeedMethod();
                        this.field23475 = true;
                        event.setY(mc.player.getMotion().y);
                        event.setX(mc.player.getMotion().x);
                        event.setZ(mc.player.getMotion().z);
                    }
                    break;
                case "Constant": {
                    double speed = this.constantSpeed.currentValue;
                    if (!MovementUtil.isMoving())
                        speed = 0;
                    MovementUtil.setMotion(event, speed);
                    break;
                }
                case "AAC":
                    if (this.rotationStabilityCounter == 0 && mc.player.isOnGround()) {
                        MovementUtil.setMotion(event, MovementUtil.getSmartSpeed() * 0.82);
                    }
                    break;
                case "Cubecraft":
                    double speed = 0.2;
                    float newYaw = this.getCorrectedYaw(MathHelper.wrapDegrees(mc.player.rotationYaw));
                    if (mc.gameSettings.keyBindJump.isKeyDown()) {
                        mc.timer.timerSpeed = 1.0F;
                    } else if (mc.player.isOnGround()) {
                        if (MovementUtil.isMoving() && !mc.player.isSneaking() && !this.field23474) {
                            event.setY(1.00000000000001);
                        }
                    } else if (this.offGroundTicks == 1) {
                        if (event.getY() <= 0.9) {
                            this.offGroundTicks = -1;
                        } else {
                            event.setY(0.122);
                            mc.timer.timerSpeed = 0.7F;
                            speed = 2.4;
                        }
                    } else if (this.offGroundTicks == 2) {
                        if (event.getY() > 0.05) {
                            this.offGroundTicks = -1;
                        } else {
                            mc.timer.timerSpeed = 0.7F;
                            speed = 0.28;
                        }
                    } else if (this.offGroundTicks == 3) {
                        mc.timer.timerSpeed = 0.3F;
                        speed = 2.4;
                    } else if (this.offGroundTicks == 4) {
                        speed = 0.28;
                        mc.timer.timerSpeed = 1.0F;
                    } else if (this.offGroundTicks == 6) {
                        event.setY(-1.023456987345906);
                    }

                    if (!MovementUtil.isMoving()) {
                        speed = 0.0;
                    }

                    if (mc.player.fallDistance < 1.0F) {
                        MovementUtil.setMotion(event, speed, newYaw, newYaw, 360.0F);
                    }

                    mc.player.setMotion(mc.player.getMotion().x, event.getY(), mc.player.getMotion().z);
                    break;
                case "Slow":
                    if (mc.player.isOnGround()) {
                        event.setX(event.getX() * 0.75);
                        event.setZ(event.getZ() * 0.75);
                    } else {
                        event.setX(event.getX() * 0.93);
                        event.setZ(event.getZ() * 0.93);
                    }
                    break;
                case "Sneak":
                    if (mc.player.isOnGround()) {
                        event.setX(event.getX() * 0.65);
                        event.setZ(event.getZ() * 0.65);
                    } else {
                        event.setX(event.getX() * 0.85);
                        event.setZ(event.getZ() * 0.85);
                    }
            }

            this.blockFly.performTower(event);
        }
    }


    public float getCorrectedYaw(float yaw) {
        float newYaw = 0.0F;
        float strafe = mc.player.moveStrafing;
        float forward = mc.player.moveForward;

        if (!(strafe > 0.0F)) {
            if (strafe < 0.0F) {
                if (!(forward > 0.0F)) {
                    if (!(forward < 0.0F)) {
                        yaw += 90.0F;
                    } else {
                        yaw -= 45.0F;
                    }
                } else {
                    yaw += 45.0F;
                }
            }
        } else if (!(forward > 0.0F)) {
            if (!(forward < 0.0F)) {
                yaw -= 90.0F;
            } else {
                yaw += 45.0F;
            }
        } else {
            yaw -= 45.0F;
        }

        if (yaw >= 45.0F && yaw <= 135.0F) {
            newYaw = 90.0F;
        } else if (yaw >= 135.0F || yaw <= -135.0F) {
            newYaw = 180.0F;
        } else if (yaw <= -45.0F && yaw >= -135.0F) {
            newYaw = -90.0F;
        } else if (yaw >= -45.0F && yaw <= 45.0F) {
            newYaw = 0.0F;
        }

        if (forward < 0.0F) {
            newYaw -= 180.0F;
        }

        return newYaw + 90.0F;
    }

}
