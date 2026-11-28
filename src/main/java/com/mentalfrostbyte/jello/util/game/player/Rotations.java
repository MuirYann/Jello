package com.mentalfrostbyte.jello.util.game.player;

import net.minecraft.client.Minecraft;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;

import java.util.Random;

/**
 * Silent aiming seam for packet placements and digs, plus the visible rotation layer every combat module shares.
 *
 * <p>Two angles live side by side:</p>
 * <ul>
 *   <li><b>Server angle</b> — {@link #look} sends {@code CPlayerPacket.RotationPacket} with the exact target immediately.
 *       Anything the module sends right after (a use packet, an attack) is resolved against it, so the action never
 *       waits for a smooth turn to finish. This is the contract every caller already relies on.</li>
 *   <li><b>Camera angle</b> — when {@code show} is on, the live view walks towards the same target at
 *       {@link #visualSpeed} degrees per tick, holds while the module keeps requesting, then walks back to where the
 *       player was looking. That is what makes the turn visible in third person without snapping the head.</li>
 * </ul>
 *
 * <p>The camera step is deliberately shaped like the turn BlockFly and KillAura do: one bounded step per tick,
 * head yaw kept in sync, and no instant jumps except the packet itself.</p>
 */
public final class Rotations {

    private static final Minecraft mc = Minecraft.getInstance();
    private static final Random RANDOM = new Random();

    /** Default for {@code show} when the caller does not pass it. Modules expose their own Visual toggle. */
    public static boolean visual = false;

    /** How long the camera keeps the requested angle after the last request, before walking back. */
    public static long visualHoldMs = 300L;

    /** Camera turn rate, degrees per tick. 30 is roughly a fast human flick; 45 is a snap. */
    public static float visualSpeed = 30.0F;

    /** Adds a sub-degree wobble to the camera so the turn does not look machine-perfect. */
    public static boolean jitter = false;

    // camera state
    private static float savedYaw;
    private static float savedPitch;
    private static float setYaw;
    private static float setPitch;
    private static float visYaw;
    private static float visPitch;
    private static boolean saved;
    private static long visualHoldUntil;
    private static long lastTickAt;

    // server state
    private static float serverYaw;
    private static float serverPitch;
    private static boolean hasServerRotation;

    private Rotations() {
    }

    // ------------------------------------------------------------------ maths

    public static float[] toRotation(Vector3d from, Vector3d to) {
        double deltaX = to.x - from.x;
        double deltaY = to.y - from.y;
        double deltaZ = to.z - from.z;
        double horizontal = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);

        float yaw = (float) (Math.atan2(deltaZ, deltaX) * (180.0D / Math.PI)) - 90.0F;
        float pitch = (float) (-(Math.atan2(deltaY, horizontal) * (180.0D / Math.PI)));
        return new float[]{MathHelper.wrapDegrees(yaw), MathHelper.clamp(pitch, -90.0F, 90.0F)};
    }

    public static float[] toRotation(BlockPos pos, Direction face) {
        return toRotation(eye(), hitVec(pos, face));
    }

    public static float[] toRotation(Vector3d target) {
        return toRotation(eye(), target);
    }

    // ------------------------------------------------------------------ aiming

    public static void look(Vector3d target) {
        look(target, visual);
    }

    public static void look(Vector3d target, boolean show) {
        if (mc.player == null) {
            return;
        }
        float[] rotation = toRotation(target);
        look(rotation[0], rotation[1], show);
    }

    public static void look(BlockPos pos, Direction face) {
        look(pos, face, visual);
    }

    public static void look(BlockPos pos, Direction face, boolean show) {
        if (mc.player == null) {
            return;
        }
        float[] rotation = toRotation(pos, face);
        look(rotation[0], rotation[1], show);
    }

    public static void look(float yaw, float pitch) {
        look(yaw, pitch, visual);
    }

    /**
     * Sends the server angle now and starts (or extends) the camera turn when {@code show} is on. The packet is
     * never smoothed: a dependent action must see the final angle on the very next byte.
     */
    public static void look(float yaw, float pitch, boolean show) {
        if (mc.player == null || mc.getConnection() == null) {
            return;
        }

        float wrappedYaw = MathHelper.wrapDegrees(yaw);
        float clampedPitch = MathHelper.clamp(pitch, -90.0F, 90.0F);
        mc.getConnection().sendPacket(
                new CPlayerPacket.RotationPacket(wrappedYaw, clampedPitch, mc.player.isOnGround()));
        serverYaw = wrappedYaw;
        serverPitch = clampedPitch;
        hasServerRotation = true;

        if (show) {
            if (!saved) {
                savedYaw = mc.player.rotationYaw;
                savedPitch = mc.player.rotationPitch;
                visYaw = savedYaw;
                visPitch = savedPitch;
                saved = true;
            }
            setYaw = wrappedYaw;
            setPitch = clampedPitch;
            visualHoldUntil = System.currentTimeMillis() + visualHoldMs;
        }
    }

    /**
     * Advances the visible camera by one bounded step. Driven once per client tick by {@link Ticker}; the
     * {@code 4 ms} guard makes the module-side calls that some travellers still make harmless.
     */
    public static void tickVisual() {
        long now = System.currentTimeMillis();
        if (now - lastTickAt < 4L) {
            return;
        }
        lastTickAt = now;

        if (!saved) {
            return;
        }
        if (mc.player == null) {
            saved = false;
            return;
        }

        boolean holding = now < visualHoldUntil;
        float goalYaw = holding ? setYaw : savedYaw;
        float goalPitch = holding ? setPitch : savedPitch;

        float yawDiff = MathHelper.wrapDegrees(goalYaw - visYaw);
        float pitchDiff = goalPitch - visPitch;
        float step = Math.max(0.5F, visualSpeed);

        visYaw = MathHelper.wrapDegrees(visYaw + MathHelper.clamp(yawDiff, -step, step));
        visPitch = MathHelper.clamp(visPitch + MathHelper.clamp(pitchDiff, -step, step), -90.0F, 90.0F);
        if (jitter && holding) {
            visYaw = MathHelper.wrapDegrees(visYaw + (RANDOM.nextFloat() - 0.5F) * 0.8F);
        }

        mc.player.rotationYaw = visYaw;
        mc.player.rotationPitch = visPitch;
        mc.player.rotationYawHead = visYaw;

        if (!holding
                && Math.abs(MathHelper.wrapDegrees(savedYaw - visYaw)) < 1.0F
                && Math.abs(savedPitch - visPitch) < 1.0F) {
            mc.player.rotationYaw = savedYaw;
            mc.player.rotationPitch = savedPitch;
            mc.player.rotationYawHead = savedYaw;
            saved = false;
        }
    }

    // ------------------------------------------------------------------ server-side view

    public static float getServerYaw() {
        return hasServerRotation ? serverYaw : liveYaw();
    }

    public static float getServerPitch() {
        return hasServerRotation ? serverPitch : livePitch();
    }

    public static boolean hasServerRotation() {
        return hasServerRotation;
    }

    /** True while the camera is being driven towards a requested angle. */
    public static boolean isVisualActive() {
        return saved;
    }

    /** Call on disconnect so the next server never inherits a stale "last sent" angle. */
    public static void reset() {
        hasServerRotation = false;
        serverYaw = 0.0F;
        serverPitch = 0.0F;
        saved = false;
        lastTickAt = 0L;
        visualHoldUntil = 0L;
    }

    // ------------------------------------------------------------------ helpers

    private static Vector3d eye() {
        return mc.player.getEyePosition(1.0F);
    }

    private static Vector3d hitVec(BlockPos pos, Direction face) {
        return new Vector3d(
                pos.getX() + 0.5D + face.getDirectionVec().getX() * 0.5D,
                pos.getY() + 0.5D + face.getDirectionVec().getY() * 0.5D,
                pos.getZ() + 0.5D + face.getDirectionVec().getZ() * 0.5D);
    }

    private static float liveYaw() {
        return mc.player == null ? 0.0F : mc.player.rotationYaw;
    }

    private static float livePitch() {
        return mc.player == null ? 0.0F : mc.player.rotationPitch;
    }

    /** Registered by ModuleManager so the camera turns even when no combat module is updating. */
    public static final class Ticker {
        @EventTarget
        public void onUpdate(EventUpdate event) {
            Rotations.tickVisual();
        }
    }
}
