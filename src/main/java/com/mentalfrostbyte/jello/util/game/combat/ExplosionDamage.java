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








public final class ExplosionDamage {

    private static final Minecraft mc = Minecraft.getInstance();


    public static final float CRYSTAL_POWER = 6.0F;

    public static final float ANCHOR_POWER = 5.0F;

    public static final float BED_POWER = 5.0F;

    



    public static final float TERRAIN_THRESHOLD = 600.0F;

    private ExplosionDamage() {
    }



    public static float crystal(BlockPos crystalPos, LivingEntity entity, boolean ignoreTerrain) {
        return crystal(new Vector3d(crystalPos.getX() + 0.5D, crystalPos.getY(), crystalPos.getZ() + 0.5D), entity, ignoreTerrain);
    }

    public static float crystal(Vector3d crystalPos, LivingEntity entity, boolean ignoreTerrain) {
        return calculate(crystalPos, entity, CRYSTAL_POWER, ignoreTerrain, false);
    }


    public static float anchor(BlockPos anchorPos, LivingEntity entity) {
        return calculate(center(anchorPos), entity, ANCHOR_POWER, true, false);
    }

    public static float bed(BlockPos bedPos, LivingEntity entity) {
        return calculate(center(bedPos), entity, BED_POWER, true, false);
    }



    





    public static float calculate(Vector3d source, LivingEntity entity, float power, boolean ignoreTerrain, boolean fast) {
        if (entity == null || mc.world == null) return 0.0F;
        return calculate(source, entity, power, ignoreTerrain, fast, entity.getBoundingBox(), entity.getPositionVec());
    }

    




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

        float raw = (float) ((int) ((density * density + density) / 2.0D * 7.0D * range + 1.0D));

        if (entity instanceof PlayerEntity && mc.world != null) {
            switch (mc.world.getDifficulty()) {
                case PEACEFUL: return 0.0F;
                case EASY: raw = Math.min(raw, raw * 0.5F + 1.0F); break;
                case HARD: raw *= 1.5F; break;
                default: break;
            }
        }
        return reduce(entity, raw);
    }


    public static float reduce(LivingEntity entity, float damage) {
        if (damage <= 0.0F) {
            return 0.0F;
        }

        float totalArmor = (float) entity.getTotalArmorValue();
        float toughness = (float) entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        float result = CombatRules.getDamageAfterAbsorb(damage, totalArmor, toughness);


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


    private static boolean isBlocked(Vector3d start, Vector3d end) {
        Vector3d delta = end.subtract(start);
        double length = delta.length();
        if (length < 1.0E-6D) {
            return false;
        }
        Vector3d direction = delta.scale(1.0D / length);

        BlockPos previous = null;
        BlockPos explodingCell = new BlockPos(end);
        for (double travelled = 0.0D; travelled <= length; travelled += 0.2D) {
            Vector3d point = start.add(direction.scale(travelled));
            BlockPos pos = new BlockPos(point.x, point.y, point.z);
            if (pos.equals(previous) || pos.equals(explodingCell)) {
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



    public static Vector3d center(BlockPos pos) {
        return new Vector3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }


    public static float effectiveHealth(LivingEntity entity) {
        return entity.getHealth() + entity.getAbsorptionAmount();
    }

    public static boolean wouldKill(LivingEntity entity, float damage) {
        return damage >= effectiveHealth(entity);
    }
}
