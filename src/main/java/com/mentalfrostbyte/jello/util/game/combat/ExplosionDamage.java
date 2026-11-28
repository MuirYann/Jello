package com.mentalfrostbyte.jello.util.game.combat;

import net.minecraft.block.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.attributes.Attributes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Effects;
import net.minecraft.util.CombatRules;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.Explosion;

/**
 * Client-side replica of the 1.16.5 explosion damage pipeline.
 *
 * <p>Order matches {@code LivingEntity#damageEntity}: armor -> resistance -> protection enchant -> absorption.
 * Unlike 1.8, 1.16.5 does not scale explosion damage by difficulty and truncates the value to an int before
 * {@code attackEntityFrom}. Both details are reproduced here on purpose.</p>
 */
public final class ExplosionDamage {

    private static final Minecraft mc = Minecraft.getInstance();

    /** Vanilla explosion strength of an end crystal. */
    public static final float CRYSTAL_POWER = 6.0F;
    /** Vanilla explosion strength of a respawn anchor. */
    public static final float ANCHOR_POWER = 5.0F;
    /** Vanilla explosion strength of a bed outside the nether. */
    public static final float BED_POWER = 5.0F;

    /**
     * Blocks below this blast resistance are assumed to be removed by the blast itself, so they are not counted
     * as cover. Obsidian sits at 1200 in this workspace, bedrock is practically infinite.
     */
    public static final float TERRAIN_THRESHOLD = 600.0F;

    private ExplosionDamage() {
    }

    // ------------------------------------------------------------------ crystal / anchor / bed

    public static float crystal(BlockPos crystalPos, LivingEntity entity, boolean ignoreTerrain) {
        return crystal(center(crystalPos), entity, ignoreTerrain);
    }

    public static float crystal(Vector3d crystalPos, LivingEntity entity, boolean ignoreTerrain) {
        return calculate(crystalPos, entity, CRYSTAL_POWER, ignoreTerrain, false);
    }

    /** Damage of an anchor at {@code anchorPos}, with the anchor block itself treated as already gone. */
    public static float anchor(BlockPos anchorPos, LivingEntity entity) {
        return calculate(center(anchorPos), entity, ANCHOR_POWER, true, false);
    }

    public static float bed(BlockPos bedPos, LivingEntity entity) {
        return calculate(center(bedPos), entity, BED_POWER, true, false);
    }

    // ------------------------------------------------------------------ core

    /**
     * @param ignoreTerrain skip cover blocks that the explosion would destroy (blast resistance below
     *                      {@link #TERRAIN_THRESHOLD}); this is what most crystal auras want
     * @param fast          sample only the eight corners plus the center instead of the vanilla box grid;
     *                      much cheaper, use it while ranking candidates and confirm with {@code fast = false}
     */
    public static float calculate(Vector3d source, LivingEntity entity, float power, boolean ignoreTerrain, boolean fast) {
        return calculate(source, entity, power, ignoreTerrain, fast, entity.getBoundingBox(), entity.getPositionVec());
    }

    /**
     * Damage against a hypothetical pose: {@code box} is where the entity is predicted to be when the blast
     * lands and {@code predictPos} is its centre of mass for the distance term. Use it for "crystal that hits
     * after the target moves".
     */
    public static float calculate(Vector3d source, LivingEntity entity, float power, boolean ignoreTerrain,
                                  boolean fast, AxisAlignedBB box, Vector3d predictPos) {
        if (entity == null || !entity.isAlive()) {
            return 0.0F;
        }
        if (entity instanceof PlayerEntity && ((PlayerEntity) entity).abilities.isCreativeMode) {
            return 0.0F;
        }
        if (box == null) {
            box = entity.getBoundingBox();
        }
        if (predictPos == null) {
            predictPos = entity.getPositionVec();
        }

        double range = (double) power * 2.0D;
        double distanceSq = source.squareDistanceTo(predictPos);
        if (distanceSq > range * range) {
            return 0.0F;
        }

        double exposure = ignoreTerrain
                ? exposureIgnoringTerrain(source, box, fast)
                : (double) Explosion.getBlockDensity(source, entity);

        double density = (1.0D - Math.sqrt(distanceSq) / range) * exposure;
        // Vanilla: (int)((d * d + d) / 2.0 * 7.0 * (power * 2) + 1.0)
        float raw = (float) ((int) ((density * density + density) / 2.0D * 7.0D * range + 1.0D));

        return reduce(entity, raw);
    }

    /** Vanilla reduction chain, in the order {@code LivingEntity#damageEntity} applies it. */
    public static float reduce(LivingEntity entity, float damage) {
        if (damage <= 0.0F) {
            return 0.0F;
        }

        float totalArmor = (float) entity.getTotalArmorValue();
        float toughness = (float) entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        float result = CombatRules.getDamageAfterAbsorb(damage, totalArmor, toughness);

        // Resistance: (25 - 5 * level) / 25, no cap in 1.16.5
        if (entity.isPotionActive(Effects.RESISTANCE)) {
            int level = (entity.getActivePotionEffect(Effects.RESISTANCE).getAmplifier() + 1) * 5;
            result = result * (float) (25 - level) / 25.0F;
        }

        int enchantModifier = explosionEnchantModifier(entity);
        if (enchantModifier > 0) {
            result = CombatRules.getDamageAfterMagicAbsorb(result, (float) enchantModifier);
        }

        return Math.max(result, 0.0F);
    }

    /**
     * Sum of protection levels and doubled blast protection levels across the armor.
     * Mirrors {@code EnchantmentHelper#getEnchantmentModifierDamage} for an explosion source.
     */
    private static int explosionEnchantModifier(LivingEntity entity) {
        int modifier = 0;
        for (ItemStack stack : entity.getArmorInventoryList()) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            modifier += EnchantmentHelper.getEnchantmentLevel(Enchantments.PROTECTION, stack);
            modifier += EnchantmentHelper.getEnchantmentLevel(Enchantments.BLAST_PROTECTION, stack) * 2;
        }
        return modifier;
    }

    // ------------------------------------------------------------------ exposure

    /**
     * Vanilla box grid (see {@code Explosion#getBlockDensity}) but only blocks above {@link #TERRAIN_THRESHOLD}
     * count as cover, which is the "terrain ignore" behaviour every crystal aura relies on.
     */
    private static double exposureIgnoringTerrain(Vector3d source, AxisAlignedBB box, boolean fast) {
        if (box == null) {
            return 0.0D;
        }

        if (fast) {
            int miss = 0;
            int total = 0;
            for (int x = 0; x <= 1; x++) {
                for (int y = 0; y <= 1; y++) {
                    for (int z = 0; z <= 1; z++) {
                        Vector3d sample = new Vector3d(
                                MathHelper.lerp((double) x, box.minX, box.maxX),
                                MathHelper.lerp((double) y, box.minY, box.maxY),
                                MathHelper.lerp((double) z, box.minZ, box.maxZ));
                        if (!isBlocked(sample, source)) {
                            miss++;
                        }
                        total++;
                    }
                }
            }
            return (double) miss / (double) total;
        }

        double stepX = 1.0D / ((box.maxX - box.minX) * 2.0D + 1.0D);
        double stepY = 1.0D / ((box.maxY - box.minY) * 2.0D + 1.0D);
        double stepZ = 1.0D / ((box.maxZ - box.minZ) * 2.0D + 1.0D);
        if (stepX < 0.0D || stepY < 0.0D || stepZ < 0.0D) {
            return 0.0D;
        }

        double offsetX = (1.0D - Math.floor(1.0D / stepX) * stepX) / 2.0D;
        double offsetZ = (1.0D - Math.floor(1.0D / stepZ) * stepZ) / 2.0D;

        int miss = 0;
        int total = 0;
        for (double fx = 0.0D; fx <= 1.0D; fx += stepX) {
            for (double fy = 0.0D; fy <= 1.0D; fy += stepY) {
                for (double fz = 0.0D; fz <= 1.0D; fz += stepZ) {
                    Vector3d sample = new Vector3d(
                            MathHelper.lerp(fx, box.minX, box.maxX) + offsetX,
                            MathHelper.lerp(fy, box.minY, box.maxY),
                            MathHelper.lerp(fz, box.minZ, box.maxZ) + offsetZ);
                    if (!isBlocked(sample, source)) {
                        miss++;
                    }
                    total++;
                }
            }
        }
        return total == 0 ? 0.0D : (double) miss / (double) total;
    }

    /** Walks the segment once and stops at the first block that the blast cannot destroy. */
    private static boolean isBlocked(Vector3d start, Vector3d end) {
        Vector3d delta = end.subtract(start);
        double length = delta.length();
        if (length < 1.0E-6D) {
            return false;
        }
        Vector3d direction = delta.scale(1.0D / length);

        BlockPos previous = null;
        for (double travelled = 0.0D; travelled <= length; travelled += 0.2D) {
            Vector3d point = start.add(direction.scale(travelled));
            BlockPos pos = new BlockPos(point.x, point.y, point.z);
            if (pos.equals(previous)) {
                continue;
            }
            previous = pos;

            BlockState state = mc.world.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            if (state.getBlock().getExplosionResistance() < TERRAIN_THRESHOLD) {
                continue;
            }
            if (state.getMaterial().isSolid()) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ helpers

    public static Vector3d center(BlockPos pos) {
        return new Vector3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    /** Health plus absorption, the number a crystal has to beat to kill. */
    public static float effectiveHealth(LivingEntity entity) {
        return entity.getHealth() + entity.getAbsorptionAmount();
    }

    public static boolean wouldKill(LivingEntity entity, float damage) {
        return damage >= effectiveHealth(entity);
    }
}
