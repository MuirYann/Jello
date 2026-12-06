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
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.vector.Vector3d;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;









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
        if (target == null || mc.player == null || mc.playerController == null
                || !ToGoPathfinder.isLoaded(target) || target.equals(mc.player.getPosition().down())) {
            return false;
        }
        BlockState state = mc.world.getBlockState(target);
        float hardness = state.getBlockHardness(mc.world, target);
        if (!isMineable(target) || hardness > 3.0F || ToGoPathfinder.hazard(state)
                || !mc.player.func_234569_d_(state)) {
            return false;
        }
        Vector3d eye = new Vector3d(mc.player.getPosX(),
                mc.player.getPosY() + mc.player.getEyeHeight(), mc.player.getPosZ());
        Vector3d center = new Vector3d(target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D);
        BlockRayTraceResult trace = mc.world.rayTraceBlocks(new RayTraceContext(eye, center,
                RayTraceContext.BlockMode.OUTLINE, RayTraceContext.FluidMode.NONE, mc.player));
        if (trace.getType() != RayTraceResult.Type.BLOCK || !trace.getPos().equals(target)
                || eye.distanceTo(trace.getHitVec()) > mc.playerController.getBlockReachDistance()) {
            return false;
        }
        double dx = center.x - eye.x;
        double dy = center.y - eye.y;
        double dz = center.z - eye.z;
        mc.player.rotationYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        mc.player.rotationPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        mc.player.prevRotationYaw = RotationCore.currentYaw = mc.player.rotationYaw;
        mc.player.prevRotationPitch = RotationCore.currentPitch = mc.player.rotationPitch;

        boolean damaged = mc.playerController.onPlayerDamageBlock(target, trace.getFace());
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
        return holder != null && availableHand(holder.blockFly) != null;
    }

    public static boolean hasPlaceableItem() {
        return canPlace();
    }

    private static boolean place(BlockPos target, float yaw, float pitch) {
        ModuleHolder holder = holder();
        if (holder == null || mc.world == null || mc.player == null || mc.playerController == null) {
            return false;
        }
        Hand hand = availableHand(holder.blockFly);
        if (hand == null) {
            return false;
        }

        if (!ToGoPathfinder.isLoaded(target.up()) || ToGoPathfinder.hazard(mc.world.getBlockState(target))) {
            return false;
        }
        BlockState state = mc.world.getBlockState(target);
        if (!state.getMaterial().isReplaceable()) {
            return ToGoPathfinder.hasSupport(target.up());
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

        return holder.blockFly.placeBlockWithSpoof(hand, trace)
                != net.minecraft.util.ActionResultType.FAIL;
    }

    private static Hand availableHand(BlockFly blockFly) {
        if (blockFly == null || mc.player == null) {
            return null;
        }
        if (blockFly.canPlaceItem(Hand.MAIN_HAND)) {
            return Hand.MAIN_HAND;
        }
        return blockFly.canPlaceItem(Hand.OFF_HAND) ? Hand.OFF_HAND : null;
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
