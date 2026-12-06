package com.mentalfrostbyte.jello.module.impl.player;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventKeyPress;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.impl.movement.ElytraFly;
import com.mentalfrostbyte.jello.module.impl.render.Breadcrumbs;
import com.mentalfrostbyte.jello.util.game.world.pathing.*;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import net.minecraft.item.ElytraItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.glfw.GLFW;
import team.sdhq.eventBus.annotations.EventTarget;

public class AutoWalk extends Module {
    public enum Mode { WALK, BRIDGE, BLOCKFLY, ELYTRA }

    private static ToGoPath route;
    private static ToGoRouteTracker tracker;
    private static Object routeWorld;
    private static Mode mode = Mode.WALK;
    private static boolean walking;
    private static float inputForward;
    private static boolean jumpInput;
    private static boolean usingBlockFly;
    private static boolean usingElytra;
    private static boolean autoMine = true;
    private static boolean elytraLegit;
    private static boolean elytraSilent = true;
    private static int elytraBoostCooldown;
    private static int cancelKey = 2;
    private static boolean cancelKeyDown;
    private static int actionCooldown;
    private static int replanCooldown;
    private static int failedReplans;
    private static int stuckTicks;
    private static BlockPos miningTarget;
    private static int miningTicks;
    private static int takeoffTicks;
    private static float flightYaw;
    private static double lastX;
    private static double lastY;
    private static double lastZ;

    public AutoWalk() {
        super(ModuleCategory.PLAYER, "AutoWalk", "Follows a ToGo route");
        this.setHiddenFromClickGui(true);
    }

    public static void startRoute(ToGoPath path) {
        startRoute(path, Mode.WALK);
    }

    public static void startRoute(ToGoPath path, Mode newMode) {
        if (path == null || path.isEmpty() || mc.player == null || mc.world == null
                || !path.belongsTo(mc.world)) {
            stopRoute();
            ToGoLog.warn("AutoWalk start rejected: empty or stale world route");
            return;
        }
        Mode requested = newMode == null ? Mode.WALK : newMode;
        // A caller cannot reuse a flight/bridge cache after switching to ordinary walking.
        if (requested == Mode.WALK && path.getTravel() != ToGoSearch.Travel.WALK) {
            path = ToGoPathfinder.planSolid(mc.player.getPosition(), path.getGoal());
            if (path.isEmpty()) {
                stopRoute();
                ToGoLog.warn("No supported walking route");
                return;
            }
        }
        stopMining();
        stopAuxiliaryModules();
        route = path;
        tracker = path.newTracker();
        routeWorld = mc.world;
        mode = requested;
        walking = true;
        actionCooldown = 0;
        replanCooldown = 0;
        failedReplans = 0;
        stuckTicks = 0;
        lastX = mc.player.getPosX();
        lastY = mc.player.getPosY();
        lastZ = mc.player.getPosZ();
        elytraBoostCooldown = 0;
        takeoffTicks = 0;
        flightYaw = mc.player.rotationYaw;
        inputForward = 0.0F;
        jumpInput = false;
        cancelKeyDown = cancelKey >= 0 && mc.getMainWindow() != null
                && GLFW.glfwGetMouseButton(mc.getMainWindow().getHandle(), cancelKey) == GLFW.GLFW_PRESS;
        if (mode == Mode.BLOCKFLY) {
            BlockFly blockFly = (BlockFly) Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
            if (blockFly != null && !blockFly.isEnabled()) {
                blockFly.setEnabled(true);
                usingBlockFly = true;
            }
        } else if (mode == Mode.ELYTRA && !elytraLegit) {
            ElytraFly elytraFly = (ElytraFly) Client.getInstance().moduleManager.getModuleByClass(ElytraFly.class);
            if (elytraFly != null && !elytraFly.isEnabled()) {
                elytraFly.setEnabled(true);
                usingElytra = true;
            }
        }
        if (mode == Mode.ELYTRA && !elytraLegit && elytraModule() != null) {
            elytraModule().setToGoControl(flightYaw, 0.0D, 0.0D);
        }
        Module module = Client.getInstance().moduleManager.getModuleByClass(AutoWalk.class);
        if (module == null) {
            stopRoute();
            ToGoLog.warn("AutoWalk module is not registered");
            return;
        }
        module.setEnabled(true);
        showBreadcrumbs();
        ToGoLog.info("AutoWalk started (" + mode + ", " + path.size() + " points)");
    }

    public static void stopRoute() {
        walking = false;
        route = null;
        tracker = null;
        routeWorld = null;
        inputForward = 0.0F;
        jumpInput = false;
        stuckTicks = 0;
        releaseKeys();
        stopMining();
        stopAuxiliaryModules();
        Module module = Client.getInstance().moduleManager.getModuleByClass(Breadcrumbs.class);
        if (module instanceof Breadcrumbs) {
            ((Breadcrumbs) module).clearToGoRoute();
        }
        ToGoNetherPathfinder.reset();
    }

    private static void showBreadcrumbs() {
        Module module = Client.getInstance().moduleManager.getModuleByClass(Breadcrumbs.class);
        if (module instanceof Breadcrumbs) {
            ((Breadcrumbs) module).setToGoRoute(route);
        }
    }

    private static ElytraFly elytraModule() {
        return (ElytraFly) Client.getInstance().moduleManager.getModuleByClass(ElytraFly.class);
    }

    private static void stopMining() {
        if (miningTarget != null && mc.playerController != null && mc.player != null && mc.world != null) {
            mc.playerController.resetBlockRemoving();
        }
        miningTarget = null;
        miningTicks = 0;
    }

    private static void stopAuxiliaryModules() {
        ElytraFly flight = elytraModule();
        if (flight != null) flight.clearToGoControl();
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

    public static void setAutoMine(boolean value) { autoMine = value; }
    public static void setElytraMode(boolean legit, boolean silent) { elytraLegit = legit; elytraSilent = silent; }
    public static void setCancelKey(int key) { cancelKey = key; }
    public static int getCancelKey() { return cancelKey; }
    public static boolean isWalking() { return walking; }

    public static void beginLocalDetour(BlockPos obstacle) {
        replan("obstacle", false);
    }

    private static void releaseKeys() {
        if (mc.gameSettings != null) {
            mc.gameSettings.keyBindForward.setPressed(false);
            mc.gameSettings.keyBindJump.setPressed(false);
            mc.gameSettings.keyBindSneak.setPressed(false);
        }
    }

    private static void pauseMovement() {
        inputForward = 0.0F;
        jumpInput = false;
        releaseKeys();
        if (walking && mode == Mode.ELYTRA && !elytraLegit) {
            ElytraFly flight = elytraModule();
            if (flight != null) flight.setToGoControl(flightYaw, 0.0D, 0.0D);
        }
    }

    @Override
    public void onDisable() {
        stopRoute();
    }

    @EventTarget
    public void onWorldLoad(EventLoadWorld event) {
        stopRoute();
    }

    @EventTarget
    public void onKeyPress(EventKeyPress event) {
        if (walking && cancelKey >= 0 && event.getKey() == cancelKey) {
            stopRoute();
            ToGoLog.info("ToGo cancelled by bind " + cancelKey);
            event.cancelled = true;
        }
    }

    private static boolean validSession() {
        if (!walking || route == null || tracker == null) {
            return false;
        }
        if (mc.player == null || mc.world == null || mc.world != routeWorld || !route.belongsTo(mc.world)
                || !mc.player.isAlive() || mc.player.isPassenger()) {
            stopRoute();
            return false;
        }
        return true;
    }

    @EventTarget
    public void onMoveInput(EventMoveInput event) {
        if (!this.isEnabled() || !validSession()) {
            return;
        }
        event.forward = mc.currentScreen == null ? inputForward : 0.0F;
        event.strafe = 0.0F;
        event.jumping = mc.currentScreen == null && jumpInput;
        event.sneaking = false;
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!this.isEnabled() || !event.pre || !validSession() || mc.currentScreen != null) {
            return;
        }
        BlockPos next = target();
        if (next == null) {
            return;
        }
        if (mode == Mode.ELYTRA) {
            aimFlight(next, elytraSilent && !elytraLegit);
            event.setYaw(RotationCore.currentYaw);
            event.setPitch(RotationCore.currentPitch);
        } else {
            aimAt(miningTarget == null ? next : miningTarget, miningTarget != null);
            event.setYaw(mc.player.rotationYaw);
            event.setPitch(mc.player.rotationPitch);
        }
    }

    private static BlockPos target() {
        if (tracker == null || route == null || mc.player == null) {
            return null;
        }
        int index = tracker.update(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ(), mode == Mode.ELYTRA);
        return tracker.finished() ? null : route.get(index);
    }

    @EventTarget
    public void TickEvent(EventUpdate event) {
        if (!this.isEnabled() || !validSession()) {
            return;
        }
        if (cancelKey >= 0 && mc.getMainWindow() != null) {
            boolean down = GLFW.glfwGetMouseButton(mc.getMainWindow().getHandle(), cancelKey) == GLFW.GLFW_PRESS;
            if (down && !cancelKeyDown) {
                stopRoute();
                return;
            }
            cancelKeyDown = down;
        }
        if (mc.currentScreen != null) {
            pauseMovement();
            stopMining();
            return;
        }
        if (replanCooldown > 0) {
            replanCooldown--;
        }
        BlockPos next = target();
        if (next == null) {
            pauseMovement();
            if (route.isComplete()) {
                ToGoLog.info("AutoWalk arrived at " + route.getGoal());
                stopRoute();
            } else {
                replan("continue partial route", false);
            }
            return;
        }
        if (!ToGoPathfinder.isLoaded(next) || !ToGoPathfinder.isLoaded(mc.player.getPosition())) {
            pauseMovement();
            replan("waiting for loaded terrain", false);
            return;
        }
        if (mode == Mode.ELYTRA) {
            if (!ToGoPathfinder.canTraverse(mc.player.getPosition(), next, false)) {
                pauseMovement();
                replan("flight corridor changed", false);
                return;
            }
            inputForward = 1.0F;
            aimFlight(next, elytraSilent && !elytraLegit);
            tickElytra(next);
            if (walking) updateProgress();
            return;
        }
        aimAt(next, false);
        ToGoObstacleClassifier.Result obstacle = ToGoObstacleClassifier.inspectAhead(next);
        if (obstacle.decision != ToGoObstacleClassifier.Decision.CLEAR) {
            pauseMovement();
            if (autoMine && obstacle.decision == ToGoObstacleClassifier.Decision.MINE) {
                if (!obstacle.block.equals(miningTarget)) {
                    stopMining();
                    miningTarget = obstacle.block.toImmutable();
                }
                if (++miningTicks > 200 || !ToGoBlockController.mine(obstacle.block)) {
                    stopMining();
                    replan("mining made no progress", false);
                }
            } else {
                stopMining();
                replan(obstacle.reason, false);
            }
            return;
        }
        stopMining();
        if (mode == Mode.BRIDGE || mode == Mode.BLOCKFLY) {
            if (!tickBridge(next)) {
                pauseMovement();
                return;
            }
        } else if (!safeToAdvance(next)) {
            pauseMovement();
            replan("unsafe ledge or changed ground", false);
            return;
        }
        double dx = next.getX() + 0.5D - mc.player.getPosX();
        double dz = next.getZ() + 0.5D - mc.player.getPosZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        inputForward = distance > 0.12D ? (distance < 0.8D ? 0.55F : 1.0F) : 0.0F;
        mc.gameSettings.keyBindForward.setPressed(inputForward > 0.0F);
        jumpInput = next.getY() > mc.player.getPosY() + 0.5D && mc.player.isOnGround();
        if (jumpInput) {
            mc.player.jump();
        }
        mc.gameSettings.keyBindJump.setPressed(jumpInput);
        updateProgress();
    }

    private static void updateProgress() {
        double dx = mc.player.getPosX() - lastX;
        double dy = mc.player.getPosY() - lastY;
        double dz = mc.player.getPosZ() - lastZ;
        if (dx * dx + dy * dy + dz * dz > 0.04D) {
            lastX = mc.player.getPosX();
            lastY = mc.player.getPosY();
            lastZ = mc.player.getPosZ();
            stuckTicks = 0;
            failedReplans = 0;
        } else if (inputForward > 0.0F && ++stuckTicks >= 40) {
            pauseMovement();
            replan("no walking progress", false);
            stuckTicks = 0;
        }
    }

    private static void replan(String reason, boolean supportedOnly) {
        pauseMovement();
        stopMining();
        if (!validSession() || replanCooldown > 0) {
            return;
        }
        replanCooldown = 20;
        if (++failedReplans > 3) {
            ToGoLog.warn("ToGo stopped after repeated replans: " + reason);
            stopRoute();
            return;
        }
        ToGoSearch.Travel travel = supportedOnly || mode == Mode.WALK ? ToGoSearch.Travel.WALK
                : mode == Mode.ELYTRA ? ToGoSearch.Travel.FLY : ToGoSearch.Travel.BRIDGE;
        ToGoPath replacement = ToGoPathfinder.plan(mc.player.getPosition(), route.getGoal(), travel);
        if (replacement.isEmpty()) {
            ToGoLog.warn("ToGo paused: " + reason);
            return;
        }
        if (supportedOnly) {
            stopAuxiliaryModules();
            mode = Mode.WALK;
        }
        route = replacement;
        tracker = replacement.newTracker();
        showBreadcrumbs();
        ToGoLog.info("ToGo replanned: " + reason + " (" + replacement.size() + " points)");
    }

    /** Probe the player's footprint ahead, not just the possibly distant waypoint. */
    private static boolean safeToAdvance(BlockPos next) {
        return firstUnsafeFooting(next) == null;
    }

    private static BlockPos firstUnsafeFooting(BlockPos next) {
        double dx = next.getX() + 0.5D - mc.player.getPosX();
        double dz = next.getZ() + 0.5D - mc.player.getPosZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 0.01D) {
            return ToGoPathfinder.isSafeFooting(mc.player.getPosition()) ? null : mc.player.getPosition();
        }
        Vector3d motion = mc.player.getMotion();
        double lookAhead = Math.min(length, Math.max(0.65D, Math.hypot(motion.x, motion.z) * 3.0D + 0.3D));
        int samples = Math.max(1, (int) Math.ceil(lookAhead / 0.2D));
        int feetY = (int) Math.floor(mc.player.getPosY() + 0.001D);
        for (int sample = 0; sample <= samples; sample++) {
            double distance = lookAhead * sample / samples;
            double x = mc.player.getPosX() + dx / length * distance;
            double z = mc.player.getPosZ() + dz / length * distance;
            for (double ox : new double[]{-0.29D, 0.29D}) {
                for (double oz : new double[]{-0.29D, 0.29D}) {
                    boolean support = false;
                    for (int dy = 1; dy >= -3; dy--) {
                        BlockPos feet = new BlockPos(x + ox, feetY + dy, z + oz);
                        if (ToGoPathfinder.isSafeFooting(feet)) { support = true; break; }
                    }
                    if (!support) return new BlockPos(x + ox, feetY, z + oz);
                }
            }
        }
        return null;
    }

    private static boolean tickBridge(BlockPos next) {
        BlockPos placement = firstUnsafeFooting(next);
        if (placement == null) return true;
        if (!ToGoPathfinder.isLoaded(placement)) {
            replan("bridge chunk unloaded", false);
            return false;
        }
        if (!ToGoBlockController.canPlace()) {
            replan("no blocks, looking for supported ground", true);
            return false;
        }
        if (actionCooldown++ % 3 == 0) {
            ToGoBlockController.placeBelow(placement, mc.player.rotationYaw, mc.player.rotationPitch);
        }
        if (++stuckTicks >= 60) {
            stuckTicks = 0;
            replan("bridge placement made no progress", false);
        }
        return false;
    }

    private static void aimAt(BlockPos target, boolean pitch) {
        if (target == null || mc.player == null) {
            return;
        }
        double dx = target.getX() + 0.5D - mc.player.getPosX();
        double dz = target.getZ() + 0.5D - mc.player.getPosZ();
        if (dx * dx + dz * dz > 0.0001D) {
            mc.player.rotationYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            mc.player.prevRotationYaw = mc.player.rotationYaw;
            RotationCore.currentYaw = mc.player.rotationYaw;
        }
        if (pitch) {
            double dy = target.getY() + 0.5D - mc.player.getPosY() - mc.player.getEyeHeight();
            mc.player.rotationPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.0001D, Math.hypot(dx, dz))));
            RotationCore.currentPitch = mc.player.rotationPitch;
        }
    }

    private static void aimFlight(BlockPos target, boolean silent) {
        double dx = target.getX() + 0.5D - mc.player.getPosX();
        double dy = target.getY() - mc.player.getPosY();
        double dz = target.getZ() + 0.5D - mc.player.getPosZ();
        float yaw = dx * dx + dz * dz < 0.0001D ? mc.player.rotationYaw
                : (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.max(-60.0D, Math.min(60.0D,
                -Math.toDegrees(Math.atan2(dy, Math.max(0.25D, Math.hypot(dx, dz))))));
        flightYaw = yaw;
        RotationCore.currentYaw = yaw;
        RotationCore.currentPitch = pitch;
        if (!silent) {
            mc.player.rotationYaw = yaw;
            mc.player.rotationPitch = pitch;
            mc.player.prevRotationYaw = yaw;
            mc.player.prevRotationPitch = pitch;
        }
    }

    private static void tickElytra(BlockPos next) {
        mc.gameSettings.keyBindForward.setPressed(true);
        mc.gameSettings.keyBindSneak.setPressed(false);
        mc.gameSettings.keyBindJump.setPressed(false);
        ItemStack chest = mc.player.getItemStackFromSlot(EquipmentSlotType.CHEST);
        if (chest.getItem() != Items.ELYTRA || !ElytraItem.isUsable(chest)) {
            ToGoLog.warn("ToGo needs a usable equipped elytra");
            stopRoute();
            return;
        }
        if (mc.player.isInWater() || mc.player.isInLava() || mc.player.abilities.isFlying
                || mc.player.isPotionActive(net.minecraft.potion.Effects.LEVITATION)) {
            ToGoLog.warn("ToGo cannot start elytra flight in the current state");
            stopRoute();
            return;
        }
        ElytraFly flight = elytraModule();
        if (!elytraLegit && (flight == null || !flight.isEnabled())) {
            ToGoLog.warn("ToGo ElytraFly helper was disabled");
            stopRoute();
            return;
        }
        if (!mc.player.isElytraFlying()) {
            pauseMovement();
            if (++takeoffTicks > 80) {
                ToGoLog.warn("ToGo stopped: elytra takeoff timed out");
                stopRoute();
                return;
            }
            if (mc.player.isOnGround()) {
                mc.player.jump();
            } else if (mc.player.getMotion().y < 0.0D && mc.getConnection() != null
                    && mc.player.tryToStartFallFlying()) {
                mc.getConnection().sendPacket(new CEntityActionPacket(mc.player,
                        CEntityActionPacket.Action.START_FALL_FLYING));
            }
            return;
        }
        takeoffTicks = 0;
        if (!elytraLegit) {
            flight.setToGoControl(flightYaw,
                    Math.hypot(next.getX() + 0.5D - mc.player.getPosX(), next.getZ() + 0.5D - mc.player.getPosZ()),
                    next.getY() - mc.player.getPosY());
            return;
        }
        if (++elytraBoostCooldown % 40 == 20 && route.getGoal().distanceSq(mc.player.getPosition()) > 900.0D) {
            useFirework();
        }
    }

    private static void useFirework() {
        if (mc.player == null || mc.getConnection() == null) {
            return;
        }
        int slot = InvManagerUtil.getSlotWithMaxItemCount(Items.FIREWORK_ROCKET);
        if (slot < 0 || slot > 8) {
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
