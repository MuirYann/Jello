package com.mentalfrostbyte.jello.module.impl.player;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.impl.movement.ElytraFly;
import com.mentalfrostbyte.jello.module.impl.render.Breadcrumbs;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoBlockController;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoGoal;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoLog;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoObstacleClassifier;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoPath;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import net.minecraft.block.BlockState;
import net.minecraft.item.Items;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;
import team.sdhq.eventBus.annotations.EventTarget;

/**
 * Minimal ToGo walk controller.
 *
 * <p>It follows ToGo's route with the normal movement keys instead of
 * teleporting.  Rotation is applied in EventMotion (before the player tick)
 * and movement keys are held in EventUpdate.  When there is no route the
 * module does nothing, so it is safe to leave enabled.</p>
 */
public class AutoWalk extends Module {
    public enum Mode {
        WALK,
        BRIDGE,
        BLOCKFLY,
        ELYTRA
    }

    private static ToGoPath route;
    private static Mode mode = Mode.WALK;
    private static boolean walking;
    private static int nearestTick;
    private static int progressIndex;
    private static int actionCooldown;
    private static float inputForward = 1.0F;
    private static boolean usingBlockFly;
    private static boolean usingElytra;
    private static boolean autoMine = true;
    private static boolean elytraLegit;
    private static boolean elytraSilent = true;
    private static int elytraBoostCooldown;
    private static int cancelKey = 2;
    private static boolean cancelKeyDown;
    private static int localDetourTicks;
    private static int localDetourSign = 1;
    private static Runnable noBlocksHandler;
    private static Runnable detourHandler;

    public AutoWalk() {
        super(ModuleCategory.PLAYER, "AutoWalk", "Follows a ToGo route");
        this.setHiddenFromClickGui(true);
    }

    public static void startRoute(ToGoPath path) {
        startRoute(path, Mode.WALK);
    }

    public static void startRoute(ToGoPath path, Mode newMode) {
        if (path == null || path.isEmpty()) {
            ToGoLog.warn("AutoWalk start ignored: empty route");
            return;
        }

        stopAuxiliaryModules();
        route = path;
        mode = newMode == null ? Mode.WALK : newMode;
        walking = true;
        nearestTick = 0;
        progressIndex = 0;
        actionCooldown = 0;
        elytraBoostCooldown = 0;
        inputForward = 1.0F;
        cancelKeyDown = false;
        localDetourTicks = 0;
        localDetourSign = 1;

        if (mode == Mode.BLOCKFLY) {
            BlockFly blockFly = (BlockFly) Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
            if (blockFly != null) {
                blockFly.setSetting("Type", "Smooth");
                blockFly.setEnabled(true);
                usingBlockFly = true;
                ToGoLog.info("BlockFly enabled for ToGo");
            }
        } else if (mode == Mode.ELYTRA) {
            if (elytraLegit) {
                ToGoLog.info("Elytra legit mode (vanilla + fireworks)");
            } else {
                ElytraFly elytraFly = (ElytraFly) Client.getInstance().moduleManager.getModuleByClass(ElytraFly.class);
                if (elytraFly != null) {
                    elytraFly.setEnabled(true);
                    usingElytra = true;
                    ToGoLog.info("ElytraFly enabled for ToGo");
                }
            }
        }

        Module module = Client.getInstance().moduleManager.getModuleByClass(AutoWalk.class);
        if (module != null) {
            module.setEnabled(true);
        } else {
            ToGoLog.warn("AutoWalk module is not registered");
        }
        ToGoLog.info("AutoWalk started (" + mode + ", " + path.size() + " points)");
    }

    public static void stopRoute() {
        if (walking) {
            ToGoLog.info("AutoWalk stopped");
        }
        walking = false;
        route = null;
        nearestTick = 0;
        progressIndex = 0;
        actionCooldown = 0;
        inputForward = 0.0F;
        cancelKeyDown = false;
        localDetourTicks = 0;
        releaseKeys();
        stopAuxiliaryModules();
        clearBreadcrumbs();
    }

    private static void clearBreadcrumbs() {
        Module module = Client.getInstance().moduleManager.getModuleByClass(Breadcrumbs.class);
        if (module instanceof Breadcrumbs) {
            ((Breadcrumbs) module).clearToGoRoute();
        }
    }

    private static void stopAuxiliaryModules() {
        if (usingBlockFly) {
            BlockFly blockFly = (BlockFly) Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
            if (blockFly != null) {
                blockFly.setEnabled(false);
            }
            usingBlockFly = false;
        }
        if (usingElytra) {
            ElytraFly elytraFly = (ElytraFly) Client.getInstance().moduleManager.getModuleByClass(ElytraFly.class);
            if (elytraFly != null) {
                elytraFly.setEnabled(false);
            }
            usingElytra = false;
        }
    }

    public static void setNoBlocksHandler(Runnable handler) {
        noBlocksHandler = handler;
    }

    public static void setDetourHandler(Runnable handler) {
        detourHandler = handler;
    }

    public static void setAutoMine(boolean value) {
        autoMine = value;
    }

    public static void setElytraMode(boolean legit, boolean silent) {
        elytraLegit = legit;
        elytraSilent = silent;
    }

    public static void setCancelKey(int key) {
        cancelKey = key;
    }

    public static int getCancelKey() {
        return cancelKey;
    }

    public static boolean isWalking() {
        return walking;
    }

    public static void beginLocalDetour(BlockPos obstacle) {
        if (obstacle == null || mc.player == null) {
            return;
        }
        localDetourTicks = 24;
        double dx = obstacle.getX() + 0.5D - mc.player.getPosX();
        double dz = obstacle.getZ() + 0.5D - mc.player.getPosZ();
        float yaw = (float) Math.toRadians(mc.player.rotationYaw);
        float rightX = (float) -Math.cos(yaw);
        float rightZ = (float) -Math.sin(yaw);
        localDetourSign = dx * rightX + dz * rightZ > 0.0D ? -1 : 1;
        ToGoLog.info("local sidestep sign " + localDetourSign + " around " + obstacle);
    }

    private static void releaseKeys() {
        if (mc != null && mc.gameSettings != null) {
            mc.gameSettings.keyBindForward.setPressed(false);
            mc.gameSettings.keyBindJump.setPressed(false);
            mc.gameSettings.keyBindSneak.setPressed(false);
        }
    }

    @Override
    public void onDisable() {
        walking = false;
        route = null;
        nearestTick = 0;
        progressIndex = 0;
        actionCooldown = 0;
        inputForward = 0.0F;
        cancelKeyDown = false;
        localDetourTicks = 0;
        releaseKeys();
        stopAuxiliaryModules();
        clearBreadcrumbs();
    }

    @EventTarget
    public void onKeyPress(EventKeyPress event) {
        if (!walking || cancelKey < 0) {
            return;
        }
        if (event.getKey() == cancelKey) {
            stopRoute();
            ToGoLog.info("ToGo cancelled by bind " + cancelKey);
            event.cancelled = true;
        }
    }

    @EventTarget
    public void onMoveInput(EventMoveInput event) {
        if (!this.isEnabled() || !walking || route == null || mc.player == null) {
            return;
        }
        event.forward = inputForward;
        event.strafe = 0.0F;
        event.sneaking = false;
        if (localDetourTicks > 0 && mode != Mode.ELYTRA) {
            event.forward = 1.0F;
            event.strafe = (float) localDetourSign * 0.85F;
        }
        if (mode == Mode.ELYTRA && elytraLegit) {
            event.jumping = !mc.player.isOnGround() && !mc.player.isElytraFlying();
        }
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!this.isEnabled() || !walking || route == null || mc.player == null || !event.pre) {
            return;
        }

        BlockPos playerPos = mc.player.getPosition();
        int index = route.getNearest();
        if (nearestTick++ % 5 == 0) {
            index = route.updateNearest(playerPos);
        }
        progressIndex = Math.max(progressIndex, index);
        if (index < progressIndex - 2) {
            index = progressIndex;
        }

        if (mode == Mode.ELYTRA) {
            BlockPos goal = route.getLast();
            if (goal != null) {
                double dx = goal.getX() + 0.5D - mc.player.getPosX();
                double dy = goal.getY() - mc.player.getPosY();
                double dz = goal.getZ() + 0.5D - mc.player.getPosZ();
                double horizontal = Math.sqrt(dx * dx + dz * dz);
                float targetYaw = event.getYaw();
                if (horizontal > 0.5D) {
                    targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                }
                float targetPitch = (float) Math.max(-60.0D, Math.min(60.0D,
                        -Math.toDegrees(Math.atan2(dy, Math.max(horizontal, 1.0D)))));
                event.setYaw(targetYaw);
                event.setPitch(targetPitch);
                RotationCore.currentYaw = targetYaw;
                RotationCore.currentPitch = targetPitch;
                if (!elytraSilent) {
                    mc.player.rotationYaw = targetYaw;
                    mc.player.rotationPitch = targetPitch;
                }
            }
            return;
        }

        BlockPos next = route.get(Math.min(index + 1, route.size() - 1));
        ToGoObstacleClassifier.Result obstacle = inspectForWalk(next);
        BlockPos aim = obstacle.decision == ToGoObstacleClassifier.Decision.CLEAR ? next : obstacle.block;
        if (aim != null) {
            aimAt(aim, obstacle.decision == ToGoObstacleClassifier.Decision.MINE);
            event.setYaw(mc.player.rotationYaw);
            event.setPitch(mc.player.rotationPitch);
        }

        BlockPos finalPoint = route.getLast();
        if (finalPoint != null && ToGoGoal.reached(playerPos, finalPoint)) {
            ToGoLog.info("AutoWalk arrived at " + finalPoint.getX() + " " + finalPoint.getY() + " " + finalPoint.getZ());
            stopRoute();
        }
    }

    @EventTarget
    public void TickEvent(EventUpdate event) {
        if (!this.isEnabled() || !walking || route == null || mc.player == null) {
            return;
        }

        if (cancelKey >= 0 && mc.getMainWindow() != null) {
            boolean down = GLFW.glfwGetMouseButton(mc.getMainWindow().getHandle(), cancelKey) == GLFW.GLFW_PRESS;
            if (down && !cancelKeyDown) {
                cancelKeyDown = true;
                stopRoute();
                ToGoLog.info("ToGo cancelled by polled bind " + cancelKey);
                return;
            }
            if (!down) {
                cancelKeyDown = false;
            }
        }

        BlockPos playerPos = mc.player.getPosition();
        BlockPos finalPoint = route.getLast();
        boolean arrived = finalPoint != null && (mode == Mode.ELYTRA
                ? ToGoGoal.reachedHorizontal(playerPos, finalPoint)
                : ToGoGoal.reached(playerPos, finalPoint));
        if (arrived) {
            stopRoute();
            return;
        }

        if (localDetourTicks > 0) {
            localDetourTicks--;
            inputForward = 1.0F;
            mc.gameSettings.keyBindForward.setPressed(true);
            return;
        }

        if (mode == Mode.ELYTRA) {
            inputForward = 1.0F;
            BlockPos goal = route.getLast();
            if (elytraSilent) {
                aimSilent(goal);
            } else {
                aimAt(goal, false);
            }
            tickElytra();
            return;
        }

        int index = route.getNearest();
        BlockPos next = route.get(Math.min(index + 1, route.size() - 1));
        ToGoObstacleClassifier.Result obstacle = inspectForWalk(next);
        BlockPos obstruction = obstacle.decision == ToGoObstacleClassifier.Decision.CLEAR
                ? null
                : obstacle.block;
        aimAt(obstruction != null ? obstruction : next, obstruction != null);
        inputForward = 1.0F;
        if (obstacle.decision == ToGoObstacleClassifier.Decision.DETOUR) {
            inputForward = 0.0F;
            mc.gameSettings.keyBindForward.setPressed(false);
            ToGoLog.warn("ToGo detour: " + obstacle.reason + " at "
                    + (obstacle.block == null ? next : obstacle.block));
            ToGoPath beforeRoute = route;
            Runnable handler = detourHandler;
            if (handler != null) {
                handler.run();
            }
            if (walking && route == beforeRoute) {
                beginLocalDetour(obstacle.block == null ? next : obstacle.block);
            }
            return;
        }
        if (obstacle.decision == ToGoObstacleClassifier.Decision.MINE) {
            inputForward = 0.0F;
            mc.gameSettings.keyBindForward.setPressed(false);
            if (!ToGoBlockController.mine(obstacle.block)) {
                beginLocalDetour(obstacle.block == null ? next : obstacle.block);
            }
            return;
        }

        if (mode == Mode.BRIDGE) {
            if (!tickBridge(playerPos, next)) {
                inputForward = 0.0F;
                return;
            }
        }

        double dx = next.getX() + 0.5D - mc.player.getPosX();
        double dz = next.getZ() + 0.5D - mc.player.getPosZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);

        mc.gameSettings.keyBindForward.setPressed(horizontal > 0.35D);
        boolean needJump = next.getY() > playerPos.getY() && mc.player.isOnGround();
        if (mc.player.collidedHorizontally && mc.player.isOnGround()) {
            needJump = true;
        }
        if (needJump) {
            mc.player.jump();
        }
        mc.gameSettings.keyBindJump.setPressed(needJump);
    }

    private static ToGoObstacleClassifier.Result inspectForWalk(BlockPos next) {
        ToGoObstacleClassifier.Result result = ToGoObstacleClassifier.inspectAhead(next);
        if (!autoMine && result.decision == ToGoObstacleClassifier.Decision.MINE) {
            return ToGoObstacleClassifier.Result.detour(result.block, result.hardness, "auto mine disabled");
        }
        return result;
    }

    private static void aimAt(BlockPos target, boolean includePitch) {
        if (target == null || mc.player == null) {
            return;
        }
        double dx = target.getX() + 0.5D - mc.player.getPosX();
        double dy = target.getY() + 0.5D - (mc.player.getPosY() + mc.player.getEyeHeight());
        double dz = target.getZ() + 0.5D - mc.player.getPosZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal > 0.01D) {
            mc.player.rotationYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            mc.player.prevRotationYaw = mc.player.rotationYaw;
            RotationCore.currentYaw = mc.player.rotationYaw;
        }
        if (includePitch) {
            mc.player.rotationPitch = (float) Math.max(-80.0D, Math.min(80.0D,
                    -Math.toDegrees(Math.atan2(dy, Math.max(horizontal, 1.0D)))));
            mc.player.prevRotationPitch = mc.player.rotationPitch;
            RotationCore.currentPitch = mc.player.rotationPitch;
        }
    }

    private static void aimSilent(BlockPos target) {
        if (target == null || mc.player == null) {
            return;
        }
        double dx = target.getX() + 0.5D - mc.player.getPosX();
        double dy = target.getY() + 0.5D - (mc.player.getPosY() + mc.player.getEyeHeight());
        double dz = target.getZ() + 0.5D - mc.player.getPosZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal > 0.01D) {
            RotationCore.currentYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        }
        RotationCore.currentPitch = (float) Math.max(-45.0D, Math.min(45.0D,
                -Math.toDegrees(Math.atan2(dy, Math.max(horizontal, 1.0D)))));
    }

    private static boolean tickBridge(BlockPos playerPos, BlockPos next) {
        boolean belowAir = isGap(playerPos.down());
        boolean aheadAir = mode == Mode.BRIDGE && next.getY() <= playerPos.getY() && isGap(next.down());
        if (!belowAir && !aheadAir) {
            return true;
        }

        mc.gameSettings.keyBindForward.setPressed(false);
        if (!ToGoBlockController.canPlace()) {
            ToGoLog.warn("no blocks for bridge");
            Runnable handler = noBlocksHandler;
            if (handler != null) {
                handler.run();
            } else {
                stopRoute();
            }
            return false;
        }

        if (actionCooldown++ % 3 != 0) {
            return false;
        }

        float yaw = mc.player.rotationYaw;
        float pitch = mc.player.rotationPitch;
        boolean placed = belowAir
                ? ToGoBlockController.placeBelow(playerPos, yaw, pitch)
                : ToGoBlockController.placeAhead(next, mc.player.getPosY(), yaw, pitch);
        if (!placed) {
            ToGoLog.warn("bridge placement failed");
            return false;
        }
        return true;
    }

    private static boolean isGap(BlockPos pos) {
        if (mc.world == null) {
            return false;
        }
        BlockState state = mc.world.getBlockState(pos);
        return state.getMaterial().isReplaceable() && !state.getMaterial().isLiquid();
    }

    private static void tickElytra() {
        mc.gameSettings.keyBindForward.setPressed(true);
        mc.gameSettings.keyBindSneak.setPressed(false);
        mc.gameSettings.keyBindJump.setPressed(false);

        if (mc.player.isOnGround()) {
            mc.player.jump();
            return;
        }

        BlockPos goal = route.getLast();
        if (goal == null) {
            return;
        }
        double dx = goal.getX() + 0.5D - mc.player.getPosX();
        double dy = goal.getY() + 0.5D - (mc.player.getPosY() + mc.player.getEyeHeight());
        double dz = goal.getZ() + 0.5D - mc.player.getPosZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.max(-45.0D, Math.min(45.0D,
                -Math.toDegrees(Math.atan2(dy, Math.max(horizontal, 1.0D)))));

        if (elytraLegit) {
            // Vanilla elytra reads the local pitch/yaw for its physics, so the
            // legit mode has to keep those values in sync with the route.
            mc.player.rotationYaw = yaw;
            mc.player.rotationPitch = pitch;
            mc.player.prevRotationYaw = yaw;
            mc.player.prevRotationPitch = pitch;
            RotationCore.currentYaw = yaw;
            RotationCore.currentPitch = pitch;

            if (!mc.player.isElytraFlying()) {
                return;
            }
            if (++elytraBoostCooldown % 40 == 20 && horizontal > 30.0D) {
                useFirework();
            }
        } else if (!elytraSilent) {
            mc.player.rotationYaw = yaw;
            mc.player.rotationPitch = pitch;
            mc.player.prevRotationYaw = yaw;
            mc.player.prevRotationPitch = pitch;
        }
    }

    private static void useFirework() {
        int slot = InvManagerUtil.getSlotWithMaxItemCount(Items.FIREWORK_ROCKET);
        if (slot < 0 || mc.player == null) {
            return;
        }
        int current = mc.player.inventory.currentItem;
        if (slot != current) {
            mc.getConnection().sendPacket(new CHeldItemChangePacket(slot));
        }
        mc.getConnection().sendPacket(new CPlayerTryUseItemPacket(Hand.MAIN_HAND));
        if (slot != current) {
            mc.getConnection().sendPacket(new CHeldItemChangePacket(current));
        }
    }
}

