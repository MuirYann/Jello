package com.mentalfrostbyte.jello.module.impl.movement.risefly;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.action.EventClick;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventBlockCollision;
import com.mentalfrostbyte.jello.event.impl.game.world.EventPushBlock;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveFlying;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.impl.movement.Fly;
import com.mentalfrostbyte.jello.module.impl.movement.Speed;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.*;
import net.minecraft.network.play.server.SConfirmTransactionPacket;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.network.play.server.SPlayerPositionLookPacket;
import net.minecraft.potion.Effects;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.shapes.VoxelShapes;
import net.minecraft.util.math.vector.Vector3d;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** No EventTarget methods here: Fly owns every event method and lifecycle transition. */
public final class RiseFlightEngine {
    private static final int QUEUE_LIMIT = 256;
    private static final int DRAGON_ID = -694695;
    private final Fly owner;
    private final FlightScopedQueue<IPacket<?>> outgoing = new FlightScopedQueue<>(QUEUE_LIMIT);
    private final FlightScopedQueue<Received> incoming = new FlightScopedQueue<>(QUEUE_LIMIT);
    private record Received(IPacket<?> packet, NetworkManager connection, ClientWorld world, ClientPlayerEntity player) { }
    private final FlightScopedQueue<IPacket<?>> heldIncoming = new FlightScopedQueue<>(QUEUE_LIMIT);
    private final AtomicBoolean receiveScheduled = new AtomicBoolean();
    private volatile NetworkManager transport;
    private volatile ClientWorld world;
    private volatile ClientPlayerEntity player;
    private volatile RiseFlightMode mode = RiseFlightMode.VANILLA;
    private volatile boolean live;
    private boolean draining, replaying, frozen, shouldFly, teleported, started, clipped, notUnder, ignoreTeleport;
    private volatile boolean blinking, pendingVelocity;
    private volatile boolean boosting;
    private boolean damaged, restoreMotion, flying, disableOnLand, placedFireball, waitingVelocity, velocityReceived, actionSinceMovement;
    private volatile int stage;
    private int tick, airTicks, groundTicks, velocityTicks = 1000, damageJumps, flightTicks, speedTicks, desyncTicks, timerTicks, boostTicks;
    private int originalSlot = -1, spoofedSlot = -1;
    private double startX, startY, startZ, floorY, currentSpeed;
    private Vector3d savedMotion, lastTeleport;
    private float previousTimer = 1, appliedTimer = 1;
    private boolean timerOwned, smoothOwned, previousSmooth;
    private EnderDragonEntity dragon;

    public RiseFlightEngine(Fly owner) { this.owner = owner; }
    private Minecraft mc() { return Module.mc; }
    private NetworkManager connection() { return mc().getConnection() == null ? null : mc().getConnection().getNetworkManager(); }
    private boolean sameSession() { return player == mc().player && world == mc().world && transport == connection(); }
    private boolean usable() { return live && sameSession() && player != null && world != null && transport != null; }
    private boolean ready() {
        if (!live) return false;
        if (!sameSession()) { clear(false); bind(); begin(); }
        return usable() && !player.isPassenger();
    }
    private void bind() {
        player = mc().player; world = mc().world; transport = connection();
        outgoing.scope(transport, world); incoming.scope(transport, world); heldIncoming.scope(transport, world);
    }
    public synchronized void select(RiseFlightMode selection) {
        if (mode == selection) return;
        if (live) clear(sameSession());
        mode = selection;
        if (live) { bind(); begin(); }
    }
    public synchronized void enable() {
        if (live) return;
        mode = owner.selected(); live = true; bind(); begin();
    }
    private void begin() {
        tick = airTicks = groundTicks = stage = damageJumps = flightTicks = speedTicks = desyncTicks = timerTicks = boostTicks = 0;
        velocityTicks = 1000;
        frozen = shouldFly = teleported = started = clipped = notUnder = ignoreTeleport = blinking = pendingVelocity = false;
        boosting = damaged = restoreMotion = flying = disableOnLand = placedFireball = waitingVelocity = velocityReceived = actionSinceMovement = false;
        savedMotion = lastTeleport = null; currentSpeed = 0; originalSlot = spoofedSlot = -1;
        if (!usable()) return;
        startX = player.getPosX(); startY = player.getPosY(); startZ = player.getPosZ(); floorY = Math.floor(startY);
        if (owner.getBooleanValueFromSettingName("Fake Damage") && player.ticksExisted > 1) player.handleStatusUpdate((byte) 2);
        switch (behavior()) {
            case FUNCRAFT, SKY_CAVE -> stage = player.isOnGround() ? 0 : -1;
            case WATCHDOG_PREDICTION -> { if (player.isOnGround()) player.jump(); }
            case SLIME_NCP -> {
                Module speed = Client.getInstance().moduleManager.getModuleByClass(Speed.class);
                if (speed != null && speed.isEnabled()) speed.setState(false);
            }
            case MINIBLOX -> { clipNearest(.51); timer(.2F); }
            case ZONE_CRAFT -> { if (!player.isOnGround()) owner.setState(false); }
            case CUBE_CRAFT, DAMAGE_DEPRECATED, VERUS_DAMAGE_NEW -> { flying = true; damage(); }
            case VULCAN_DAMAGE -> { if (b("Self Damage (May Flag More) if not fly will wait for fall damage")) damage(); }
            case WATCHDOG -> {
                if (find(Items.FIRE_CHARGE) < 0) { owner.setState(false); break; }
                originalSlot = player.inventory.currentItem;
                player.setMotion(player.getMotion().mul(-1, 1, -1));
                Module scaffold = Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
                if (scaffold != null && scaffold.isEnabled()) scaffold.setState(false);
            }
            default -> { }
        }
    }
    public synchronized void disable() {
        if (!live) return;
        clear(sameSession()); live = false;
        transport = null; world = null; player = null;
    }
    public boolean consumeBoundToggle() {
        if (!usable() || behavior() != RiseFlightMode.VULCAN_DEPRECATED || started || mc().getMainWindow() == null
                || Client.getInstance().moduleManager.getKeyManager() == null) return false;
        int key = Client.getInstance().moduleManager.getKeyManager().method13729(owner);
        if (key < 0 || !net.minecraft.client.util.InputMappings.isKeyDown(mc().getMainWindow().getHandle(), key)) return false;
        player.jump(); started = true; return true;
    }
    public synchronized void worldChanged() {
        // EventLoadWorld may run before mc.world is replaced. Invalidate, never replay old-world data.
        clear(false); transport = null; world = null; player = null;
        if (live && behavior() == RiseFlightMode.GRIM_2) owner.setState(false);
    }
    private synchronized void clear(boolean release) {
        if (release && player != null && transport != null) {
            drainIncoming(true); flushOutgoing(); replayHeld();
            switch (behavior()) {
                case MATRIX_DAMAGE -> {
                    if (b("Packet")) { send(posLook(player.getPosY(), false), true); send(pos(player.getPosY(), false), true); send(posLook(player.getPosY(), false), true); }
                }
                case SLIME_NCP -> { if (savedMotion != null) player.setMotion(savedMotion.mul(.91F, 1, .91F)); }
                case MINIBLOX -> { stop(); clipNearest(.51); }
                case WATCHDOG -> { if (player.isOnGround()) stop(); }
                case VANILLA, MATRIX_HIGH_JUMP, VULCAN_2, LATEST_NCP, VERUS, MMC, BUFFER_ABUSE, ZONE_CRAFT,
                     VERUS_DAMAGE_NEW, DAMAGE_DEPRECATED, MMC_FIREBALL, VULCAN_DAMAGE -> stop();
                case WATCHDOG_2 -> { if (velocityTicks < 4 && !player.isOnGround()) stop(); }
                default -> { }
            }
            restoreSlot();
        }
        outgoing.scope(null, null); incoming.scope(null, null); heldIncoming.scope(null, null);
        outgoing.clear(); incoming.clear(); heldIncoming.clear();
        removeDragon(); resetTimer();
        if (smoothOwned && mc().gameSettings != null && mc().gameSettings.smoothCamera) mc().gameSettings.smoothCamera = previousSmooth;
        smoothOwned = false; frozen = blinking = pendingVelocity = false; savedMotion = null;
        originalSlot = spoofedSlot = -1;
    }
    private RiseFlightMode behavior() { return mode.behavior(); }
    private double n(String name) { return owner.getNumberValueBySettingName(mode.label + " " + name); }
    private boolean b(String name) { return owner.getBooleanValueFromSettingName(mode.label + " " + name); }
    private String choice(String name) { return owner.getStringSettingValueByName(mode.label + " " + name); }
    private boolean jump() { return mc().gameSettings.keyBindJump.isKeyDown(); }
    private boolean sneak() { return mc().gameSettings.keyBindSneak.isKeyDown(); }
    private void y(double value) { player.setMotion(player.getMotion().x, value, player.getMotion().z); }
    private void stop() { player.setMotion(0, player.getMotion().y, 0); }
    private void zero() { player.setMotion(0, 0, 0); }
    private double speed() { return Math.hypot(player.getMotion().x, player.getMotion().z); }
    private double vertical(double speed, double bias) { return bias + (jump() ? speed : 0) - (sneak() ? speed : 0); }
    private double direction() {
        float forward = player.movementInput.moveForward, strafe = player.movementInput.moveStrafe;
        float yaw = player.rotationYaw;
        if (forward < 0) yaw += 180;
        if (strafe != 0) yaw += (strafe > 0 ? -90 : 90) * (forward == 0 ? 1 : .5F) * (forward < 0 ? -1 : 1);
        return Math.toRadians(yaw);
    }
    private boolean moving() { return player.movementInput.moveForward != 0 || player.movementInput.moveStrafe != 0; }
    private void strafe(double speed) {
        if (!moving()) return;
        double direction = direction(); player.setMotion(-Math.sin(direction) * speed, player.getMotion().y, Math.cos(direction) * speed);
    }
    private void addHorizontal(double amount) {
        if (!moving()) return;
        double direction = direction();
        player.setMotion(player.getMotion().x - Math.sin(direction) * amount, player.getMotion().y, player.getMotion().z + Math.cos(direction) * amount);
    }
    private void diagonal(boolean use) {
        int pressed = 0;
        for (net.minecraft.client.settings.KeyBinding key : new net.minecraft.client.settings.KeyBinding[]{mc().gameSettings.keyBindForward,
                mc().gameSettings.keyBindRight, mc().gameSettings.keyBindBack, mc().gameSettings.keyBindLeft}) if (key.isKeyDown()) pressed++;
        if (use ? pressed == 1 : pressed != 1) addHorizontal((player.isOnGround() ? .0026000750109401644 : 5.199896488849598E-4) * (use ? 1 : -1));
    }
    private double allowed() {
        boolean modifiers = true;
        double base = .221;
        if (player.isInWater() || player.isInLava()) {
            base = .11500000208616258;
            int depth = Math.min(3, net.minecraft.enchantment.EnchantmentHelper.getDepthStriderModifier(player));
            modifiers = depth > 0;
            if (depth > 0) base *= new double[]{1, 1.4304347400741908, 1.7347825295420372, 1.9217391028296074}[depth];
        } else if (player.isSneaking()) { base = .0663000026345253; modifiers = false; }
        else if (world.getBlockState(new BlockPos(player.getPositionVec())).getBlock() == net.minecraft.block.Blocks.COBWEB) { base = .105; modifiers = false; }
        if (modifiers) {
            if (Math.abs(player.moveForward) >= .8F || Math.abs(player.moveStrafing) >= .8F) base *= 1.3F;
            base *= 1 + .2 * potion();
            if (player.isPotionActive(Effects.SLOWNESS)) base = .29;
        }
        return base;
    }
    private int potion() { return player.isPotionActive(Effects.SPEED) ? player.getActivePotionEffect(Effects.SPEED).getAmplifier() + 1 : 0; }
    private void timer(float value) {
        if (!timerOwned) { previousTimer = mc().timer.timerSpeed; timerOwned = true; }
        mc().timer.timerSpeed = appliedTimer = value;
    }
    private void resetTimer() {
        if (timerOwned && mc().timer != null && mc().timer.timerSpeed == appliedTimer) mc().timer.timerSpeed = previousTimer;
        timerOwned = false;
    }

    public void update() {
        if (!ready()) return;
        drainIncoming(false);
        if (!usable() || !live) return;
        tick++; velocityTicks++;
        if (player.isOnGround()) { groundTicks++; airTicks = 0; } else { airTicks++; groundTicks = 0; }
        long now = System.currentTimeMillis();
        long maxHold = behavior() == RiseFlightMode.MMC_FIREBALL ? 30000 : 25000;
        if (now - outgoing.oldestTime() >= maxHold) flushOutgoing();
        if (now - heldIncoming.oldestTime() >= (behavior() == RiseFlightMode.WATCHDOG ? 2000 : maxHold)) replayHeld();
        if (behavior() == RiseFlightMode.MATRIX_HIGH_JUMP) {
            if (boosting) y(n("Height"));
            if (player.hurtTime >= 1 && player.hurtTime <= 8) {
                if (player.isOnGround()) player.jump(); else if (player.getMotion().y < .2) boosting = true;
            }
            if (damageJumps < 4 && b("Self Damage") && player.isOnGround()) { player.jump(); damageJumps++; }
        } else if (behavior() == RiseFlightMode.MATRIX_DAMAGE) matrixDamage();
        else if (behavior() == RiseFlightMode.BLOCK) {
            int block = findBlock(); if (block >= 0) spoof(block);
        } else if (behavior() == RiseFlightMode.MMC_FIREBALL) {
            int fireball = find(Items.FIRE_CHARGE);
            if (fireball >= 0) {
                stage++;
                spoof(fireball);
                if (stage == 2) send(new CPlayerTryUseItemPacket(Hand.MAIN_HAND), false);
                if (stage == 4) send(posLook(player.getPosY() - 8, false), false);
            }
        }
    }
    private void matrixDamage() {
        if (player.hurtTime > 0 && !damaged && airTicks >= 3) { speedTicks = 20 * (int) n("Timer Speed"); damaged = true; }
        if (b("Self Damage") && player.hurtTime <= 0 && damageJumps < 4 && player.isOnGround()) { player.jump(); damageJumps++; }
        if (!b("Detect Damage") || flightTicks <= n("Fly Ticks") && damaged) {
            if (!b("No Speed")) strafe(speedTicks > 0 ? n("Speed") : .03);
            timer((float) n("Timer Speed"));
            switch (choice("Motion Y")) {
                case "None" -> y(player.getMotion().y * .039);
                case "Multiply" -> y(player.getMotion().y * n("Motion"));
                default -> { } // Rise registers Simple but implements the unreachable label Stable.
            }
            if (speedTicks > 0) speedTicks--;
            flightTicks++;
        }
        if (b("Detect Damage") && damaged && (b("Auto Disable") ? speedTicks <= 0 : flightTicks >= n("Fly Ticks"))) owner.setState(false);
    }

    public void motion(EventMotion event) {
        if (!ready()) return;
        if (!event.isPre()) {
            if (behavior() == RiseFlightMode.GRIM_3 && !player.isOnGround()) fallFlying();
            return;
        }
        if (owner.getBooleanValueFromSettingName("View Bobbing")) player.cameraYaw = .1F;
        if (owner.getBooleanValueFromSettingName("Smooth Camera")) {
            if (!smoothOwned) { previousSmooth = mc().gameSettings.smoothCamera; smoothOwned = true; }
            mc().gameSettings.smoothCamera = true;
        } else if (smoothOwned) {
            if (mc().gameSettings.smoothCamera) mc().gameSettings.smoothCamera = previousSmooth;
            smoothOwned = false;
        }
        switch (behavior()) {
            case VANILLA, DAMAGE_DEPRECATED -> y(vertical(n("Speed"), 0));
            case MATRIX_HIGH_JUMP -> { if (damageJumps < 4 && b("Self Damage")) event.setOnGround(false); }
            case MATRIX_DAMAGE -> {
                if (b("Self Damage") && player.hurtTime <= 0 && damageJumps < 4) event.setOnGround(false);
                if (b("New Self Damage") && player.fallDistance > 3) { event.setOnGround(true); player.onGround = true; y(0); player.fallDistance = 0; }
            }
            case GRIM_191181 -> { if (frozen) event.cancelled = true; }
            case GRIM_2 -> { /* Reference resets pendingTicks every tick; its >=8 fall-fly path is unreachable. */ }
            case WATCHDOG_PREDICTION -> { if (player.ticksExisted % 2 == 0 && boosting) event.setY(event.getY() + 100); }
            case WATCHDOG_2 -> { if (velocityTicks == 1) player.setMotion(player.getMotion().mul(1.004, 1, 1.004)); }
            case MINIBLOX -> miniBlox(event);
            case VULCAN_2 -> { if (speed() < .2) strafe(.2); diagonal(true); y(player.ticksExisted % 3 == 0 ? -.15 : -.09701); }
            case OLD_NCP -> { event.setY(event.getY() + .00001 + (player.ticksExisted % 2 == 0 ? 1 : -1) * random(1E-10, 1E-5)); y(0); }
            case FUNCRAFT -> event.setOnGround(true);
            case LATEST_NCP -> latestNcp(event);
            case VERUS -> { if (jump() && player.ticksExisted % 2 == 0) y(.42F); flightTicks++; }
            case BLOCK -> placeBlock(event);
            case MMC -> mmc();
            case BUFFER_ABUSE, CUBE_CRAFT -> { y(vertical(n("Speed"), -1E-10)); suppressMotion(event, 10 - n("Speed") - .15); }
            case ZONE_CRAFT -> { event.setX(startX); event.setY(startY); event.setZ(startZ); event.setOnGround(true); }
            case AIR_JUMP -> { if (jump() || sneak()) floorY = player.getPosY(); if (player.isOnGround()) player.jump(); }
            case MINE_LAND -> {
                if (!teleported) {
                    if (player.ticksExisted % 3 == 0) { send(new CPlayerPacket(player.isOnGround()), false); player.setPosition(startX, startY, startZ); }
                    event.setY(event.getY() - 1.1 + (player.ticksExisted % 3 == 0 ? .42F : 0));
                    event.setX(event.getX() + Math.sin(direction()) * 6); event.setZ(event.getZ() - Math.cos(direction()) * 6);
                } else timer(.3F);
            }
            case BLOXD -> {
                Module scaffold = Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
                // 1.16 has no stack field in use-on-block; the selected real item is authoritative.
                if (!actionSinceMovement && (scaffold == null || !scaffold.isEnabled())) {
                    int bucket = find(Items.WATER_BUCKET);
                    if (bucket >= 0) {
                        int selected = player.inventory.currentItem;
                        send(new CHeldItemChangePacket(bucket), false);
                        useOn(new BlockPos(player.getPositionVec()), (float) Math.random(), 1, (float) Math.random());
                        send(new CHeldItemChangePacket(selected), false);
                    }
                }
            }
            case VERUS_DAMAGE_NEW -> {
                if (!flying && player.isOnGround()) player.jump();
                if (flying) {
                    floorY = Math.floor(player.getPosY()); y(vertical(1, 0));
                    if (!suppressMotion(event, 8.5) && ++desyncTicks >= 20) { flying = false; stop(); }
                }
            }
            case VULCAN_DEPRECATED -> { }
            case WATCHDOG -> watchdog(event);
            case MMC_FIREBALL -> {
                y(vertical(.42F, 0)); if (stage < 100) event.setPitch(90);
                if (distanceReported() <= 8.58F) { if (stage > 4) event.cancelled = true; }
                else if (++desyncTicks >= 8) owner.setState(false);
            }
            case VULCAN_DAMAGE -> {
                if (b("Self Damage (May Flag More) if not fly will wait for fall damage")) stop();
                if (velocityTicks == 1) { send(posLook(player.getPosY() - 2, false), false); flying = true; }
                if (flying) {
                    flightTicks++; if (flightTicks < 10) stop(); y(1E-10);
                    if (!suppressMotion(event, 9) && ++desyncTicks >= 3) owner.setState(false);
                }
            }
            default -> { }
        }
    }
    private void miniBlox(EventMotion event) {
        double direction = Math.toRadians(player.rotationYaw);
        if (player.collidedHorizontally) player.setPosition(player.getPosX() - Math.sin(direction) * .005, player.getPosY(), player.getPosZ() + Math.cos(direction) * .005);
        else if (!world.hasNoCollisions(player, player.getBoundingBox())) {
            send(new CPlayerPacket.PositionPacket(player.getPosX() - Math.sin(direction) * 9.5, player.getPosY(), player.getPosZ() + Math.cos(direction) * 9.5, true), true);
            player.setMotion(player.getMotion().mul(.3, 1, .3));
        }
        if (player.ticksExisted % 20 == 0) clipNearest(.5);
        y(vertical(n("Speed"), 0));
    }
    private void latestNcp(EventMotion event) {
        if ("Normal".equals(choice("NCP Mode"))) {
            if (started) {
                y(player.getMotion().y + .025); strafe(currentSpeed *= .935F);
                if (player.getMotion().y < -.5 && !hasSupport(10)) owner.setState(false);
            }
            if (world.hasNoCollisions(player, player.getBoundingBox().offset(0, 1, 0)) && !started) {
                started = true; player.jump(); strafe(currentSpeed = 9);
            }
        }
    }
    private void mmc() {
        flightTicks++;
        if (!player.isOnGround()) return;
        stop();
        if (flightTicks == 1 && world.getBlockState(new BlockPos(player.getPosX(), player.getPosY() - 2.5, player.getPosZ())).isSolid()) {
            timer(.1F); blinking = true;
            send(pos(player.getPosY(), true), false);
            send(pos(Math.round((player.getPosY() - (2.5 - Math.random() / 100)) * 64) / 64D, false), false);
            send(pos(player.getPosY(), false), false);
            clipped = true; player.jump(); strafe(7 - Math.random() / 10);
        }
    }
    private void watchdog(EventMotion event) {
        if (velocityTicks > 4 && velocityTicks < 20 && boosting && jump() && !combatEnabled()) { y(.35); strafe(speed()); }
        else if (velocityTicks > 0 && velocityTicks < 21 && boosting) { y(.005); strafe(speed()); }
        else y(player.getMotion().y + .028);
        if (player.isOnGround() && boosting) { owner.setState(false); return; }
        if (pendingVelocity && damaged) {
            if (airTicks == 0) currentSpeed = 1.05 + .35 * diagonalCurve();
            strafe(currentSpeed);
        }
        if (stage == 0) { event.setYaw(player.rotationYaw - 180); event.setPitch(89); int slot = find(Items.FIRE_CHARGE); if (slot >= 0) selectVisible(slot); }
        if (stage == 1 && !placedFireball) { send(new CPlayerTryUseItemPacket(Hand.MAIN_HAND), false); placedFireball = true; }
        else if (stage == 2) restoreSlot();
        if (boostTicks > 1) { owner.setState(false); return; }
        if (velocityReceived) boostTicks += 2; // Preserve the two increments in Rise's handler.
        diagonal(true);
        if (stage < 3) stage++;
    }
    private boolean combatEnabled() {
        Module combat = Client.getInstance().moduleManager.getModuleByClass(com.mentalfrostbyte.jello.module.impl.combat.KillAura.class);
        return combat != null && combat.isEnabled();
    }
    private double diagonalCurve() {
        double fraction = ((Math.toDegrees(direction()) % 360 + 360) % 360) % 90 / 90;
        return 1 - 4 * fraction * (1 - fraction);
    }
    private double distanceReported() {
        return Math.sqrt(player.getDistanceSq(player.lastReportedPosX, player.lastReportedPosY, player.lastReportedPosZ));
    }
    private boolean suppressMotion(EventMotion event, double threshold) {
        if (distanceReported() <= threshold) { event.cancelled = true; return true; } return false;
    }

    public void strafe(EventMoveFlying event) {
        if (!ready()) return;
        switch (behavior()) {
            case VANILLA -> {
                double horizontal = n("Speed"), vertical = player.getMotion().y, length = Math.hypot(horizontal, vertical);
                if (length > 10) { horizontal *= 10 / length; y(vertical * 10 / length); }
                setSpeed(event, horizontal);
            }
            case DAMAGE_DEPRECATED, MINIBLOX, BUFFER_ABUSE, CUBE_CRAFT -> setSpeed(event, n("Speed"));
            case MATRIX -> {
                if (velocityTicks > 1) y(player.getMotion().y + .00348);
                if (player.isOnGround()) player.jump();
                if (player.fallDistance > .1 && !teleported) { y(.42); setSpeed(event, 1.97); }
                if (teleported && airTicks == 20) { y(.42); setSpeed(event, 9.3); }
            }
            case WATCHDOG_2 -> {
                if (airTicks == 20) disableOnLand = true;
                if (velocityTicks > 1 && velocityTicks < 5) y(player.getMotion().y + .0445);
                else if (velocityTicks > 1 && airTicks > 11) y(player.getMotion().y + .028);
                if (disableOnLand && player.isOnGround()) { owner.setState(false); break; }
                event.friction += .005F; diagonal(true); strafe(speed());
            }
            case OLD_NCP -> {
                double value = allowed();
                event.friction = (float) (event.forward != 0 && event.strafe != 0 ? value * .98F : value);
                double retain = Math.random() / 2000;
                player.setMotion(player.getMotion().mul(retain, 1, retain));
            }
            case LATEST_NCP -> {
                if ("Clip".equals(choice("NCP Mode"))) {
                    if (!world.hasNoCollisions(player, player.getBoundingBox().offset(0, 1, 0)) && !started) {
                        notUnder = true;
                        if (!clipped) {
                            clipped = true;
                            send(posLook(player.getPosY(), false), false); send(posLook(player.getPosY() - .1, false), false); send(posLook(player.getPosY(), false), false);
                            ignoreTeleport = true;
                        }
                    } else if (airTicks == 0 && notUnder && clipped) { started = true; setSpeed(event, 10); y(.42F); notUnder = false; }
                    else if (airTicks == 1 && started) setSpeed(event, 9.6);
                    strafe(speed()); timer(.4F);
                }
            }
            case MMC -> strafe(speed());
            case ZONE_CRAFT -> { setSpeed(event, 3); y(0); }
            case VULCAN_DEPRECATED -> { if (timerTicks > 0 && !started) { timerTicks--; timer((float) n("Speed")); } }
            case VERUS_DAMAGE_NEW -> { if (flying) setSpeed(event, n("Speed")); }
            case WATCHDOG -> { if (velocityTicks == 1) strafe(1.05 + .549 * diagonalCurve()); else if (airTicks > 3 && airTicks < 33) strafe(speed()); }
            case MMC_FIREBALL -> { if (stage > 4) setSpeed(event, 2); }
            case VULCAN_DAMAGE -> { if (flightTicks >= 10 && flying) setSpeed(event, 1); }
            default -> { }
        }
    }
    private void setSpeed(EventMoveFlying event, double value) {
        stop();
        event.friction = (float) (event.forward != 0 && event.strafe != 0 ? value * .98F : value);
    }

    public void move(EventMove event) {
        if (!ready()) return;
        switch (behavior()) {
            case GRIM_191181 -> {
                timer((float) n("Timer"));
                if (!frozen && player.fallDistance > 0) { send(new CPlayerPacket(true), false); player.fallDistance = 0; frozen = true; }
                if (frozen) { zero(); event.setVector(new Vector3d(0, 0, 0)); }
                if (shouldFly) {
                    diagonal(false); addHorizontal(n("Speed")); y(b("Glide less/Fly more") ? -1.1E-4 : -2E-4);
                    diagonal(false); shouldFly = false;
                }
                diagonal(false);
                event.setVector(new Vector3d(player.getMotion().x, player.getMotion().y, player.getMotion().z));
            }
            case SLIME_NCP -> {
                if (player.isOnGround()) player.jump();
                else if ((airTicks - 1) % 3 == 0) { savedMotion = player.getMotion(); zero(); }
                else if (savedMotion != null) {
                    double factor = airTicks <= 1 ? .5460000157356262 : 1;
                    player.setMotion(deadzone(savedMotion.x) * factor, deadzone(savedMotion.y) * factor, deadzone(savedMotion.z) * factor); savedMotion = null;
                }
                event.setVector(new Vector3d(player.getMotion().x, player.getMotion().y, player.getMotion().z));
            }
            case WATCHDOG_PREDICTION -> { if (airTicks == 5) boosting = true; if (!player.isOnGround() && groundTicks != 1) player.cameraYaw = .1F; }
            case FUNCRAFT, SKY_CAVE -> stagedMove(event);
            case VERUS -> {
                if (player.isOnGround() && flightTicks % 14 == 0) { event.setY(.42F); strafe(.69); y(-(player.getPosY() - Math.floor(player.getPosY()))); }
                else strafe(player.isOnGround() ? 1.01 + potion() * .15 : .41 + potion() * .05);
                event.setX(player.getMotion().x); event.setZ(player.getMotion().z); player.setSprinting(true); flightTicks++;
            }
            case WATCHDOG -> {
                if (player.hurtTime > 0) damaged = true;
                if (pendingVelocity && airTicks == 7) {
                    velocityTicks = 0; boosting = true; pendingVelocity = false; replayHeld();
                    y(.005); strafe(1.59F); event.setVector(new Vector3d(player.getMotion().x, player.getMotion().y, player.getMotion().z));
                }
            }
            default -> { }
        }
    }
    private static double deadzone(double value) { return Math.abs(value) < .005 ? 0 : value; }
    private void stagedMove(EventMove event) {
        if (!moving() || player.collidedHorizontally) stage = -1;
        if (behavior() == RiseFlightMode.SKY_CAVE && velocityTicks == 1) currentSpeed = n("Damage Speed");
        // Funcraft's ticks field is never incremented in the reference; its >125 branch stays unreachable.
        switch (stage) {
            case -1 -> { y(0); event.setY(-1E-5); }
            case 0 -> currentSpeed = .3;
            case 1 -> { if (player.isOnGround()) { event.setY(.3999); y(.3999); currentSpeed *= 2.14; } }
            case 2 -> currentSpeed = n("Speed");
            default -> { currentSpeed -= currentSpeed / 109; y(0); event.setY(-1E-5); }
        }
        if (behavior() == RiseFlightMode.SKY_CAVE && player.ticksExisted % 20 == 0) event.setY(-.035);
        if (stage != -1) {
            player.jumpMovementFactor = 0; strafe(Math.max(currentSpeed, allowed()));
            event.setX(player.getMotion().x); event.setZ(player.getMotion().z); stage++;
        }
    }
    public void input(EventMoveInput event) {
        if (!ready()) return;
        switch (behavior()) {
            case VANILLA, DAMAGE_DEPRECATED, VULCAN_2, VERUS, BUFFER_ABUSE, CUBE_CRAFT, AIR_JUMP -> event.sneaking = false;
            case MATRIX -> { if (airTicks > 15 && airTicks < 19) event.forward = 0; }
            case MATRIX_DAMAGE -> {
                if (b("Self Damage") && !damaged && (damageJumps < 4 || !player.isOnGround())) {
                    event.sneaking = event.jumping = false; event.forward = event.strafe = 0;
                }
            }
            default -> { }
        }
    }
    public void collision(EventBlockCollision event) {
        if (!ready()) return;
        BlockPos pos = event.getBlockPos();
        if (pos.getY() >= player.getPosY()) return;
        boolean air = world.getBlockState(pos).isAir();
        boolean floor = switch (behavior()) {
            case AIR_WALK -> air && !player.isSneaking() && groundTicks > 2;
            case MINIBLOX -> air;
            case VERUS -> air && !sneak() || jump();
            case AIR_JUMP, VERUS_DAMAGE_NEW -> air && !sneak() && (player.getPosY() < floorY + 1 || jump());
            case VULCAN_DEPRECATED -> air && !player.isSneaking();
            default -> false;
        };
        if (floor) event.setVoxelShape(VoxelShapes.create(new AxisAlignedBB(-15, -1, -15, 15, 1, 15)));
    }
    public void push(EventPushBlock event) { if (ready() && behavior() == RiseFlightMode.MINIBLOX) event.cancelled = true; }

    public void send(EventSendPacket event) {
        if (!usable() || event.cancelled || draining) return;
        IPacket<?> packet = event.packet;
        boolean hadActions = actionSinceMovement;
        if (packet instanceof CPlayerPacket) actionSinceMovement = false;
        else if (packet instanceof CHeldItemChangePacket || packet instanceof CAnimateHandPacket || packet instanceof CUseEntityPacket
                || packet instanceof CPlayerTryUseItemPacket || packet instanceof CPlayerTryUseItemOnBlockPacket
                || packet instanceof CPlayerDiggingPacket || packet instanceof CClickWindowPacket
                || packet instanceof CClientStatusPacket || packet instanceof CCloseWindowPacket) actionSinceMovement = true;
        if (dragon != null && packet instanceof CUseEntityPacket use && use.getEntityFromWorld(world) == dragon) { event.cancelled = true; return; }
        if (behavior() == RiseFlightMode.MATRIX_HIGH_JUMP && packet instanceof CPlayerPacket.PositionRotationPacket && restoreMotion) {
            restoreMotion = false; if (savedMotion != null) player.setMotion(savedMotion);
        }
        if (behavior() == RiseFlightMode.WATCHDOG && packet instanceof CPlayerTryUseItemPacket && player.getHeldItemMainhand().getItem() == Items.FIRE_CHARGE) waitingVelocity = true;
        if ((behavior() == RiseFlightMode.BUFFER_ABUSE || behavior() == RiseFlightMode.CUBE_CRAFT)
                && !b("Send Flying") && !hadActions && packet instanceof CPlayerPacket movement && !movement.moving) {
            event.cancelled = true; return;
        }
        if (behavior() == RiseFlightMode.GRIM_2 && packet instanceof CUseEntityPacket && blinking) flushOutgoing();
        boolean hold = behavior() == RiseFlightMode.GRIM_2 && blinking && packet instanceof CConfirmTransactionPacket
                || behavior() == RiseFlightMode.VULCAN_2 && packet instanceof CConfirmTransactionPacket
                || behavior() == RiseFlightMode.MMC_FIREBALL && stage > 10 && packet instanceof CConfirmTransactionPacket
                || behavior() == RiseFlightMode.MMC && blinking && (packet instanceof CPlayerPacket || packet instanceof CEntityActionPacket || packet instanceof CConfirmTransactionPacket);
        if (hold) {
            if (!outgoing.offer(snapshot(packet), System.currentTimeMillis())) { flushOutgoing(); outgoing.offer(snapshot(packet), System.currentTimeMillis()); }
            event.cancelled = true;
        }
    }
    /** Called on Netty too. Only claim the exact packets needed by the current mode. */
    public synchronized void receive(EventReceivePacket event) {
        if (!usable() || event.cancelled || replaying) return;
        IPacket<?> packet = event.packet;
        boolean correction = packet instanceof SPlayerPositionLookPacket && (owner.getBooleanValueFromSettingName("Disable on Teleport")
                || switch (behavior()) {
                    case MATRIX, MATRIX_HIGH_JUMP, GRIM_2, LATEST_NCP, MMC, MINE_LAND, VULCAN_DEPRECATED -> true;
                    default -> false;
                });
        boolean velocity = packet instanceof SEntityVelocityPacket impulse && impulse.getEntityID() == player.getEntityId()
                && switch (behavior()) {
                    case MATRIX, GRIM_191181, GRIM_2, WATCHDOG_2, SKY_CAVE, BLOCK, MINE_LAND, WATCHDOG, MMC_FIREBALL, VULCAN_DAMAGE -> true;
                    default -> false;
                };
        boolean transaction = packet instanceof SConfirmTransactionPacket && (behavior() == RiseFlightMode.WATCHDOG && pendingVelocity
                || behavior() == RiseFlightMode.MMC_FIREBALL && stage > 10);
        if (!correction && !velocity && !transaction) return;
        // Fail open at the bound; never cancel data which we did not successfully accept.
        if (!incoming.offer(new Received(packet, transport, world, player), System.currentTimeMillis())) return;
        event.cancelled = true;
        // Publish the routing gate before the next Netty packet; all game mutations remain on the client thread.
        if (velocity && behavior() == RiseFlightMode.WATCHDOG && !boosting) pendingVelocity = true;
        scheduleReceive();
    }
    private void scheduleReceive() {
        if (receiveScheduled.compareAndSet(false, true)) mc().execute(() -> {
            receiveScheduled.set(false);
            if (!sameSession()) { incoming.clear(); return; }
            drainIncoming(false);
            if (incoming.size() > 0) scheduleReceive();
        });
    }
    private void drainIncoming(boolean releaseOnly) {
        if (!sameSession()) { incoming.clear(); return; }
        for (Received received : incoming.drain()) {
            if (received.connection != transport || received.world != world || received.player != player || !sameSession()) continue;
            IPacket<?> packet = received.packet;
            if (!releaseOnly && live && handleIncoming(packet)) continue;
            process(packet);
        }
    }
    private boolean handleIncoming(IPacket<?> packet) {
        if (packet instanceof SEntityVelocityPacket velocity) {
            velocityTicks = 0;
            switch (behavior()) {
                case GRIM_191181 -> { frozen = false; shouldFly = true; return true; }
                case GRIM_2 -> { if (!blinking && outgoing.size() == 0) { blinking = true; return true; } }
                case MINE_LAND -> { if (velocity.getMotionY() / 8000D > .5) teleported = true; }
                case WATCHDOG_2 -> y(velocity.getMotionY() / 8000D);
                case WATCHDOG -> {
                    if (waitingVelocity) { boostTicks = 0; velocityReceived = true; waitingVelocity = false; }
                    if (!boosting) { pendingVelocity = true; holdIncoming(packet); return true; }
                    return true;
                }
                case MMC_FIREBALL -> { if (stage > 10) { holdIncoming(packet); return true; } }
                default -> { }
            }
        } else if (packet instanceof SConfirmTransactionPacket) {
            if (behavior() == RiseFlightMode.WATCHDOG && pendingVelocity || behavior() == RiseFlightMode.MMC_FIREBALL && stage > 10) {
                holdIncoming(packet); return true;
            }
        } else if (packet instanceof SPlayerPositionLookPacket correction) {
            if (owner.getBooleanValueFromSettingName("Disable on Teleport")) { owner.setState(false); return false; }
            switch (behavior()) {
                case MATRIX -> {
                    Vector3d position = correctionPosition(correction);
                    send(new CConfirmTeleportPacket(correction.getTeleportId()), true);
                    send(new CPlayerPacket.PositionRotationPacket(position.x, position.y, position.z, player.rotationYaw, player.rotationPitch, false), true);
                    player.setPosition(position.x, position.y, position.z); player.jump();
                    if (teleported) owner.setState(false);
                    teleported = true; return true;
                }
                case MATRIX_HIGH_JUMP -> { if (boosting) { savedMotion = player.getMotion(); restoreMotion = true; boosting = false; } }
                case GRIM_2 -> { if (blinking) flushOutgoing(); }
                case LATEST_NCP -> { if (ignoreTeleport) { ignoreTeleport = false; acknowledge(correction); return true; } }
                case MMC -> { if (clipped) { clipped = false; acknowledge(correction); return true; } }
                case MINE_LAND -> { if (!teleported) { acknowledge(correction); return true; } }
                case VULCAN_DEPRECATED -> {
                    Vector3d position = correctionPosition(correction);
                    if (lastTeleport == null || lastTeleport.equals(position)) { lastTeleport = position; timerTicks += 2; acknowledge(correction); return true; }
                    owner.setState(false);
                }
                default -> { }
            }
        }
        return false;
    }
    private void holdIncoming(IPacket<?> packet) {
        if (!heldIncoming.offer(packet, System.currentTimeMillis())) { replayHeld(); heldIncoming.offer(packet, System.currentTimeMillis()); }
    }
    private void replayHeld() {
        if (!sameSession()) { heldIncoming.clear(); return; }
        replaying = true;
        try { for (IPacket<?> packet : heldIncoming.drain()) process(packet); }
        finally { replaying = false; }
    }
    private void process(IPacket<?> packet) {
        if (sameSession() && mc().getConnection() != null) NetworkManager.processPacket(packet, mc().getConnection());
    }
    private void flushOutgoing() {
        if (!sameSession()) { outgoing.clear(); return; }
        draining = true;
        try { for (IPacket<?> packet : outgoing.drain()) send(packet, true); }
        finally { draining = false; }
    }
    private Vector3d correctionPosition(SPlayerPositionLookPacket packet) {
        Set<SPlayerPositionLookPacket.Flags> flags = packet.getFlags();
        return new Vector3d(packet.getX() + (flags.contains(SPlayerPositionLookPacket.Flags.X) ? player.getPosX() : 0),
                packet.getY() + (flags.contains(SPlayerPositionLookPacket.Flags.Y) ? player.getPosY() : 0),
                packet.getZ() + (flags.contains(SPlayerPositionLookPacket.Flags.Z) ? player.getPosZ() : 0));
    }
    private void acknowledge(SPlayerPositionLookPacket packet) {
        // Cancellation in 1.16 still owes a native teleport confirmation; Via handles target translation.
        send(new CConfirmTeleportPacket(packet.getTeleportId()), true);
    }
    private void send(IPacket<?> packet, boolean noEvent) {
        if (!sameSession() || transport == null || !transport.isChannelOpen()) return;
        if (packet instanceof CPlayerPacket movement) movement.withHorizontalCollision(movement.getHorizontalCollision(player.collidedHorizontally));
        if (noEvent) transport.sendNoEventPacket(packet); else mc().getConnection().sendPacket(packet);
    }
    private IPacket<?> snapshot(IPacket<?> packet) {
        if (!(packet instanceof CPlayerPacket movement)) return packet;
        CPlayerPacket copy;
        if (packet instanceof CPlayerPacket.PositionRotationPacket) copy = new CPlayerPacket.PositionRotationPacket(movement.getX(0), movement.getY(0), movement.getZ(0), movement.getYaw(0), movement.getPitch(0), movement.isOnGround());
        else if (packet instanceof CPlayerPacket.PositionPacket) copy = new CPlayerPacket.PositionPacket(movement.getX(0), movement.getY(0), movement.getZ(0), movement.isOnGround());
        else if (packet instanceof CPlayerPacket.RotationPacket) copy = new CPlayerPacket.RotationPacket(movement.getYaw(0), movement.getPitch(0), movement.isOnGround());
        else copy = new CPlayerPacket(movement.isOnGround());
        return copy.withHorizontalCollision(movement.getHorizontalCollision(player.collidedHorizontally));
    }
    private CPlayerPacket pos(double y, boolean ground) { return new CPlayerPacket.PositionPacket(player.getPosX(), y, player.getPosZ(), ground); }
    private CPlayerPacket posLook(double y, boolean ground) { return new CPlayerPacket.PositionRotationPacket(player.getPosX(), y, player.getPosZ(), player.rotationYaw, player.rotationPitch, ground); }
    private void fallFlying() { send(new CEntityActionPacket(player, CEntityActionPacket.Action.START_FALL_FLYING), true); }
    private void damage() { send(pos(player.getPosY() + 3.42F, false), false); send(pos(player.getPosY(), false), false); send(new CPlayerPacket(true), false); }
    private static double random(double min, double max) { return min + Math.random() * (max - min); }
    private boolean hasSupport(int depth) {
        for (int i = 1; i <= depth; i++) if (!world.hasNoCollisions(player, player.getBoundingBox().offset(0, -i, 0))) return true;
        return false;
    }
    private int find(Item item) {
        for (int i = 0; i < 9; i++) if (!player.inventory.getStackInSlot(i).isEmpty() && player.inventory.getStackInSlot(i).getItem() == item) return i;
        return -1;
    }
    private int findBlock() {
        for (int i = 0; i < 9; i++) if (!player.inventory.getStackInSlot(i).isEmpty() && player.inventory.getStackInSlot(i).getItem() instanceof BlockItem) return i;
        return -1;
    }
    private void spoof(int slot) {
        if (originalSlot < 0) originalSlot = player.inventory.currentItem;
        if (spoofedSlot == slot) return;
        send(new CHeldItemChangePacket(slot), false); spoofedSlot = slot;
    }
    private void selectVisible(int slot) {
        if (originalSlot < 0) originalSlot = player.inventory.currentItem;
        player.inventory.currentItem = slot; spoof(slot);
    }
    private void restoreSlot() {
        if (originalSlot < 0) return;
        player.inventory.currentItem = originalSlot;
        send(new CHeldItemChangePacket(originalSlot), false);
        originalSlot = spoofedSlot = -1;
    }
    private void placeBlock(EventMotion event) {
        if (jump() && velocityTicks > 15 && nearbyBlock()) {
            if (Math.abs((.42F - .08) * .98 - player.getMotion().y) < 1E-4) event.setOnGround(true);
            y(.42F);
        }
        if (spoofedSlot < 0 || !(player.inventory.getStackInSlot(spoofedSlot).getItem() instanceof BlockItem)) return;
        BlockPos below = new BlockPos(player.getPosX(), Math.floor(player.getPosY()) - 1, player.getPosZ());
        if (world.getBlockState(below).isAir()) {
            send(new CAnimateHandPacket(Hand.MAIN_HAND), false);
            useOn(below, 0, 0, 0);
        }
    }
    private boolean nearbyBlock() {
        BlockPos origin = new BlockPos(player.getPositionVec());
        for (int x = -3; x <= 3; x++) for (int y = -3; y <= 3; y++) for (int z = -3; z <= 3; z++)
            if (!world.getBlockState(origin.add(x, y, z)).isAir()) return true;
        return false;
    }
    private void useOn(BlockPos pos, float x, float y, float z) {
        send(new CPlayerTryUseItemOnBlockPacket(Hand.MAIN_HAND,
                new BlockRayTraceResult(new Vector3d(pos.getX() + x, pos.getY() + y, pos.getZ() + z), Direction.UP, pos, false)), false);
    }
    private void clipNearest(double offset) {
        int y = MathHelper.floor(player.getPosY()), px = MathHelper.floor(player.getPosX()), pz = MathHelper.floor(player.getPosZ());
        BlockPos best = null; double distance = Double.POSITIVE_INFINITY;
        for (int x = -50; x <= 50; x++) for (int z = -50; z <= 50; z++) {
            BlockPos pos = new BlockPos(px + x, y, pz + z);
            if (!world.isBlockLoaded(pos)) continue;
            BlockState state = world.getBlockState(pos);
            if (!state.getMaterial().isSolid() || !state.isSolid() || state.getBlock() instanceof LeavesBlock) continue;
            double candidate = player.getDistanceSq(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
            if (candidate < distance) { best = pos; distance = candidate; }
        }
        if (best != null) player.setPosition(best.getX() + offset, best.getY(), best.getZ() + offset);
    }
    public void render() {
        if (!ready()) return;
        if (!owner.getBooleanValueFromSettingName("Visual Dragon")) { removeDragon(); return; }
        if (dragon == null) {
            if (world.getEntityByID(DRAGON_ID) != null) return;
            dragon = new EnderDragonEntity(EntityType.ENDER_DRAGON, world);
            world.addEntity(DRAGON_ID, dragon);
        }
        float partial = mc().getRenderPartialTicks();
        dragon.setPositionAndRotation(MathHelper.lerp(partial, player.lastTickPosX, player.getPosX()),
                MathHelper.lerp(partial, player.lastTickPosY, player.getPosY()) - 3,
                MathHelper.lerp(partial, player.lastTickPosZ, player.getPosZ()), player.rotationYaw - 180, player.rotationPitch);
    }
    private void removeDragon() {
        if (dragon != null) {
            if (dragon.world instanceof ClientWorld oldWorld && oldWorld.getEntityByID(DRAGON_ID) == dragon) oldWorld.removeEntityFromWorld(DRAGON_ID);
            dragon = null;
        }
    }
    public void click(EventClick event) {
        if (usable() && dragon != null && mc().objectMouseOver instanceof net.minecraft.util.math.EntityRayTraceResult hit && hit.getEntity() == dragon) event.cancelled = true;
    }
}
