package com.mentalfrostbyte.jello.util.game.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.util.game.player.Rotations;
import com.mentalfrostbyte.jello.util.game.world.BlockPlace;
import com.mentalfrostbyte.jello.util.system.math.counter.Chronometer;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Combat helpers shared by the crystal and trap modules: enemy selection, crystal attacking and short-term
 * position prediction.
 *
 * <p>The prediction here is the light one the reference client uses: the straight XZ velocity extrapolation of
 * the last tick, clamped by nothing. When a module wants "the crystal that will hit after I move", it composes
 * this with {@link ExplosionDamage}.</p>
 */
public final class CombatUtil {

    private static final Minecraft mc = Minecraft.getInstance();

    /** When true, {@link ExplosionDamage} treats terrain under the blast threshold as destroyed. */
    public static boolean terrainIgnore = false;

    /** Shared gate so several modules do not double-click the same crystal in one tick. */
    private static final Chronometer breakTimer = new Chronometer();

    /** Minimum milliseconds between two crystal attacks. Modules may overwrite it. */
    public static long attackDelayMs = 50;

    private CombatUtil() {
    }

    // ------------------------------------------------------------------ enemies

    public static List<PlayerEntity> getEnemies(double range) {
        List<PlayerEntity> list = new ArrayList<PlayerEntity>();
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (isValid(player, range)) {
                list.add(player);
            }
        }
        return list;
    }

    public static PlayerEntity getClosestEnemy(double range) {
        PlayerEntity closest = null;
        for (PlayerEntity player : getEnemies(range)) {
            if (closest == null || mc.player.getDistanceSq(player) < mc.player.getDistanceSq(closest)) {
                closest = player;
            }
        }
        return closest;
    }

    public static boolean isValid(Entity entity, double range) {
        if (entity == null || !entity.isAlive() || entity == mc.player) {
            return false;
        }
        if (entity instanceof PlayerEntity && Client.getInstance().friendManager.isFriendPure(entity)) {
            return false;
        }
        return mc.player.getDistanceSq(entity) <= range * range;
    }

    // ------------------------------------------------------------------ attacking

    public static void attackCrystal(BlockPos pos, boolean rotate, boolean usingPause) {
        for (EnderCrystalEntity crystal : BlockPlace.getCrystals(pos)) {
            attackCrystal(crystal, rotate, usingPause);
            break;
        }
    }

    /**
     * Attacks one crystal: rotation packet first, then the {@code ATTACK} packet, then a swing.
     *
     * @param usingPause skip while the player has an item in use, so eating / drinking is not interrupted
     */
    public static void attackCrystal(Entity crystal, boolean rotate, boolean usingPause) {
        if (crystal == null || mc.getConnection() == null) {
            return;
        }
        if (usingPause && mc.player.isHandActive()) {
            return;
        }
        if (!breakTimer.hasPassed(attackDelayMs)) {
            return;
        }
        breakTimer.reset();

        if (rotate) {
            Rotations.look(new Vector3d(crystal.getPosX(), crystal.getPosY() + 0.25D, crystal.getPosZ()));
        }
        mc.playerController.attackEntity(mc.player, crystal);
        mc.player.resetCooldown();
        mc.player.swingArm(Hand.MAIN_HAND);
    }

    // ------------------------------------------------------------------ prediction

    /** Position of {@code entity} extrapolated {@code ticks} ticks along its last-tick XZ velocity. */
    public static Vector3d getEntityPosVec(Entity entity, int ticks) {
        if (ticks <= 0) {
            return entity.getPositionVec();
        }
        return entity.getPositionVec().add(getMotionVec(entity, ticks));
    }

    /** Straight XZ drift over {@code ticks} ticks from the entity's last-tick delta. */
    public static Vector3d getMotionVec(Entity entity, float ticks) {
        double deltaX = entity.getPosX() - entity.lastTickPosX;
        double deltaZ = entity.getPosZ() - entity.lastTickPosZ;
        return new Vector3d(deltaX * ticks, 0.0D, deltaZ * ticks);
    }

    /** Whether the entity box shifted by {@code offset} would land inside a solid block (for step verification). */
    public static boolean collidesAt(Entity entity, Vector3d offset) {
        Vector3d centre = entity.getPositionVec().add(offset);
        return mc.world.getBlockState(new BlockPos(centre.x, entity.getPosY(), centre.z)).getMaterial().isSolid();
    }
}
