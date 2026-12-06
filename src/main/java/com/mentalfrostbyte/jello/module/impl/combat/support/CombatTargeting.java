/*
 * Adapted from LiquidBounce TargetTracker.kt, ModuleKillAura.kt and raytraceBox.
 * Copyright (c) 2015-2026 CCBlueX. Licensed under GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat.support;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.impl.combat.Teams;
import com.mentalfrostbyte.jello.module.impl.player.Blink;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import com.mentalfrostbyte.jello.util.game.world.EntityUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.item.ArmorStandEntity;
import net.minecraft.entity.merchant.villager.VillagerEntity;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Shared selection and hit validation. All methods are called on the game thread. */
public final class CombatTargeting {
    private static final Minecraft mc = Minecraft.getInstance();
    private CombatTargeting() { }

    public static boolean flag(Module module, String key, boolean fallback) {
        return module.settingMap.containsKey(key) ? module.getBooleanValueFromSettingName(key) : fallback;
    }

    public static double number(Module module, String key, double fallback) {
        if (!module.settingMap.containsKey(key)) return fallback;
        double value = module.getNumberValueBySettingName(key);
        return Double.isFinite(value) ? value : fallback;
    }

    public static boolean valid(Module module, Entity entity, double range) {
        if (mc.player == null || mc.world == null || !(entity instanceof LivingEntity living)
                || entity == mc.player || entity == Blink.clientPlayerEntity || entity.removed
                || entity.world != mc.world || !living.isAlive() || living.getHealth() <= 0
                || entity instanceof ArmorStandEntity || entity.isSpectator() || entity.isInvulnerable()
                || !mc.player.canAttack(living) || entity == mc.player.getRidingEntity()
                || mc.world.getEntityByID(entity.getEntityId()) != entity
                || !Double.isFinite(range) || range < 0 || distanceSquared(entity) > range * range) {
            return false;
        }
        Client client = Client.getInstance();
        if (client.friendManager != null && client.friendManager.isFriendPure(entity)) return false;
        if (!flag(module, "Invisible", true) && entity.isInvisible()) return false;
        if (living.hurtTime > number(module, "Hurt Time", 10)) return false;
        if (entity instanceof PlayerEntity player) {
            if (!flag(module, "Players", true)) return false;
            if (flag(module, "Anti-Bot", true) && client.botManager != null && client.botManager.isBot(entity)) return false;
            // Legacy BowAimbot's Teams switch means "target teammates".
            if (!flag(module, "Teams", false) && Teams.isTeammate(player)) return false;
        } else if (module.settingMap.containsKey("Animals/Monsters")) {
            if (!flag(module, "Animals/Monsters", false)) return false;
        } else if (entity instanceof IMob) {
            if (!flag(module, "Monsters", false)) return false;
        } else if (entity instanceof AnimalEntity || entity instanceof VillagerEntity) {
            if (!flag(module, "Animals", false)) return false;
        } else {
            return false;
        }
        // KillAura uses a full cone angle; other modules retain their crosshair-angle settings.
        boolean fullAngleFov = module instanceof KillAura;
        double maxFov = fullAngleFov ? 360 : 180;
        double fov = CombatMath.clamp(number(module, "FOV", maxFov), 0, maxFov);
        return fov >= maxFov || angle(entity) <= (fullAngleFov ? fov * 0.5 : fov);
    }

    public static List<LivingEntity> collect(Module module, double range, String priority, Entity previous) {
        List<LivingEntity> targets = new ArrayList<>();
        if (mc.world == null || mc.player == null) return targets;
        for (Entity entity : EntityUtil.getEntitesInWorld(candidate -> true)) {
            if (valid(module, entity, range)) targets.add((LivingEntity) entity);
        }
        Comparator<LivingEntity> comparator = switch (priority == null ? "Range" : priority) {
            case "Health" -> Comparator.comparingDouble(entity -> entity.getHealth() + entity.getAbsorptionAmount());
            case "Angle", "Direction" -> Comparator.comparingDouble(CombatTargeting::angle);
            case "Armor" -> Comparator.comparingInt(LivingEntity::getTotalArmorValue);
            case "HurtTime" -> Comparator.comparingInt(entity -> entity.hurtTime);
            case "Prev Range" -> Comparator.comparingInt(entity -> entity == previous ? 0 : 1);
            default -> Comparator.comparingDouble(CombatTargeting::distanceSquared);
        };
        // Stable tie breakers prevent targets flickering when scores are equal.
        targets.sort(comparator.thenComparingDouble(CombatTargeting::distanceSquared)
                .thenComparingInt(Entity::getEntityId));
        return targets;
    }

    public static double distanceSquared(Entity entity) {
        if (mc.player == null) return Double.POSITIVE_INFINITY;
        return distanceSquared(mc.player.getEyePosition(1), entity.getBoundingBox());
    }

    public static double distanceSquared(Vector3d eyes, AxisAlignedBB box) {
        return CombatMath.boxedDistanceSquared(eyes.x, eyes.y, eyes.z,
                box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }

    public static Rotation lookingAt(Vector3d eyes, Vector3d point) {
        Vector3d delta = point.subtract(eyes);
        return new Rotation((float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90),
                (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
    }

    public static Vector3d direction(Rotation rotation) {
        double yaw = Math.toRadians(rotation.yaw);
        double pitch = Math.toRadians(rotation.pitch);
        double horizontal = Math.cos(pitch);
        return new Vector3d(-Math.sin(yaw) * horizontal, -Math.sin(pitch), Math.cos(yaw) * horizontal);
    }

    public static double angle(Entity entity) {
        Rotation rotation = lookingAt(mc.player.getEyePosition(1), entity.getBoundingBox().getCenter());
        return Math.hypot(CombatMath.wrap(rotation.yaw - mc.player.rotationYaw), rotation.pitch - mc.player.rotationPitch);
    }

    /** Chooses a reachable point with the smallest turn, rather than always aiming at the head. */
    public static Aim findAim(Entity entity, double range, double wallsRange, Rotation reference) {
        if (mc.player == null || mc.world == null || entity == null) return null;
        Vector3d eyes = mc.player.getEyePosition(1);
        AxisAlignedBB box = entity.getBoundingBox();
        Vector3d nearest = new Vector3d(CombatMath.clamp(eyes.x, box.minX + 0.02, box.maxX - 0.02),
                CombatMath.clamp(eyes.y, box.minY + 0.02, box.maxY - 0.02),
                CombatMath.clamp(eyes.z, box.minZ + 0.02, box.maxZ - 0.02));
        List<Vector3d> points = new ArrayList<>();
        points.add(nearest);
        points.add(box.getCenter());
        for (double x : new double[]{0.15, 0.5, 0.85}) {
            for (double y : new double[]{0.15, 0.5, 0.85}) {
                for (double z : new double[]{0.15, 0.5, 0.85}) {
                    points.add(new Vector3d(box.minX + box.getXSize() * x,
                            box.minY + box.getYSize() * y, box.minZ + box.getZSize() * z));
                }
            }
        }
        points.sort(Comparator.comparingDouble(point -> {
            Rotation rotation = lookingAt(eyes, point);
            return Math.hypot(CombatMath.wrap(rotation.yaw - reference.yaw), rotation.pitch - reference.pitch);
        }));
        for (Vector3d point : points) {
            Rotation rotation = lookingAt(eyes, point);
            Vector3d hit = hit(entity, rotation, range, wallsRange, false);
            if (hit != null) return new Aim(rotation, hit);
        }
        return null;
    }

    /** Validates the actual ray, its hit distance, block occlusion and optionally intervening entities. */
    public static Vector3d hit(Entity entity, Rotation rotation, double range, double wallsRange, boolean checkEntities) {
        if (mc.player == null || mc.world == null || entity == null || !entity.isAlive()) return null;
        Vector3d eyes = mc.player.getEyePosition(1);
        Vector3d end = eyes.add(direction(rotation).scale(range));
        AxisAlignedBB targetBox = entity.getBoundingBox();
        Vector3d point = targetBox.contains(eyes) ? eyes : targetBox.rayTrace(eyes, end).orElse(null);
        if (point == null) return null;
        double distance = eyes.squareDistanceTo(point);
        if (distance > range * range + 1.0E-7) return null;
        RayTraceResult block = mc.world.rayTraceBlocks(new RayTraceContext(eyes, point,
                RayTraceContext.BlockMode.COLLIDER, RayTraceContext.FluidMode.NONE, mc.player));
        if (block.getType() != RayTraceResult.Type.MISS
                && eyes.squareDistanceTo(block.getHitVec()) + 1.0E-7 < distance
                && distance > wallsRange * wallsRange + 1.0E-7) return null;
        if (checkEntities) {
            AxisAlignedBB search = mc.player.getBoundingBox().expand(end.subtract(eyes)).grow(1);
            for (Entity other : mc.world.getEntitiesInAABBexcluding(mc.player, search,
                    candidate -> !candidate.isSpectator() && candidate.canBeCollidedWith())) {
                if (other == entity || other == mc.player.getRidingEntity()) continue;
                AxisAlignedBB otherBox = other.getBoundingBox().grow(other.getCollisionBorderSize());
                Vector3d otherHit = otherBox.contains(eyes) ? eyes : otherBox.rayTrace(eyes, point).orElse(null);
                if (otherHit != null && eyes.squareDistanceTo(otherHit) + 1.0E-7 < distance) return null;
            }
        }
        return point;
    }

    public record Aim(Rotation rotation, Vector3d point) { }
}
