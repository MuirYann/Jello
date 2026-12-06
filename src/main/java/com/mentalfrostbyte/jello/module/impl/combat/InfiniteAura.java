/*
 * Engagement/target/click flow adapted from LiquidBounce tpaura/ModuleTpAura.kt.
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 * Uses the existing bounded 1.16 pathfinder instead of the 26.3 agent library.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.killaura.AttackClock;
import com.mentalfrostbyte.jello.module.impl.combat.killaura.TimedEntity;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatActions;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatTargeting;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import com.mentalfrostbyte.jello.util.game.world.pathing.PathFinder;
import com.mentalfrostbyte.jello.util.system.math.vector.Vector3d;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class InfiniteAura extends Module {
    private final AttackClock clicker = new AttackClock();
    private List<Vector3d> renderPath = List.of();
    private int nextTarget;
    private int lastAttemptTick = Integer.MIN_VALUE;

    public InfiniteAura() {
        super(ModuleCategory.COMBAT, "InfiniteAura", "Bounded teleport engagement with an exact return route");
        registerSetting(new NumberSetting<>("Range", "Maximum scan distance", 30F, 6F, 100F, 1F));
        registerSetting(new NumberSetting<>("Attack Range", "Hit reach at the route destination", 3F, 1F, 6F, 0.1F));
        registerSetting(new NumberSetting<>("CPS", "Maximum engagement rate", 8F, 1F, 20F, 1F));
        registerSetting(new NumberSetting<>("Targets", "Cycle through this many closest targets", 4F, 1F, 10F, 1F));
        registerSetting(new BooleanSetting("Pathfind", "Find a collision-free route instead of a direct teleport", true));
        registerSetting(new BooleanSetting("Players", "Target players", true));
        registerSetting(new BooleanSetting("Animals/Monsters", "Target other living entities", false));
        registerSetting(new BooleanSetting("Anti-Bot", "Ignore detected bots", true));
        registerSetting(new BooleanSetting("Invisible", "Target invisible entities", true));
        registerSetting(new BooleanSetting("No Swing", "Omit swing", false));
    }

    public static Minecraft getMinecraft() { return mc; }
    @Override public void onEnable() { reset(); }
    @Override public void onDisable() { reset(); }
    @EventTarget public void onWorld(EventLoadWorld event) { reset(); }
    private void reset() { clicker.reset(); renderPath = List.of(); nextTarget = 0; lastAttemptTick = Integer.MIN_VALUE; }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || mc.currentScreen != null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.player.isPassenger() || KillAura.targetEntity != null) {
            reset();
            return;
        }
        List<TimedEntity> candidates = getTimedEntities(getNumberValueBySettingName("Range"));
        if (candidates.isEmpty()) { reset(); return; }
        if (!clicker.isReady(System.nanoTime()) || lastAttemptTick == mc.player.ticksExisted) return;
        lastAttemptTick = mc.player.ticksExisted;
        int count = Math.min(candidates.size(), Math.max(1, (int) getNumberValueBySettingName("Targets")));
        Entity target = candidates.get(Math.floorMod(nextTarget++, count)).getEntity();
        // Never spawn a thread which traverses live world/chunk/entity state.
        engage(target);
        double cps = Math.max(1, Math.min(20, CombatTargeting.number(this, "CPS", 8)));
        clicker.consume(System.nanoTime(), Math.round(1_000_000_000D / cps));
    }

    private void engage(Entity target) {
        var player = mc.player;
        var world = mc.world;
        var connection = mc.getConnection();
        net.minecraft.util.math.vector.Vector3d origin = player.getPositionVec();
        double reach = Math.max(1, Math.min(6, getNumberValueBySettingName("Attack Range")));
        List<Vector3d> route = new ArrayList<>();
        if (CombatTargeting.distanceSquared(target) > reach * reach) {
            Vector3d start = new Vector3d(origin.x, origin.y, origin.z);
            Vector3d goal = new Vector3d(target.getPosX(), target.getPosY(), target.getPosZ());
            if (getBooleanValueFromSettingName("Pathfind")) {
                PathFinder finder = new PathFinder(start, goal);
                finder.method32446(80, 2);
                for (Vector3d node : finder.method32444()) route.add(node.method29879(0.5, 0, 0.5));
            } else {
                net.minecraft.util.math.vector.Vector3d away = origin.subtract(target.getPositionVec());
                double horizontal = Math.hypot(away.x, away.z);
                double x = target.getPosX() + (horizontal < 1.0E-6 ? 0 : away.x / horizontal * 1.5);
                double z = target.getPosZ() + (horizontal < 1.0E-6 ? 1.5 : away.z / horizontal * 1.5);
                route.add(new Vector3d(x, target.getPosY(), z));
            }
            // The fallback search can return a partial path. Never attack from an unverified endpoint.
            if (route.isEmpty() || route.size() > 30) { renderPath = List.of(); return; }
        }
        Vector3d endpoint = route.isEmpty() ? new Vector3d(origin.x, origin.y, origin.z) : route.get(route.size() - 1);
        net.minecraft.util.math.vector.Vector3d feet = new net.minecraft.util.math.vector.Vector3d(endpoint.getX(), endpoint.getY(), endpoint.getZ());
        AxisAlignedBB standing = player.getBoundingBox().offset(feet.subtract(origin));
        if (world.getCollisionShapes(player, standing).findAny().isPresent()) return;
        net.minecraft.util.math.vector.Vector3d eyes = feet.add(0, player.getEyeHeight(), 0);
        net.minecraft.util.math.vector.Vector3d aim = target.getBoundingBox().getCenter();
        Rotation rotation = CombatTargeting.lookingAt(eyes, aim);
        net.minecraft.util.math.vector.Vector3d hit = target.getBoundingBox().contains(eyes) ? eyes
                : target.getBoundingBox().rayTrace(eyes, eyes.add(CombatTargeting.direction(rotation).scale(reach))).orElse(null);
        if (hit == null) return;
        RayTraceResult block = world.rayTraceBlocks(new RayTraceContext(eyes, hit,
                RayTraceContext.BlockMode.COLLIDER, RayTraceContext.FluidMode.NONE, player));
        if (block.getType() != RayTraceResult.Type.MISS && eyes.squareDistanceTo(block.getHitVec()) + 1.0E-7 < eyes.squareDistanceTo(hit)) return;
        renderPath = List.copyOf(route);
        int sent = 0;
        try {
            for (Vector3d step : route) {
                if (!isEnabled() || mc.world != world || mc.player != player || mc.getConnection() != connection) return;
                connection.sendPacket(new CPlayerPacket.PositionPacket(step.getX(), step.getY(), step.getZ(), false));
                sent++;
            }
            if (isEnabled() && CombatTargeting.valid(this, target, getNumberValueBySettingName("Range"))) {
                connection.sendPacket(new CPlayerPacket.RotationPacket(rotation.yaw, rotation.pitch, false));
                CombatActions.attack(target, !getBooleanValueFromSettingName("No Swing"));
            }
        } finally {
            if (mc.world == world && mc.player == player && mc.getConnection() == connection) {
                for (int index = sent - 2; index >= 0; index--) {
                    Vector3d step = route.get(index);
                    connection.sendPacket(new CPlayerPacket.PositionPacket(step.getX(), step.getY(), step.getZ(), false));
                }
                // Return to the exact original coordinates, including the original view and ground state.
                connection.sendPacket(new CPlayerPacket.PositionRotationPacket(origin.x, origin.y, origin.z,
                        player.rotationYaw, player.rotationPitch, player.isOnGround()));
            }
        }
    }

    /** Compatibility method retained for scripts; execution remains on the caller's game thread. */
    public void moveToThingy(List<Vector3d> steps, boolean ignoredCriticals) {
        if (mc.getConnection() == null || steps.size() > 30) return;
        for (Vector3d pos : steps) mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(pos.getX(), pos.getY(), pos.getZ(), false));
    }

    public List<TimedEntity> getTimedEntities(float range) {
        List<TimedEntity> result = new ArrayList<>();
        for (Entity entity : CombatTargeting.collect(this, range, "Range", null)) result.add(new TimedEntity(entity));
        return result;
    }
    public boolean hasSword() { return false; }
    @Override public boolean isEnabled2() { return false; }

    @EventTarget
    public void onRender(EventRender3D event) {
        if (!isEnabled() || renderPath.isEmpty() || mc.player == null) return;
        var camera = mc.gameRenderer.getActiveRenderInfo().getPos();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1, 1, 1, 0.8F);
            GL11.glLineWidth(1.4F);
            GL11.glBegin(GL11.GL_LINE_STRIP);
            for (Vector3d pos : renderPath) GL11.glVertex3d(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
            GL11.glEnd();
        } finally { GL11.glPopAttrib(); }
    }
}
