/*
 * Scaffold behaviour adapted from LiquidBounce (https://github.com/CCBlueX/LiquidBounce).
 * Copyright (c) 2015 - 2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 * Reference: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335, ModuleScaffold and its
 * Normal/Expand, block selection, movement and tower features. Native 1.16 integration.
 */
package com.mentalfrostbyte.jello.module.impl.movement;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventClick;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveFlying;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventSafeWalk;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.blockfly.ScaffoldBlockSelection;
import com.mentalfrostbyte.jello.module.impl.movement.blockfly.ScaffoldPlacementState;
import com.mentalfrostbyte.jello.module.settings.Setting;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.player.tracker.PacketOrderTracker;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.world.WorldHeightHelper;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.block.AbstractButtonBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ContainerBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.TrapDoorBlock;
import net.minecraft.client.gui.screen.inventory.InventoryScreen;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.BlockItemUseContext;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CAnimateHandPacket;
import net.minecraft.network.play.client.CClientStatusPacket;
import net.minecraft.network.play.client.CCloseWindowPacket;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.shapes.ISelectionContext;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HigherPriority;
import team.sdhq.eventBus.annotations.priority.LowerPriority;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** A single scaffold module: settings, lifecycle and events all belong to BlockFly. */
public class BlockFly extends Module {
    private static final float NO_ROTATION = Float.NaN;
    private final ModeSetting technique = new ModeSetting("Technique", "Block placement technique", 0, "Normal", "Expand");
    private final ModeSetting sameY = new ModeSetting("Same Y", "Retain the last grounded bridge height", 0,
            "Off", "On", "JumpKey", "Falling");
    private final ModeSetting rotationMode = new ModeSetting("Rotation Mode", "Stabilized keeps aim, Center aims at face centers, Nearest Rotation minimizes turning", 0,
            "Stabilized", "Center", "Nearest Rotation");
    private final NumberSetting<Float> delayMin = new NumberSetting<>("Delay Min", "Minimum ticks between placements", 0F, 0F, 40F, 1F);
    private final NumberSetting<Float> delayMax = new NumberSetting<>("Delay Max", "Maximum ticks between placements", 0F, 0F, 40F, 1F);
    private final NumberSetting<Float> expand = new NumberSetting<>("Expand Length", "Additional blocks to search ahead", 4F, 0F, 6F, 1F);
    private final NumberSetting<Float> rotationSpeed = new NumberSetting<>("Rotation Speed", "Maximum turn per tick in degrees", 180F, 1F, 180F, 1F);
    private final NumberSetting<Float> prediction = new NumberSetting<>("Prediction", "Horizontal movement prediction in ticks", 1F, 0F, 3F, 1F);
    private final NumberSetting<Float> minDist = new NumberSetting<>("Min Dist", "Minimum distance perpendicular to a horizontal hit face", 0F, 0F, 0.25F, 0.01F);
    private final BooleanSetting safeWalk = new BooleanSetting("Safe Walk", "Stop at unsupported edges", true);
    private final BooleanSetting correction = new BooleanSetting("Movement Correction", "Preserve movement direction while aiming silently", true);
    private final BooleanSetting eagle = new BooleanSetting("Eagle", "Sneak at unsupported edges", false);
    private final BooleanSetting down = new BooleanSetting("Down", "Build down while holding sneak in Normal", false);
    private final ModeSetting itemSpoof = new ModeSetting("ItemSpoof", "None, visible switch, continuous or placement-only silent selection", 2,
            "None", "Switch", "Spoof", "LiteSpoof");
    private final ModeSetting picking = new ModeSetting("Picking mode", "How blocks are moved into the hotbar", 0, "Basic", "FakeInv", "OpenInv");
    private final BooleanSetting intelligentPicker = new BooleanSetting("Intelligent Block Picker", "Prefer safe blocks, then larger stacks", true);
    private final NumberSetting<Float> minStack = new NumberSetting<>("Min Stack Count", "Prefer stacks above this count when available", 0F, 0F, 64F, 1F);
    private final BooleanSetting noSwing = new BooleanSetting("NoSwing", "Hide the local swing animation", true);
    private final BooleanSetting showBlockAmount = new BooleanSetting("Show Block Amount", "Show available building blocks", true);
    private final BooleanSetting noSprint = new BooleanSetting("No Sprint", "Disable sprint while bridging", false);
    private final NumberSetting<Float> timerSpeed = new NumberSetting<>("Timer", "Game speed while scaffolding", 1F, 0.01F, 10F, 0.01F);
    private final ModeSetting tower = new ModeSetting("Tower Mode", "Vertical building behaviour", 0, "None", "Motion", "Pulldown");
    private final BooleanSetting towerMoving = new BooleanSetting("Tower while moving", "Allow towering with horizontal input", false);
    private final NumberSetting<Float> towerMotion = new NumberSetting<>("Tower Motion", "Vertical speed for Motion tower", 0.42F, 0F, 1F, 0.01F);
    private final NumberSetting<Float> towerHeight = new NumberSetting<>("Tower Trigger Height", "Height above takeoff before the next Motion step", 0.78F, 0.76F, 1F, 0.01F);
    private final NumberSetting<Float> towerPull = new NumberSetting<>("Tower Pull Threshold", "Pull down below this vertical speed", 0.1F, 0F, 0.2F, 0.01F);
    private final ScaffoldPlacementState state = new ScaffoldPlacementState();
    private final Animation animation = new Animation(114, 114, Animation.Direction.BACKWARDS);

    private Object playerOwner, worldOwner, connectionOwner;
    private Target pending;
    private long preparedGeneration;
    private int preparedTick, lastTick = -1;
    private float yaw = NO_ROTATION, pitch;
    // Movement happens before motion PRE. All three movement events use this tick's same snapshot.
    private float movementYaw;
    private boolean correctingMovement;
    private double jumpOffY = Double.NaN;
    private boolean towerPulled;
    private boolean timerApplied;
    private float previousTimerSpeed, appliedTimerSpeed;
    private String activeSpoofMode;
    private boolean itemSpoofPrepared, sendingHeldItemChange;
    private int originalHotbarSlot = -1, pendingRestoreHotbarSlot = -1;
    public int lastSpoofedSlot = -1;
    public int serverSideHotbarSlot = -1;
    public int blockCount;

    public BlockFly() {
        super(ModuleCategory.MOVEMENT, "BlockFly", "Automatically builds beneath you using predicted scaffold placement");
        registerSetting(technique, sameY, rotationMode, delayMin, delayMax, expand, rotationSpeed, prediction, minDist,
                safeWalk, correction, eagle, down, itemSpoof, picking, intelligentPicker, minStack, noSwing,
                showBlockAmount, noSprint, timerSpeed, tower, towerMoving, towerMotion, towerHeight, towerPull);
        technique.addObserver(setting -> clearPending());
        rotationMode.addObserver(setting -> clearPending());
    }

    /** Read old profiles once; all newly saved settings are flat and have no Type/sub-options. */
    @Override
    public JsonObject initialize(JsonObject config) {
        JsonObject flat = config.deepCopy();
        Map<String, JsonObject> options = new LinkedHashMap<>();
        JsonElement legacy = flat.get("sub-options");
        if (legacy != null && legacy.isJsonObject()) {
            JsonObject groups = legacy.getAsJsonObject();
            // Later aliases win, while explicit top-level values always take precedence.
            for (String alias : new String[]{"Scaffold", "LiquidBounce", "BlockFly"}) {
                collectOptions(groups.get(alias), options);
            }
        }
        collectOptions(flat.get("options"), options);
        JsonArray merged = new JsonArray();
        options.values().forEach(merged::add);
        flat.add("options", merged);
        flat.remove("sub-options");
        JsonObject result = super.initialize(flat);
        // NumberSetting does not enforce its declared bounds when loading a profile.
        for (Setting<?> setting : settingMap.values()) {
            if (setting instanceof NumberSetting<?> number) {
                float value = number.getCurrentValue();
                number.setCurrentValue(Float.isFinite(value)
                        ? MathHelper.clamp(value, number.getMin(), number.getMax()) : number.getDefaultValue());
            }
        }
        return result;
    }

    private void collectOptions(JsonElement element, Map<String, JsonObject> options) {
        if (element == null || !element.isJsonArray()) return;
        for (JsonElement entry : element.getAsJsonArray()) {
            if (!entry.isJsonObject()) continue;
            JsonObject option = entry.getAsJsonObject();
            if (!option.has("name") || !option.get("name").isJsonPrimitive()) continue;
            String name = option.get("name").getAsString();
            if (settingMap.containsKey(name)) options.put(name, option.deepCopy());
        }
    }

    @Override
    public JsonObject buildUpModuleData(JsonObject object) {
        object.remove("sub-options");
        return super.buildUpModuleData(object);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetSession();
    }

    @Override
    public void onDisable() {
        if (!sameSession()) resetSession();
        clearPending();
        clearRotation();
        resetTimer();
        jumpOffY = Double.NaN;
        towerPulled = false;
        finishItemSpoofOnDisable();
        state.reset(mc.player == null ? 0D : mc.player.getPosY());
        lastTick = -1;
        animation.changeDirection(Animation.Direction.BACKWARDS);
        super.onDisable();
    }

    private Object connection() {
        return mc.getConnection() == null ? null : mc.getConnection().getNetworkManager();
    }

    private boolean sameSession() {
        return playerOwner == mc.player && worldOwner == mc.world && connectionOwner == connection();
    }

    private boolean sameTransport() {
        return playerOwner == mc.player && connectionOwner == connection();
    }

    private void resetSession() {
        if (sameTransport()) releaseItemSpoof();
        clearRotation();
        resetTimer();
        clearPending();
        playerOwner = mc.player;
        worldOwner = mc.world;
        connectionOwner = connection();
        lastTick = -1;
        jumpOffY = Double.NaN;
        towerPulled = false;
        state.reset(mc.player == null ? 0D : mc.player.getPosY());
        resetItemSpoofState();
        serverSideHotbarSlot = -1;
        if (mc.playerController != null) mc.playerController.setCurrentPlayerItem(-1);
    }

    @EventTarget
    public void onWorld(EventLoadWorld event) {
        // resetSession restores only a still-matching player/connection, then invalidates its caches.
        resetSession();
    }

    private boolean running() {
        return isEnabled() && mc.player != null && mc.world != null && mc.playerController != null
                && mc.getConnection() != null && !mc.player.isPassenger();
    }

    private boolean activeMovement() {
        if (!sameSession()) resetSession();
        if (!running() || mc.currentScreen != null || !hasBlocks()) {
            pause();
            return false;
        }
        return true;
    }

    @EventTarget
    @HigherPriority
    public void onUpdate(EventUpdate event) {
        if (!sameSession()) resetSession();
        if (!running()) {
            pause();
            return;
        }
        if (lastTick != mc.player.ticksExisted) {
            lastTick = mc.player.ticksExisted;
            state.tick(mc.player.getPosY(), mc.player.isOnGround());
        }
        blockCount = getValidItemCount();
        if (mc.currentScreen != null) {
            if (mc.currentScreen instanceof InventoryScreen && !"None".equals(itemSpoof.getCurrentValue())) refillHotbar();
            pause();
            return;
        }
        if (!hasBlocks()) {
            pause();
            return;
        }
        prepareItemSpoof();
        applyTimer();
        if (noSprint.getCurrentValue()) mc.player.setSprinting(false);
        if (Float.isFinite(yaw)) {
            PacketOrderTracker tracker = tracker();
            var submitted = tracker == null ? null : tracker.getSubmittedMovement();
            if (submitted != null && submitted.hasRotation()) {
                yaw = submitted.yaw();
                pitch = submitted.pitch();
                RotationCore.currentYaw = yaw;
                RotationCore.currentPitch = pitch;
            } else {
                clearRotation();
            }
        }
        movementYaw = Float.isFinite(yaw) ? yaw : 0F;
        correctingMovement = correction.getCurrentValue() && Float.isFinite(yaw);
    }

    private void pause() {
        clearPending();
        clearRotation();
        jumpOffY = Double.NaN;
        towerPulled = false;
        resetTimer();
        releaseItemSpoof();
    }

    private void clearPending() {
        pending = null;
        preparedGeneration = -1L;
        preparedTick = -1;
    }

    private void clearRotation() {
        clearPending();
        if (mc.player != null && playerOwner == mc.player && Float.isFinite(yaw)
                && RotationCore.currentYaw == yaw && RotationCore.currentPitch == pitch) {
            RotationCore.currentYaw = mc.player.rotationYaw;
            RotationCore.currentPitch = mc.player.rotationPitch;
        }
        yaw = NO_ROTATION;
        pitch = 0F;
        movementYaw = 0F;
        correctingMovement = false;
    }

    private boolean hasBlocks() {
        return canPlaceItem(Hand.MAIN_HAND) || canPlaceItem(Hand.OFF_HAND);
    }

    private Hand placementHand() {
        return canPlaceItem(Hand.MAIN_HAND) && ("None".equals(itemSpoof.getCurrentValue()) || getValidHotbarItemSlot() >= 0)
                ? Hand.MAIN_HAND : Hand.OFF_HAND;
    }

    @EventTarget
    @LowerPriority
    public void onMotion(EventMotion event) {
        if (!sameSession()) resetSession();
        if (!running() || mc.currentScreen != null || !hasBlocks()) {
            pause();
            return;
        }
        if (!event.isPre()) {
            placePending();
            return;
        }
        clearPending();
        PacketOrderTracker tracker = tracker();
        var submitted = tracker == null ? null : tracker.getSubmittedMovement();
        // A cancelled/overridden request must not become the next tick's rotation baseline.
        float startYaw = submitted != null && submitted.hasRotation() ? submitted.yaw() : event.getYaw();
        float startPitch = submitted != null && submitted.hasRotation() ? submitted.pitch() : event.getPitch();
        Vector3d origin = new Vector3d(event.getX(), event.getY(), event.getZ());
        boolean towering = isTowering();
        int placeY = goingDown() ? MathHelper.floor(origin.y) - 2
                : state.placementY(origin.y, mc.player.getMotion().y, towering ? "Off" : sameY.getCurrentValue(),
                mc.gameSettings.keyBindJump.isKeyDown());
        Target target = findTarget(origin, placeY, placementHand(), startYaw, startPitch);
        if (target == null) {
            // PRE starts at the camera every tick. Keep the accepted scaffold look between blocks
            // instead of submitting the camera and snapping back when the next target appears.
            if (Float.isFinite(yaw) && submitted != null && submitted.hasRotation()) {
                applyRotation(event, startYaw, startPitch);
            } else {
                clearRotation();
            }
            return;
        }
        float[] rotation = ScaffoldPlacementState.limitRotation(startYaw, startPitch, target.yaw, target.pitch,
                rotationSpeed.getCurrentValue(), mc.gameSettings.mouseSensitivity);
        applyRotation(event, rotation[0], rotation[1]);
        BlockRayTraceResult hit = placementHit(target, origin, yaw, pitch);
        if (state.ready() && hit != null && isPlacementUsable(target.hand, hit) && tracker != null) {
            pending = target;
            preparedGeneration = tracker.getMovementGeneration();
            preparedTick = mc.player.ticksExisted;
        }
    }

    private void applyRotation(EventMotion event, float aimYaw, float aimPitch) {
        yaw = aimYaw;
        pitch = aimPitch;
        event.setYaw(yaw);
        event.setPitch(pitch);
        RotationCore.currentYaw = yaw;
        RotationCore.currentPitch = pitch;
    }

    private void placePending() {
        Target target = pending;
        int targetTick = preparedTick;
        long targetGeneration = preparedGeneration;
        clearPending();
        if (target == null || targetTick != mc.player.ticksExisted || mc.currentScreen != null || !state.ready()) return;
        PacketOrderTracker tracker = tracker();
        if (tracker == null || !tracker.isIdle()) return;
        var submitted = tracker.getSubmittedMovement();
        // EventMotion alone is not proof of a submitted movement (Blink/cancellation/PLAY transitions).
        if (submitted == null || submitted.generation() <= targetGeneration
                || !submitted.hasPosition() || !submitted.hasRotation()) return;
        Vector3d serverPosition = new Vector3d(submitted.x(), submitted.y(), submitted.z());
        BlockRayTraceResult hit = placementHit(target, serverPosition, submitted.yaw(), submitted.pitch());
        if (hit == null || !hit.getPos().offset(hit.getFace()).equals(target.placed)
                || !replaceable(target.placed) || !usableSupport(target.support)
                || !isPlacementUsable(target.hand, hit)) return;
        if (placeBlockWithSpoof(target.hand, hit).isSuccessOrConsume()) {
            int min = Math.min(delayMin.getCurrentValue().intValue(), delayMax.getCurrentValue().intValue());
            int max = Math.max(delayMin.getCurrentValue().intValue(), delayMax.getCurrentValue().intValue());
            state.placed(ThreadLocalRandom.current().nextInt(min, max + 1));
        }
    }

    private Target findTarget(Vector3d origin, int placeY, Hand hand, float referenceYaw, float referencePitch) {
        Vector3d motion = mc.player.getMotion();
        double ticks = prediction.getCurrentValue();
        Vector3d predicted = origin.add(MathHelper.clamp(motion.x * ticks, -0.8D, 0.8D), 0D,
                MathHelper.clamp(motion.z * ticks, -0.8D, 0.8D));
        double[] direction = movementDirection();
        List<BlockPos> candidates = new ArrayList<>();
        BlockPos underfoot = new BlockPos(origin.x, placeY, origin.z);
        BlockPos base = new BlockPos(predicted.x, placeY, predicted.z);
        boolean expanding = "Expand".equals(technique.getCurrentValue());
        // Keep the immediate support target first, then walk every crossed cell in the real
        // movement direction. Camera yaw may be changed by silent scaffold rotations or strafing.
        candidates.add(underfoot);
        if (expanding) {
            double pathX = direction[0];
            double pathZ = direction[1];
            double pathLength = Math.hypot(pathX, pathZ);
            if (pathLength < 1.0E-8D) {
                pathX = motion.x;
                pathZ = motion.z;
                pathLength = Math.hypot(pathX, pathZ);
            }
            if (pathLength < 1.0E-8D) {
                double angle = Math.toRadians(mc.player.rotationYaw);
                pathX = -Math.sin(angle);
                pathZ = Math.cos(angle);
            }
            for (int[] cell : ScaffoldPlacementState.expandPath(origin.x, origin.z,
                    pathX, pathZ, expand.getCurrentValue().intValue())) {
                BlockPos pos = new BlockPos(cell[0], placeY, cell[1]);
                if (!candidates.contains(pos)) candidates.add(pos);
            }
            if (!candidates.contains(base)) candidates.add(base);
        } else if (!base.equals(underfoot)) {
            candidates.add(base);
        }
        List<BlockPos> nearby = new ArrayList<>();
        boolean movingTower = isTowering() && towerMoving.getCurrentValue() && pathLength(direction) > 1.0E-8D;
        for (BlockPos center : new BlockPos[]{base, underfoot}) {
            // Normal only searches for a connector when a required destination is still missing.
            // A supported player must not keep filling the surrounding ring like Expand.
            if (!expanding && !replaceable(center)) continue;
            for (int x = -1; x <= 1; ++x) {
                for (int z = -1; z <= 1; ++z) {
                    // Expand stays horizontal normally; moving Tower may need a one-layer lower
                    // connector to reach the next block while crossing a diagonal edge.
                    int lowestY = movingTower ? -1 : expanding || goingDown() ? 0 : -1;
                    for (int y = lowestY; y <= 0; ++y) {
                        BlockPos pos = center.add(x, y, z);
                        if (!expanding && (Math.abs(x) + Math.abs(y) + Math.abs(z) > (movingTower ? 2 : 1)
                                || !intersectsPlacementPath(pos, origin, predicted))) continue;
                        if (!nearby.contains(pos)) nearby.add(pos);
                    }
                }
            }
        }
        nearby.sort(Comparator.comparingDouble(pos -> ScaffoldPlacementState.positionScore(
                pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D,
                predicted.x, placeY, predicted.z, direction[0], direction[1])));
        for (BlockPos pos : nearby) if (!candidates.contains(pos)) candidates.add(pos);
        for (BlockPos pos : candidates) {
            if (!replaceable(pos)) continue;
            Target best = null;
            double bestCost = Double.POSITIVE_INFINITY;
            for (Direction face : Direction.values()) {
                BlockPos support = pos.offset(face.getOpposite());
                if (!usableSupport(support)) continue;
                Target found = aimAtFace(origin, support, face, pos, hand, referenceYaw, referencePitch);
                if (found == null) continue;
                double cost = rotationCost(found.yaw, found.pitch, referenceYaw, referencePitch);
                if (cost < bestCost) {
                    best = found;
                    bestCost = cost;
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private double pathLength(double[] direction) {
        return Math.hypot(direction[0], direction[1]);
    }

    private boolean intersectsPlacementPath(BlockPos pos, Vector3d origin, Vector3d predicted) {
        var bounds = mc.player.getBoundingBox();
        double halfX = (bounds.maxX - bounds.minX) * 0.5D;
        double halfZ = (bounds.maxZ - bounds.minZ) * 0.5D;
        double[] start = {origin.x, origin.z};
        double[] delta = {predicted.x - origin.x, predicted.z - origin.z};
        double[] min = {pos.getX() - halfX + 1.0E-7D, pos.getZ() - halfZ + 1.0E-7D};
        double[] max = {pos.getX() + 1D + halfX - 1.0E-7D, pos.getZ() + 1D + halfZ - 1.0E-7D};
        double enter = 0D, leave = 1D;
        // Intersect both axes over the same time interval. An enclosing rectangle alone would
        // accept off-path side blocks during diagonal prediction.
        for (int axis = 0; axis < 2; ++axis) {
            if (Math.abs(delta[axis]) < 1.0E-10D) {
                if (start[axis] <= min[axis] || start[axis] >= max[axis]) return false;
            } else {
                double first = (min[axis] - start[axis]) / delta[axis];
                double last = (max[axis] - start[axis]) / delta[axis];
                enter = Math.max(enter, Math.min(first, last));
                leave = Math.min(leave, Math.max(first, last));
                if (enter > leave) return false;
            }
        }
        return true;
    }

    private double rotationCost(float aimYaw, float aimPitch, float referenceYaw, float referencePitch) {
        return Math.pow(MathHelper.wrapDegrees(aimYaw - referenceYaw), 2D) + Math.pow(aimPitch - referencePitch, 2D);
    }

    private Target aimAtFace(Vector3d origin, BlockPos support, Direction face, BlockPos placed, Hand hand,
                             float referenceYaw, float referencePitch) {
        String mode = rotationMode.getCurrentValue();
        boolean stabilized = "Stabilized".equals(mode);
        if (stabilized) {
            BlockRayTraceResult retained = trace(support, face, origin, referenceYaw, referencePitch);
            if (retained != null && isPlacementUsable(hand, retained)) {
                return new Target(support, face, placed, hand, referenceYaw, referencePitch);
            }
        }
        double[] samples = "Center".equals(mode) ? new double[]{0.5D} : new double[]{0.5D, 0.2D, 0.8D};
        Target best = null;
        Target stable = null;
        double bestCost = Double.POSITIVE_INFINITY;
        double stableCost = Double.POSITIVE_INFINITY;
        for (double a : samples) {
            for (double b : samples) {
                double x = face.getAxis() == Direction.Axis.X ? 0.5D + face.getXOffset() * 0.5D : a;
                double y = face.getAxis() == Direction.Axis.Y ? 0.5D + face.getYOffset() * 0.5D : b;
                double z = face.getAxis() == Direction.Axis.Z ? 0.5D + face.getZOffset() * 0.5D
                        : face.getAxis() == Direction.Axis.X ? a : b;
                float[] rotation = lookingAt(origin, new Vector3d(support.getX() + x, support.getY() + y, support.getZ() + z));
                if (stabilized) {
                    // Moving along a bridge often only needs a pitch change, not a new horizontal look.
                    BlockRayTraceResult heldYaw = trace(support, face, origin, referenceYaw, rotation[1]);
                    double cost = Math.abs(rotation[1] - referencePitch);
                    if (heldYaw != null && isPlacementUsable(hand, heldYaw) && cost < stableCost) {
                        stable = new Target(support, face, placed, hand, referenceYaw, rotation[1]);
                        stableCost = cost;
                    }
                }
                BlockRayTraceResult hit = trace(support, face, origin, rotation[0], rotation[1]);
                if (hit == null || !isPlacementUsable(hand, hit)) continue;
                double cost = "Nearest Rotation".equals(mode)
                        ? rotationCost(rotation[0], rotation[1], referenceYaw, referencePitch)
                        : Math.pow(a - 0.5D, 2D) + Math.pow(b - 0.5D, 2D);
                if (cost < bestCost) {
                    best = new Target(support, face, placed, hand, rotation[0], rotation[1]);
                    bestCost = cost;
                }
            }
        }
        return stable != null ? stable : best;
    }

    private float[] lookingAt(Vector3d origin, Vector3d point) {
        Vector3d diff = point.subtract(origin.add(0D, mc.player.getEyeHeight(), 0D));
        return new float[]{(float) Math.toDegrees(Math.atan2(diff.z, diff.x)) - 90F,
                (float) -Math.toDegrees(Math.atan2(diff.y, Math.hypot(diff.x, diff.z)))};
    }

    private BlockRayTraceResult placementHit(Target target, Vector3d origin, float aimYaw, float aimPitch) {
        return trace(target.support, target.face, origin, aimYaw, aimPitch);
    }

    private BlockRayTraceResult trace(BlockPos support, Direction face, Vector3d origin, float aimYaw, float aimPitch) {
        Vector3d eye = origin.add(0D, mc.player.getEyeHeight(), 0D);
        BlockRayTraceResult hit = mc.world.rayTraceBlocks(new RayTraceContext(eye,
                eye.add(Vector3d.fromPitchYaw(aimPitch, aimYaw).scale(mc.playerController.getBlockReachDistance())),
                RayTraceContext.BlockMode.OUTLINE, RayTraceContext.FluidMode.NONE, mc.player));
        return hit != null && hit.getType() == RayTraceResult.Type.BLOCK && hit.getPos().equals(support)
                && hit.getFace() == face && validHitDistance(eye, hit) ? hit : null;
    }

    private boolean validHitDistance(Vector3d eye, BlockRayTraceResult hit) {
        Vector3d point = hit.getHitVec();
        double reach = mc.playerController.getBlockReachDistance();
        if (eye.squareDistanceTo(point) > reach * reach + 1.0E-7D) return false;
        Direction.Axis axis = hit.getFace().getAxis();
        return axis == Direction.Axis.Y || Math.abs(axis == Direction.Axis.X ? eye.x - point.x : eye.z - point.z) >= minDist.getCurrentValue();
    }

    private boolean replaceable(BlockPos pos) {
        return !WorldHeightHelper.isYOutOfBounds(pos.getY()) && mc.world.getWorldBorder().contains(pos)
                && mc.world.getBlockState(pos).getMaterial().isReplaceable();
    }

    private boolean usableSupport(BlockPos pos) {
        if (WorldHeightHelper.isYOutOfBounds(pos.getY()) || !mc.world.getWorldBorder().contains(pos)) return false;
        BlockState state = mc.world.getBlockState(pos);
        Block block = state.getBlock();
        return !state.getMaterial().isReplaceable() && !state.getShape(mc.world, pos).isEmpty()
                && !(block instanceof ContainerBlock) && !(block instanceof AbstractButtonBlock)
                && !(block instanceof DoorBlock) && !(block instanceof TrapDoorBlock)
                && !(block instanceof FenceGateBlock) && !(block instanceof LeverBlock) && !(block instanceof BedBlock)
                && block != Blocks.CRAFTING_TABLE && block != Blocks.ANVIL && block != Blocks.CHIPPED_ANVIL
                && block != Blocks.DAMAGED_ANVIL && block != Blocks.NOTE_BLOCK && block != Blocks.JUKEBOX
                && block != Blocks.ENCHANTING_TABLE && block != Blocks.SMITHING_TABLE && block != Blocks.CARTOGRAPHY_TABLE
                && block != Blocks.LOOM && block != Blocks.STONECUTTER && block != Blocks.GRINDSTONE
                && block != Blocks.COMPOSTER && block != Blocks.RESPAWN_ANCHOR && block != Blocks.TNT;
    }

    private double[] movementDirection() {
        float forward = (mc.gameSettings.keyBindForward.isKeyDown() ? 1F : 0F) - (mc.gameSettings.keyBindBack.isKeyDown() ? 1F : 0F);
        float strafe = (mc.gameSettings.keyBindLeft.isKeyDown() ? 1F : 0F) - (mc.gameSettings.keyBindRight.isKeyDown() ? 1F : 0F);
        if (forward == 0F && strafe == 0F) return new double[]{0D, 0D};
        double angle = MovementUtil.direction(mc.player.rotationYaw, forward, strafe);
        return new double[]{-Math.sin(angle), Math.cos(angle)};
    }

    private boolean goingDown() {
        return down.getCurrentValue() && "Normal".equals(technique.getCurrentValue())
                && mc.gameSettings.keyBindSneak.isKeyDown() && !isTowering();
    }

    private boolean globalCorrection() {
        Module global = Client.getInstance().moduleManager == null ? null
                : Client.getInstance().moduleManager.getModuleByClass(CorrectMovement.class);
        return global != null && global.isEnabled();
    }

    @EventTarget
    @HigherPriority
    public void onInput(EventMoveInput event) {
        if (!activeMovement()) return;
        if (goingDown()) {
            if (!replaceable(mc.player.getPosition().down(2))) event.sneaking = false;
        } else if (eagle.getCurrentValue() && mc.player.isOnGround()) {
            double[] direction = movementDirection();
            Vector3d motion = mc.player.getMotion();
            event.sneaking |= mc.world.getCollisionShapes(mc.player, mc.player.getBoundingBox().offset(
                    motion.x + direction[0] * 0.2D, -0.5D, motion.z + direction[1] * 0.2D)).findAny().isEmpty();
        }
        if (correctingMovement && !globalCorrection()) MovementUtil.silentStrafe(event, movementYaw);
    }

    @EventTarget
    @LowerPriority
    public void onFlying(EventMoveFlying event) {
        if (activeMovement() && correctingMovement && !globalCorrection()) event.yaw = movementYaw;
    }

    @EventTarget
    @LowerPriority
    public void onJump(EventJump event) {
        if (!activeMovement()) return;
        if (correctingMovement && !globalCorrection()) event.yaw = movementYaw;
        if (isTowering() && !event.cancelled && event.vector.y > 0D) {
            jumpOffY = mc.player.getPosY();
            towerPulled = false;
        }
    }

    @EventTarget
    @LowerPriority
    public void onSafeWalk(EventSafeWalk event) {
        if (!activeMovement()) return;
        if (goingDown() && !replaceable(mc.player.getPosition().down(2))) event.setSafe(false);
        else if (safeWalk.getCurrentValue() && mc.player.isOnGround()) event.setSafe(true);
    }

    @EventTarget
    public void onMove(EventMove event) {
        if (!activeMovement()) return;
        if (noSprint.getCurrentValue()) mc.player.setSprinting(false);
        performTower(event);
    }

    private boolean isTowering() {
        double[] direction = movementDirection();
        return !"None".equals(tower.getCurrentValue()) && mc.gameSettings.keyBindJump.isKeyDown()
                && (towerMoving.getCurrentValue() || direction[0] == 0D && direction[1] == 0D);
    }

    private boolean hasTowerSupport(double offsetX, double offsetZ, double maxDrop) {
        var bounds = mc.player.getBoundingBox().offset(offsetX, 0D, offsetZ);
        double insetX = Math.min(0.05D, (bounds.maxX - bounds.minX) * 0.1D);
        double insetZ = Math.min(0.05D, (bounds.maxZ - bounds.minZ) * 0.1D);
        var probe = new net.minecraft.util.math.AxisAlignedBB(
                bounds.minX + insetX, bounds.minY - maxDrop, bounds.minZ + insetZ,
                bounds.maxX - insetX, bounds.minY + 1.0E-4D, bounds.maxZ - insetZ);
        return mc.world.getCollisionShapes(mc.player, probe).findAny().isPresent();
    }

    private void performTower(EventMove event) {
        if (!isTowering()) {
            jumpOffY = Double.NaN;
            towerPulled = false;
            return;
        }
        if (mc.player.isOnGround() && event.getY() > 0D) {
            jumpOffY = mc.player.getPosY();
            towerPulled = false;
        }
        // Check only the player's foot footprint at the horizontal destination. The old full-height
        // box also treated nearby walls as support, and could authorize a tower step over a gap.
        double supportRange = Math.max(1D, towerHeight.getCurrentValue() + 0.2D);
        if (!hasTowerSupport(event.getX(), event.getZ(), supportRange) || Double.isNaN(jumpOffY)) return;
        if ("Motion".equals(tower.getCurrentValue()) && mc.player.getPosY() > jumpOffY + towerHeight.getCurrentValue()) {
            double nextY = Math.ceil(mc.player.getPosY() - 1.0E-7D);
            if (nextY <= mc.player.getPosY() + 1.0E-7D) nextY += 1D;
            mc.player.setPosition(mc.player.getPosX(), nextY, mc.player.getPosZ());
            event.setY(towerMotion.getCurrentValue());
            jumpOffY = nextY;
        } else if ("Pulldown".equals(tower.getCurrentValue()) && !towerPulled && !mc.player.isOnGround()
                && event.getY() < towerPull.getCurrentValue()) {
            event.setY(-1D);
            towerPulled = true;
        }
        mc.player.setMotion(mc.player.getMotion().x, event.getY(), mc.player.getMotion().z);
    }

    private void applyTimer() {
        float desired = timerSpeed.getCurrentValue();
        if (desired == 1F) {
            resetTimer();
        } else if (mc.timer != null) {
            if (!timerApplied) previousTimerSpeed = mc.timer.timerSpeed;
            mc.timer.timerSpeed = appliedTimerSpeed = desired;
            timerApplied = true;
        }
    }

    private void resetTimer() {
        if (timerApplied && mc.timer != null && Float.compare(mc.timer.timerSpeed, appliedTimerSpeed) == 0) {
            mc.timer.timerSpeed = previousTimerSpeed;
        }
        timerApplied = false;
    }

    /** Used by AutoSprint to respect this module's sprint control. */
    @Override
    public boolean isEnabled2() {
        return isEnabled() && noSprint.getCurrentValue();
    }

    @EventTarget
    public void onClick(EventClick event) {
        if (running() && mc.currentScreen == null && hasBlocks() && event.getButton() == EventClick.Button.RIGHT) event.cancelled = true;
    }

    private PacketOrderTracker tracker() {
        return Client.getInstance().packetOrderTracker;
    }

    public void resetItemSpoofState() {
        activeSpoofMode = null;
        itemSpoofPrepared = sendingHeldItemChange = false;
        lastSpoofedSlot = pendingRestoreHotbarSlot = -1;
        originalHotbarSlot = serverSideHotbarSlot = mc.player == null ? -1 : mc.player.inventory.currentItem;
    }

    /** Submit one cancellable event, then commit the slot caches only if it was accepted. */
    public boolean sendHeldItemChange(int slot) {
        if (slot < 0 || slot > 8 || mc.player == null || mc.getConnection() == null) return false;
        if (serverSideHotbarSlot == slot) {
            syncControllerSlot(slot);
            return true;
        }
        boolean wasSending = sendingHeldItemChange;
        sendingHeldItemChange = true;
        try {
            CHeldItemChangePacket packet = new CHeldItemChangePacket(slot);
            EventSendPacket event = new EventSendPacket(packet);
            // onDisable runs after this module's event listener has been removed.
            EventBus.call(event);
            if (event.cancelled) return false;
            mc.getConnection().getNetworkManager().sendNoEventPacket(packet);
            serverSideHotbarSlot = slot;
            syncControllerSlot(slot);
            return true;
        } finally {
            sendingHeldItemChange = wasSending;
        }
    }

    private void syncControllerSlot(int slot) {
        if (mc.playerController != null && slot >= 0 && slot <= 8) mc.playerController.setCurrentPlayerItem(slot);
    }

    public void prepareItemSpoof() {
        if (mc.player == null || mc.playerController == null || mc.getConnection() == null) return;
        String mode = itemSpoof.getCurrentValue();
        if (activeSpoofMode != null && !activeSpoofMode.equals(mode)) releaseItemSpoof();
        if (pendingRestoreHotbarSlot >= 0 && !"Spoof".equals(activeSpoofMode)) {
            if (!sendHeldItemChange(pendingRestoreHotbarSlot)) return;
            pendingRestoreHotbarSlot = lastSpoofedSlot = -1;
        }
        if (activeSpoofMode == null) originalHotbarSlot = mc.player.inventory.currentItem;
        activeSpoofMode = mode;
        itemSpoofPrepared = true;
        if ("None".equals(mode)) return;
        refillHotbar();
        if ("LiteSpoof".equals(mode)) return;
        int slot = getValidHotbarItemSlot();
        if (slot < 0 || !sendHeldItemChange(slot)) return;
        if ("Switch".equals(mode)) {
            mc.player.inventory.currentItem = slot;
        } else if (slot != mc.player.inventory.currentItem) {
            lastSpoofedSlot = slot;
            pendingRestoreHotbarSlot = mc.player.inventory.currentItem;
        } else {
            lastSpoofedSlot = pendingRestoreHotbarSlot = -1;
        }
    }

    public void releaseItemSpoof() {
        itemSpoofPrepared = false;
        if (mc.player == null) {
            activeSpoofMode = null;
            lastSpoofedSlot = pendingRestoreHotbarSlot = -1;
            return;
        }
        int restore = "Switch".equals(activeSpoofMode) ? originalHotbarSlot : pendingRestoreHotbarSlot;
        if (lastSpoofedSlot >= 0 && !"Switch".equals(activeSpoofMode)) restore = mc.player.inventory.currentItem;
        activeSpoofMode = null;
        if (restore >= 0 && restore <= 8) {
            mc.player.inventory.currentItem = restore;
            if (!sendHeldItemChange(restore)) {
                pendingRestoreHotbarSlot = restore;
                return;
            }
        }
        pendingRestoreHotbarSlot = lastSpoofedSlot = -1;
    }

    public void finishItemSpoofOnDisable() {
        releaseItemSpoof();
        activeSpoofMode = null;
        itemSpoofPrepared = false;
        if (mc.player != null && mc.getConnection() != null && pendingRestoreHotbarSlot >= 0) {
            // Another listener rejected the restore. Keep it retryable, and make vanilla resync on its next tick.
            if (mc.playerController != null) mc.playerController.setCurrentPlayerItem(-1);
            return;
        }
        originalHotbarSlot = pendingRestoreHotbarSlot = lastSpoofedSlot = -1;
    }

    @EventTarget
    @LowerPriority
    public void onSendPacket(EventSendPacket event) {
        if (!isEnabled() || mc.player == null || event.cancelled || sendingHeldItemChange
                || !(event.packet instanceof CHeldItemChangePacket packet)) return;
        int slot = packet.getSlotId();
        if (slot < 0 || slot > 8) return;
        if (lastSpoofedSlot >= 0) {
            pendingRestoreHotbarSlot = slot;
            syncControllerSlot(serverSideHotbarSlot);
            event.cancelled = true;
        } else if (slot == serverSideHotbarSlot) {
            event.cancelled = true;
        } else {
            // Later listeners may still cancel this external packet. Do not cache a speculative slot.
            serverSideHotbarSlot = -1;
        }
    }

    public boolean isPlacementUsable(Hand hand, BlockRayTraceResult hit) {
        if (mc.player == null || mc.world == null || mc.playerController == null || hit == null) return false;
        ItemStack stack = placementStack(hand);
        if (!ScaffoldBlockSelection.isValid(stack) || mc.player.getCooldownTracker().hasCooldown(stack.getItem())) return false;
        BlockItem item = (BlockItem) stack.getItem();
        BlockItemUseContext context = item.getBlockItemUseContext(new BlockItemUseContext(mc.player, hand, stack, hit));
        if (context == null || !context.canPlace() || !context.getPos().equals(hit.getPos().offset(hit.getFace()))
                || !mc.world.getWorldBorder().contains(context.getPos()) || WorldHeightHelper.isYOutOfBounds(context.getPos().getY())) return false;
        BlockState blockState = item.getBlock().getStateForPlacement(context);
        return blockState != null && blockState.isValidPosition(mc.world, context.getPos())
                && mc.world.placedBlockCollides(blockState, context.getPos(), ISelectionContext.forEntity(mc.player));
    }

    private ItemStack placementStack(Hand hand) {
        if (hand == Hand.MAIN_HAND && !"None".equals(itemSpoof.getCurrentValue())) {
            int slot = getValidHotbarItemSlot();
            return slot < 0 ? ItemStack.EMPTY : mc.player.inventory.getStackInSlot(slot);
        }
        return mc.player.getHeldItem(hand);
    }

    /** Shared with ToGo; disabled callers always restore their temporary server selection. */
    public ActionResultType placeBlockWithSpoof(Hand hand, BlockRayTraceResult hit) {
        if (mc.player == null || mc.world == null || mc.playerController == null || mc.getConnection() == null || hit == null) return ActionResultType.FAIL;
        int entrySlot = mc.player.inventory.currentItem;
        if (!itemSpoofPrepared || !itemSpoof.getCurrentValue().equals(activeSpoofMode)) prepareItemSpoof();
        if (!isPlacementUsable(hand, hit)) {
            if (!isEnabled()) releaseItemSpoof();
            return ActionResultType.FAIL;
        }
        String mode = itemSpoof.getCurrentValue();
        int localSlot = !isEnabled() ? entrySlot : mc.player.inventory.currentItem;
        if (hand == Hand.MAIN_HAND && "None".equals(mode) && !sendHeldItemChange(localSlot)) return ActionResultType.FAIL;
        if (hand == Hand.MAIN_HAND && !"None".equals(mode)) {
            int slot = getValidHotbarItemSlot();
            if (slot < 0 || !sendHeldItemChange(slot)) return ActionResultType.FAIL;
            mc.player.inventory.currentItem = slot;
        }
        try {
            ActionResultType result = mc.playerController.func_217292_a(mc.player, mc.world, hand, hit);
            if (result.isSuccessOrConsume()) {
                if (noSwing.getCurrentValue()) mc.getConnection().sendPacket(new CAnimateHandPacket(hand));
                else mc.player.swingArm(hand);
            }
            return result;
        } finally {
            if (!"Switch".equals(mode) || !isEnabled()) mc.player.inventory.currentItem = localSlot;
            if ("LiteSpoof".equals(mode) || !isEnabled()) {
                pendingRestoreHotbarSlot = localSlot;
                if (sendHeldItemChange(localSlot)) pendingRestoreHotbarSlot = lastSpoofedSlot = -1;
            } else if ("Spoof".equals(mode) && serverSideHotbarSlot != mc.player.inventory.currentItem) {
                lastSpoofedSlot = serverSideHotbarSlot;
                pendingRestoreHotbarSlot = mc.player.inventory.currentItem;
            }
        }
    }

    public int getValidItemCount() {
        if (mc.player == null) return 0;
        int count = 0;
        for (int slot = 0; slot < 36; ++slot) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (ScaffoldBlockSelection.isValid(stack)) count += stack.getCount();
        }
        ItemStack offhand = mc.player.getHeldItemOffhand();
        if (ScaffoldBlockSelection.isValid(offhand)) count += offhand.getCount();
        return count;
    }

    /** Refill only the player's own inventory, never a chest, crafting output or armor slot. */
    public void refillHotbar() {
        if (mc.player == null || mc.playerController == null || mc.getConnection() == null
                || mc.player.openContainer != mc.player.container) return;
        if ("OpenInv".equals(picking.getCurrentValue()) && !(mc.currentScreen instanceof InventoryScreen)) return;
        if (mc.currentScreen != null && !(mc.currentScreen instanceof InventoryScreen)) return;
        int hotbar = getValidHotbarItemSlot();
        if (hotbar >= 0 && !intelligentPicker.getCurrentValue()) return;
        int source = getBiggestSlot();
        if (source < 9 || source >= 36) return;
        int destination = hotbar;
        if (destination < 0) {
            destination = 7;
            for (int slot = 0; slot < 9; ++slot) {
                if (mc.player.inventory.getStackInSlot(slot).isEmpty()) {
                    destination = slot;
                    break;
                }
            }
        }
        ItemStack stack = mc.player.container.getSlot(source).getStack();
        ItemStack existing = mc.player.inventory.getStackInSlot(destination);
        if (ScaffoldBlockSelection.isValid(existing) && compareStacks(stack, existing) <= 0) return;
        boolean fake = "FakeInv".equals(picking.getCurrentValue()) && !(mc.currentScreen instanceof InventoryScreen)
                && JelloPortal.getVersion().olderThanOrEqualTo(ProtocolVersion.v1_11_1);
        if (fake) mc.getConnection().sendPacket(new CClientStatusPacket(CClientStatusPacket.State.OPEN_INVENTORY));
        try {
            windowClick(source, destination);
        } finally {
            if (fake) mc.getConnection().sendPacket(new CCloseWindowPacket(mc.player.container.windowId));
        }
    }

    private int compareStacks(ItemStack candidate, ItemStack current) {
        int threshold = minStack.getCurrentValue().intValue();
        int aboveThreshold = Boolean.compare(candidate.getCount() > threshold, current.getCount() > threshold);
        return aboveThreshold != 0 ? aboveThreshold : ScaffoldBlockSelection.compare(candidate, current);
    }

    public int getBiggestSlot() {
        if (mc.player == null || mc.player.container == null) return -1;
        int best = -1;
        ItemStack bestStack = ItemStack.EMPTY;
        for (int slot = 9; slot < 45; ++slot) {
            ItemStack stack = mc.player.container.getSlot(slot).getStack();
            if (ScaffoldBlockSelection.isValid(stack) && (best < 0 || compareStacks(stack, bestStack) > 0)) {
                best = slot;
                bestStack = stack;
            }
        }
        return best;
    }

    public int getValidHotbarItemSlot() {
        if (mc.player == null) return -1;
        int best = -1;
        ItemStack bestStack = ItemStack.EMPTY;
        for (int slot = 0; slot < 9; ++slot) {
            ItemStack stack = mc.player.inventory.getStackInSlot(slot);
            if (!ScaffoldBlockSelection.isValid(stack)) continue;
            if (!intelligentPicker.getCurrentValue()) return slot;
            if (best < 0 || compareStacks(stack, bestStack) > 0) {
                best = slot;
                bestStack = stack;
            }
        }
        return best;
    }

    public boolean canPlaceItem(Hand hand) {
        if (mc.player == null) return false;
        if (hand == Hand.OFF_HAND || "None".equals(itemSpoof.getCurrentValue())) return ScaffoldBlockSelection.isValid(mc.player.getHeldItem(hand));
        for (int slot = 0; slot < 36; ++slot) {
            if (ScaffoldBlockSelection.isValid(mc.player.inventory.getStackInSlot(slot))) return true;
        }
        return false;
    }

    public boolean hasPlaceableItem() {
        return getValidHotbarItemSlot() >= 0;
    }

    public void windowClick(int slot, int hotbarSlot) {
        if (mc.player != null && mc.playerController != null && mc.player.openContainer == mc.player.container
                && slot >= 9 && slot < 36 && hotbarSlot >= 0 && hotbarSlot < 9) {
            mc.playerController.windowClick(mc.player.container.windowId, slot, hotbarSlot, ClickType.SWAP, mc.player);
        }
    }

    @EventTarget
    public void onRender(EventRender2DOffset event) {
        if (!isEnabled() || !showBlockAmount.getCurrentValue() || mc.player == null) return;
        animation.changeDirection(Animation.Direction.FORWARDS);
        float alpha = animation.calcPercent();
        if (alpha == 0F) return;
        int x = mc.getMainWindow().getWidth() / 2;
        int y = mc.getMainWindow().getHeight() / 2 + 15 - (int) (10F * alpha);
        if (Client.getInstance().clientMode != ClientMode.JELLO) {
            GL11.glAlphaFunc(518, 0.1F);
            RenderUtil.drawString(Resources.medium17, x + 10F, y + 4F, blockCount + " Blocks",
                    RenderUtil.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), (0.5F + 0.5F * alpha) * 0.8F));
            GL11.glAlphaFunc(519, 0F);
        } else {
            y = mc.getMainWindow().getHeight() - 138 - (int) (25F * alpha);
            int numberWidth = ResourceRegistry.JelloLightFont18.getWidth(String.valueOf(blockCount)) + 3;
            int width = numberWidth + ResourceRegistry.JelloLightFont14.getWidth("Blocks") + 20;
            RenderUtil.method11465(x - width / 2, y, width, 32, RenderUtil.applyAlpha(-15461356, 0.8F * alpha));
            RenderUtil.drawString(ResourceRegistry.JelloLightFont18, x - width / 2F + 10F, y + 4F,
                    String.valueOf(blockCount), RenderUtil.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), alpha));
            RenderUtil.drawString(ResourceRegistry.JelloLightFont14, x - width / 2F + 10F + numberWidth, y + 8F,
                    "Blocks", RenderUtil.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.6F * alpha));
        }
    }

    private record Target(BlockPos support, Direction face, BlockPos placed, Hand hand, float yaw, float pitch) { }
}
