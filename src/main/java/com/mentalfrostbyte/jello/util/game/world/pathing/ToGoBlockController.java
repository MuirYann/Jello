package com.mentalfrostbyte.jello.util.game.world.pathing;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.impl.movement.blockfly.BlockFlyHelper;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import net.minecraft.block.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceResult;

/**
 * Small, self-contained walk helpers for ToGo.
 *
 * <p>These actions are deliberately "vanilla actions": mine the block in the
 * way with the player controller and place a block with BlockFly's already
 * existing placement helper.  No packet spoofing or reach changes are added
 * here; bypass quality remains the caller's responsibility.</p>
 */
public final class ToGoBlockController {
    private static final Minecraft mc = Minecraft.getInstance();

    private ToGoBlockController() {
    }

    public static BlockPos findObstruction(BlockPos next, double playerY) {
        if (mc.world == null || next == null) {
            return null;
        }

        int feetY = (int) Math.floor(playerY);
        BlockPos feet = new BlockPos(next.getX(), feetY, next.getZ());
        if (isMineable(feet)) {
            return feet;
        }

        BlockPos head = feet.up();
        if (isMineable(head)) {
            return head;
        }

        BlockPos target = new BlockPos(next.getX(), next.getY(), next.getZ());
        return isMineable(target) ? target : null;
    }

    private static boolean isMineable(BlockPos pos) {
        if (mc.world == null || pos == null) {
            return false;
        }
        BlockState state = mc.world.getBlockState(pos);
        return state.getMaterial().isSolid()
                && !state.getMaterial().isLiquid()
                && state.getBlockHardness(mc.world, pos) >= 0.0F;
    }

    public static boolean mine(BlockPos target) {
        if (target == null || mc.player == null || mc.playerController == null) {
            return false;
        }
        double dx = target.getX() + 0.5D - mc.player.getPosX();
        double dy = target.getY() + 0.5D - (mc.player.getPosY() + mc.player.getEyeHeight());
        double dz = target.getZ() + 0.5D - mc.player.getPosZ();
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance > mc.playerController.getBlockReachDistance() + 0.75D) {
            return false;
        }

        mc.player.rotationYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        mc.player.rotationPitch = (float) Math.max(-80.0D, Math.min(80.0D,
                -Math.toDegrees(Math.atan2(dy, Math.max(Math.sqrt(dx * dx + dz * dz), 1.0D)))));
        mc.player.prevRotationYaw = mc.player.rotationYaw;
        mc.player.prevRotationPitch = mc.player.rotationPitch;

        Direction side = Direction.getFacingFromVector((float) dx, (float) dy, (float) dz);
        boolean damaged = mc.playerController.onPlayerDamageBlock(target, side);
        if (damaged) {
            mc.player.swingArm(Hand.MAIN_HAND);
        }
        return damaged;
    }

    public static boolean placeBelow(BlockPos playerPos, float yaw, float pitch) {
        return place(new BlockPos(playerPos.getX(), playerPos.getY() - 1, playerPos.getZ()), yaw, pitch);
    }

    public static boolean placeAhead(BlockPos next, double playerY, float yaw, float pitch) {
        return place(new BlockPos(next.getX(), (int) Math.floor(playerY) - 1, next.getZ()), yaw, pitch);
    }

    public static boolean canPlace() {
        ModuleHolder holder = holder();
        return holder != null && holder.blockFly.getValidItemCount() > 0;
    }

    public static boolean hasPlaceableItem() {
        return canPlace();
    }

    private static boolean place(BlockPos target, float yaw, float pitch) {
        ModuleHolder holder = holder();
        if (holder == null || mc.world == null || mc.player == null || mc.playerController == null) {
            return false;
        }
        if (holder.blockFly.getValidItemCount() == 0) {
            return false;
        }

        BlockState state = mc.world.getBlockState(target);
        if (!state.getMaterial().isReplaceable() || state.getMaterial().isLiquid()) {
            return true;
        }

        BlockCache support = BlockUtil.findValidBlockCache(target, false);
        if (support == null) {
            return false;
        }

        float[] rotations = BlockFlyHelper.getImmediatePlacementRotations(
                support.position, support.direction, yaw, pitch);
        if (rotations == null) {
            return false;
        }

        BlockRayTraceResult trace = BlockFlyHelper.getPlacementRayTrace(
                support.position, support.direction, rotations[0], rotations[1]);
        if (trace == null || trace.getType() == RayTraceResult.Type.MISS) {
            return false;
        }

        return holder.blockFly.placeBlockWithSpoof(Hand.MAIN_HAND, trace)
                != net.minecraft.util.ActionResultType.FAIL;
    }

    private static ModuleHolder holder() {
        BlockFly blockFly = (BlockFly) Client.getInstance().moduleManager.getModuleByClass(BlockFly.class);
        return blockFly == null ? null : new ModuleHolder(blockFly);
    }

    private static final class ModuleHolder {
        private final BlockFly blockFly;

        private ModuleHolder(BlockFly blockFly) {
            this.blockFly = blockFly;
        }
    }
}
