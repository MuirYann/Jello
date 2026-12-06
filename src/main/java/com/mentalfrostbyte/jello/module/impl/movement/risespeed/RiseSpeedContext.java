package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.movement.Speed;
import net.minecraft.block.Block;
import net.minecraft.block.WebBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.*;
import net.minecraft.potion.Effects;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.vector.Vector3d;

/** Local adapter: it does not change shared movement, rotation or network APIs. */
public final class RiseSpeedContext {
    public final Speed owner;
    public final Minecraft mc = Minecraft.getInstance();
    public ClientPlayerEntity p;
    public ClientWorld world;
    public NetworkManager network;
    public int airTicks, groundTicks, sinceVelocity = 1000, sinceBoostVelocity = 1000,
            sinceTeleport = 1000, sinceCollision = 1000, jumps;
    public float forward, sideways;
    public boolean jumpHeld, sneakHeld;
    private final RiseSpeedFloatLease timerLease = new RiseSpeedFloatLease();
    private final RiseSpeedFloatLease stepLease = new RiseSpeedFloatLease();
    private Float silentYaw;
    private long motionVersion;

    public RiseSpeedContext(Speed owner) { this.owner = owner; }
    public boolean valid() {
        if (mc.player == null || mc.world == null || mc.getConnection() == null) return false;
        NetworkManager current = mc.getConnection().getNetworkManager();
        var via = current.getViaUserConnection();
        return current.isChannelOpen() && (via == null || de.florianmichael.viamcp.fixes.ViaMovementBridge.isPlayState(via));
    }
    public boolean matches() {
        return valid() && p == mc.player && world == mc.world
                && network == mc.getConnection().getNetworkManager();
    }
    public void bind() {
        p = mc.player;
        world = mc.world;
        network = mc.getConnection().getNetworkManager();
        airTicks = p.isOnGround() ? 0 : 1;
        groundTicks = p.isOnGround() ? 1 : 0;
        sinceVelocity = sinceBoostVelocity = sinceTeleport = sinceCollision = 1000;
        jumps = 0;
        forward = p.movementInput.moveForward;
        sideways = p.movementInput.moveStrafe;
        jumpHeld = mc.gameSettings.keyBindJump.isKeyDown();
        sneakHeld = mc.gameSettings.keyBindSneak.isKeyDown();
    }
    public void tick() {
        airTicks = p.isOnGround() ? 0 : airTicks + 1;
        groundTicks = p.isOnGround() ? groundTicks + 1 : 0;
        sinceVelocity = Math.min(1000000, sinceVelocity + 1);
        sinceBoostVelocity = Math.min(1000000, sinceBoostVelocity + 1);
        sinceTeleport = Math.min(1000000, sinceTeleport + 1);
        sinceCollision = p.collidedHorizontally ? 0 : Math.min(1000000, sinceCollision + 1);
        silentYaw = null;
    }
    public double number(String name) { return owner.getNumberValueBySettingName(name); }
    public boolean bool(String name) { return owner.getBooleanValueFromSettingName(name); }
    public String choice(String name) { return owner.getStringSettingValueByName(name); }
    public boolean moving() { return forward != 0 || sideways != 0; }
    public boolean ground() { return p.isOnGround(); }
    public double speed() { return Math.hypot(p.getMotion().x, p.getMotion().z); }
    public double y() { return p.getMotion().y; }
    public long motionVersion() { return motionVersion; }
    public float direction() { return RiseSpeedMath.direction(p.rotationYaw, forward, sideways); }
    public double angle() { return Math.toDegrees(Math.atan2(p.getMotion().z, p.getMotion().x)) - 90; }
    public double turn() { return RiseSpeedMath.angleDifference(direction(), angle()); }
    public int speedPotion() {
        return p.isPotionActive(Effects.SPEED) ? p.getActivePotionEffect(Effects.SPEED).getAmplifier() + 1 : 0;
    }
    public double base() { return 0.2873 * (1 + 0.2 * speedPotion()); }
    public double allowed() {
        if (web()) return 0.105;
        boolean modifiers = true;
        double speed;
        if (p.isInWater() || p.isInLava()) {
            int depth = Math.min(3, EnchantmentHelper.getDepthStriderModifier(p));
            double[] modifier = {1, 1.4304347400741908, 1.7347825295420374, 1.9217390655354458};
            speed = 0.11500000208616258 * modifier[depth];
            modifiers = depth > 0;
        } else if (p.isSneaking()) return 0.0663000026345253;
        else speed = 0.221;
        if (modifiers) {
            if (Math.abs(forward) >= 0.8 || Math.abs(sideways) >= 0.8) speed *= 1.3F;
            speed *= 1 + 0.2 * speedPotion();
            if (p.isPotionActive(Effects.SLOWNESS)) speed = 0.29;
        }
        return speed;
    }
    public double jumpBoost(double value) {
        return value + (p.isPotionActive(Effects.JUMP_BOOST)
                ? 0.1 * (p.getActivePotionEffect(Effects.JUMP_BOOST).getAmplifier() + 1) : 0);
    }
    public void motion(double x, double y, double z) { p.setMotion(x, y, z); motionVersion++; }
    public void vertical(double y) { motion(p.getMotion().x, y, p.getMotion().z); }
    public void scale(double scale) { motion(p.getMotion().x * scale, y(), p.getMotion().z * scale); }
    public void stop() { motion(0, y(), 0); }
    public void strafe() { strafe(speed()); }
    public void strafe(double speed) { if (moving()) strafeYaw(speed, direction()); }
    public void strafeYaw(double speed, double yaw) {
        if (!moving()) return;
        double radians = Math.toRadians(yaw);
        motion(-Math.sin(radians) * speed, y(), Math.cos(radians) * speed);
    }
    /** Rise StrafeEvent.setSpeed also removes vanilla acceleration for this frame. */
    public void eventSpeed(com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveFlying e, double speed) {
        eventSpeed(e, speed, 0);
    }
    public void eventSpeed(com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveFlying e, double speed, double momentum) {
        e.friction = (float)(e.forward != 0 && e.strafe != 0 ? speed * 0.98F : speed);
        scale(momentum);
    }
    public void partial(double percent) {
        if (!moving()) return;
        Vector3d old = p.getMotion();
        strafe();
        double factor = Math.max(0, Math.min(1, percent / 100));
        motion(old.x + (p.getMotion().x - old.x) * factor, y(), old.z + (p.getMotion().z - old.z) * factor);
    }
    public void accelerate(double amount) {
        if (!moving()) return;
        double yaw = Math.toRadians(direction());
        motion(p.getMotion().x - Math.sin(yaw) * amount, y(), p.getMotion().z + Math.cos(yaw) * amount);
    }
    public void diagonal(boolean use) {
        int keys = (mc.gameSettings.keyBindForward.isKeyDown() ? 1 : 0)
                + (mc.gameSettings.keyBindBack.isKeyDown() ? 1 : 0)
                + (mc.gameSettings.keyBindLeft.isKeyDown() ? 1 : 0)
                + (mc.gameSettings.keyBindRight.isKeyDown() ? 1 : 0);
        if (use ? keys == 1 : keys != 1) accelerate((ground() ? 0.0026000750109401644 : 5.199896488849598E-4) * (use ? 1 : -1));
    }
    public void jump() { p.jump(); motionVersion++; }
    public double delta() {
        return Math.hypot(p.getMotion().x - (p.getPosX() - p.lastTickPosX),
                p.getMotion().z - (p.getPosZ() - p.lastTickPosZ));
    }
    public Block block(double y) { return world.getBlockState(new BlockPos(p.getPosX(), p.getPosY() + y, p.getPosZ())).getBlock(); }
    public boolean air(double y) { return world.getBlockState(new BlockPos(p.getPosX(), p.getPosY() + y, p.getPosZ())).isAir(); }
    public boolean collision(double y) { return !world.hasNoCollisions(p, p.getBoundingBox().offset(0, y, 0)); }
    public boolean web() {
        var box = p.getBoundingBox();
        for (BlockPos pos : BlockPos.getAllInBoxMutable(new BlockPos(box.minX, box.minY, box.minZ),
                new BlockPos(box.maxX - 1E-7, box.maxY - 1E-7, box.maxZ - 1E-7))) {
            if (world.getBlockState(pos).getBlock() instanceof WebBlock) return true;
        }
        return false;
    }
    public boolean module(String name) {
        if (Client.getInstance().moduleManager == null) return false;
        for (Module mod : Client.getInstance().moduleManager.getModuleMap().values())
            if (mod.getName().equals(name)) return mod.isEnabled();
        return false;
    }
    public boolean blocking() {
        if (p.isActiveItemStackBlocking()) return true;
        if (Client.getInstance().moduleManager != null)
            for (Module mod : Client.getInstance().moduleManager.getModuleMap().values())
                if (mod.getName().equals("KillAura")) return mod.isEnabled() && mod.isEnabled2();
        return false;
    }
    /** Rotation is packet-local; a matching input transform preserves world movement. */
    public void rotate(float yaw) { silentYaw = yaw; }
    public Float silentYaw() { return silentYaw; }
    public void timer(float value) { mc.timer.timerSpeed = timerLease.apply(mc.timer.timerSpeed, value); }
    public void releaseTimer() { mc.timer.timerSpeed = timerLease.release(mc.timer.timerSpeed); }
    public void step(float value) { p.stepHeight = stepLease.apply(p.stepHeight, value); }
    public void release() {
        mc.timer.timerSpeed = timerLease.release(mc.timer.timerSpeed);
        if (p != null) p.stepHeight = stepLease.release(p.stepHeight);
        silentYaw = null;
    }
    public void clear() { release(); p = null; world = null; network = null; }
    public void send(IPacket<?> packet) { if (matches()) network.sendPacket(packet); }
    public void noEvent(IPacket<?> packet) { if (matches()) network.sendNoEventPacket(packet); }
    public void position(double x, double y, double z) {
        noEvent(new CPlayerPacket.PositionPacket(x, y, z, ground()));
    }
    public void groundPair(boolean highPing) { send(new CPlayerPacket(!highPing)); send(new CPlayerPacket(false)); }
    public void useBlock(BlockPos pos, double x, double z) {
        send(new CPlayerTryUseItemOnBlockPacket(Hand.MAIN_HAND,
                new BlockRayTraceResult(new Vector3d(pos.getX() + x, pos.getY() + 1, pos.getZ() + z), Direction.UP, pos, false)));
    }
}
