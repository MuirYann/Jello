/*
 * Target/trajectory flow adapted from LiquidBounce AutoBowAimbotFeature and
 * SituationalProjectileAngleCalculator.VerifyHitResult. CCBlueX 2015-2026.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * The discrete solver uses this client's Minecraft 1.16 arrow physics.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatMath;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatTargeting;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.BowItem;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;

public class BowAimbot extends Module {
    private Entity target;

    public BowAimbot() {
        super(ModuleCategory.COMBAT, "BowAimbot", "Projectile targeting with 1.16 arrow trajectory validation");
        registerSetting(new ModeSetting("Sort mode", "Target priority", 0, "Angle", "Range"));
        registerSetting(new NumberSetting<>("Range", "Maximum target box distance", 70F, 5F, 100F, 1F));
        registerSetting(new NumberSetting<>("FOV", "Maximum crosshair angle", 180F, 1F, 180F, 1F));
        registerSetting(new BooleanSetting("Silent", "Server view rotations", false));
        registerSetting(new BooleanSetting("Teams", "Allow targeting teammates", false));
        registerSetting(new BooleanSetting("Players", "Target players", true));
        registerSetting(new BooleanSetting("Animals/Monsters", "Target other living entities", false));
        registerSetting(new BooleanSetting("Anti-Bot", "Ignore detected bots", true));
        registerSetting(new BooleanSetting("Invisible", "Target invisible entities", true));
        registerSetting(new BooleanSetting("Prediction", "Lead target movement for at most 20 ticks", true));
        registerSetting(new BooleanSetting("Through walls", "Allow trajectories through blocks", false));
    }

    @Override public void onDisable() { target = null; }
    @EventTarget public void onWorld(EventLoadWorld event) { target = null; }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!isEnabled() || !event.isPre()) return;
        target = null;
        if (mc.player == null || mc.world == null || mc.currentScreen != null || !mc.player.isAlive()
                || mc.player.isSpectator() || KillAura.targetEntity != null || !mc.player.isHandActive()
                || !(mc.player.getActiveItemStack().getItem() instanceof BowItem)) return;
        double speed = CombatMath.bowSpeed(mc.player.getItemInUseMaxCount());
        if (speed < 0.1) return;
        Vector3d eyes = mc.player.getEyePosition(1).add(0, -0.1, 0);
        Vector3d playerMotion = mc.player.getMotion();
        Vector3d inherited = new Vector3d(playerMotion.x, mc.player.isOnGround() ? 0 : playerMotion.y, playerMotion.z);
        for (Entity entity : validEntity(getNumberValueBySettingName("Range"))) {
            Vector3d center = entity.getBoundingBox().getCenter();
            Vector3d relative = center.subtract(eyes);
            Vector3d velocity = new Vector3d(CombatMath.clamp(entity.getPosX() - entity.lastTickPosX, -1.5, 1.5),
                    CombatMath.clamp(entity.getPosY() - entity.lastTickPosY, -1.5, 1.5),
                    CombatMath.clamp(entity.getPosZ() - entity.lastTickPosZ, -1.5, 1.5));
            double[] solution = CombatMath.bowIntercept(relative.x, relative.y, relative.z,
                    velocity.x, velocity.y, velocity.z, inherited.x, inherited.y, inherited.z,
                    speed, getBooleanValueFromSettingName("Prediction"));
            if (solution == null) continue;
            Rotation rotation = new Rotation((float) solution[0], (float) solution[1]);
            if (!verifyTrajectory(entity, eyes, rotation, speed, inherited, velocity, solution[2])) continue;
            target = entity;
            event.setYaw(rotation.yaw);
            event.setPitch(rotation.pitch);
            if (!getBooleanValueFromSettingName("Silent")) {
                mc.player.rotationYaw = rotation.yaw;
                mc.player.rotationPitch = rotation.pitch;
            }
            return;
        }
    }

    private boolean verifyTrajectory(Entity entity, Vector3d start, Rotation rotation, double speed,
                                     Vector3d inherited, Vector3d targetVelocity, double flightTicks) {
        Vector3d position = start;
        Vector3d velocity = CombatTargeting.direction(rotation).scale(speed).add(inherited);
        boolean predict = getBooleanValueFromSettingName("Prediction");
        for (int tick = 0; tick < Math.min(164, Math.ceil(flightTicks) + 3); tick++) {
            Vector3d next = position.add(velocity);
            // The solver models air drag. Reject water instead of reporting a false hit.
            if (mc.world.getFluidState(new net.minecraft.util.math.BlockPos(next)).isTagged(net.minecraft.tags.FluidTags.WATER)) return false;
            double lead = predict ? Math.min(tick + 0.5, 20) : 0;
            AxisAlignedBB box = entity.getBoundingBox().offset(targetVelocity.scale(lead)).grow(0.1);
            Vector3d hit = box.contains(position) ? position : box.rayTrace(position, next).orElse(null);
            RayTraceResult block = mc.world.rayTraceBlocks(new RayTraceContext(position, next,
                    RayTraceContext.BlockMode.COLLIDER, RayTraceContext.FluidMode.NONE, mc.player));
            if (!getBooleanValueFromSettingName("Through walls") && block.getType() != RayTraceResult.Type.MISS
                    && (hit == null || position.squareDistanceTo(block.getHitVec()) < position.squareDistanceTo(hit))) return false;
            Vector3d limit = hit == null ? next : hit;
            double targetDistance = hit == null ? Double.POSITIVE_INFINITY : position.squareDistanceTo(hit);
            for (Entity other : mc.world.getEntitiesInAABBexcluding(mc.player,
                    new AxisAlignedBB(position, next).grow(0.3), candidate -> candidate != entity
                            && !candidate.isSpectator() && candidate.canBeCollidedWith())) {
                AxisAlignedBB otherBox = other.getBoundingBox().grow(0.3);
                Vector3d otherHit = otherBox.contains(position) ? position : otherBox.rayTrace(position, limit).orElse(null);
                if (otherHit != null && position.squareDistanceTo(otherHit) <= targetDistance + 1.0E-7) return false;
            }
            if (hit != null) return true;
            position = next;
            velocity = velocity.scale(0.99).add(0, -0.05, 0);
        }
        return false;
    }

    public List<Entity> validEntity(float range) {
        List<Entity> result = new ArrayList<>();
        for (LivingEntity entity : CombatTargeting.collect(this, range, getStringSettingValueByName("Sort mode"), target)) result.add(entity);
        return result;
    }
}
