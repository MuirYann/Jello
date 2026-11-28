package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.world.PositionFacing;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;

import java.util.ArrayList;
import java.util.List;

public class BlockFlyHelper {
    private static final Minecraft mc = Minecraft.getInstance();
    private static final double TRACE_EPSILON = 1.0E-5;
    private static final float REPEAT_DELTA_MIN = 2.0F;
    private static final float REPEAT_DELTA_EPSILON = 5.0E-4F;
    private static float lastEmittedDeltaYaw;

    public static void releaseRotations(float yaw, float pitch) {
        if (mc.player == null || yaw == 999.0F) {
            return;
        }

        if (RotationCore.currentYaw == yaw && RotationCore.currentPitch == pitch) {
            RotationCore.currentYaw = mc.player.rotationYaw;
            RotationCore.currentPitch = mc.player.rotationPitch;
        }
    }

    public static boolean method35028(List<PositionFacing> list) {
		if (!list.isEmpty()) {
			BlockPos blockPos = list.get(0).blockPos();
			PositionFacing[] possible = new PositionFacing[]{
					new PositionFacing(blockPos.north(), Direction.SOUTH),
					new PositionFacing(blockPos.east(), Direction.WEST),
					new PositionFacing(blockPos.south(), Direction.NORTH),
					new PositionFacing(blockPos.west(), Direction.EAST),
					new PositionFacing(blockPos.down(), Direction.UP),
					new PositionFacing(blockPos.up(), Direction.DOWN)
			};

			for (PositionFacing var8 : possible) {
				if (BlockUtil.getBlockFromPosition(var8.blockPos()) != Blocks.AIR) {
					return true;
				}
			}

		}
		return false;
	}

    public static List<PositionFacing> reverseValues(List<PositionFacing> list) {
        var var3 = new ArrayList<PositionFacing>();

        for (int i = list.size() - 1; i >= 0; i--) {
            var3.add(list.get(i));
        }

        return var3;
    }

    public static List<PositionFacing> method35030(Block var0, BlockPos var1, int var2) {
        ArrayList var5 = new ArrayList();
        if (var1 != null && var2 >= 0) {
            if (!BlockUtil.method34538(var0, var1)) {
                return var5;
            } else {
                PositionFacing[] tryThese = new PositionFacing[]{
                        new PositionFacing(var1.up(), Direction.DOWN),
                        new PositionFacing(var1.north(), Direction.SOUTH),
                        new PositionFacing(var1.east(), Direction.WEST),
                        new PositionFacing(var1.south(), Direction.NORTH),
                        new PositionFacing(var1.west(), Direction.EAST),
                        new PositionFacing(var1.down(), Direction.UP)
                };

                for (PositionFacing var10 : tryThese) {
                    if (!BlockUtil.method34538(var0, var10.blockPos())) {
                        var5.add(var10);
                        return var5;
                    }
                }

                for (int i = 1; i < var2; i++) {
                    for (PositionFacing facing : tryThese) {
                        var var12 = method35030(var0, facing.blockPos(), i);
                        if (method35028(reverseValues(var12))) {
                            var5.addAll(var12);
                            return(var5.size() <= 1 ? var5 : reverseValues(var5));
                        }
                    }
                }

                return var5;
            }
        } else {
            return var5;
        }
    }

    public static float[] getStablePlacementRotations(BlockPos pos, Direction direction, float previousYaw, float previousPitch, boolean hasPreviousRotation) {
        return getStablePlacementRotations(pos, direction, previousYaw, previousPitch, hasPreviousRotation, true);
    }

    public static float[] getStablePlacementRotations(BlockPos pos, Direction direction, float previousYaw,
                                                       float previousPitch, boolean hasPreviousRotation,
                                                       boolean movementCompatible) {
        return getStablePlacementRotations(
                pos, direction, previousYaw, previousPitch, hasPreviousRotation, movementCompatible, null);
    }

    public static float[] getStablePlacementRotations(BlockPos pos, Direction direction, float previousYaw,
                                                       float previousPitch, boolean hasPreviousRotation,
                                                       boolean movementCompatible, Vector3d rayOrigin) {
        PlacementTraceContext traceContext = rayOrigin == null
                ? new PlacementTraceContext()
                : new PlacementTraceContext(rayOrigin);
        float baseYaw = hasPreviousRotation ? previousYaw : mc.player.rotationYaw;
        float basePitch = hasPreviousRotation ? previousPitch : mc.player.rotationPitch;
        float physicalForward = (mc.gameSettings.keyBindForward.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindBack.isKeyDown() ? 1.0F : 0.0F);
        float physicalStrafe = (mc.gameSettings.keyBindLeft.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindRight.isKeyDown() ? 1.0F : 0.0F);
        boolean physicalMoving = physicalForward != 0.0F || physicalStrafe != 0.0F;

        if (hasPreviousRotation && (!movementCompatible || !physicalMoving)
                && canGrimRayTraceHit(pos, direction, new float[]{previousYaw, previousPitch}, traceContext)) {
            return new float[]{previousYaw, previousPitch};
        }

        float[] exactTarget = getGrimSafeRotations(pos, mc.player.getPositionVec(), baseYaw);
        Vector3d playerPosition = mc.player.getPositionVec();
        float[] currentTarget = getPlacementRotations(pos, direction, playerPosition, exactTarget[0]);
        float targetYaw = currentTarget[0];
        float targetPitch = currentTarget[1];
        boolean moving = movementCompatible ? physicalMoving : MovementUtil.isMoving();
        boolean diagonal = movementCompatible
                ? physicalForward != 0.0F && physicalStrafe != 0.0F
                : mc.player.movementInput.moveForward != 0.0F && mc.player.movementInput.moveStrafe != 0.0F;
        float yawDelta = Math.abs(MathHelper.wrapDegrees(targetYaw - baseYaw));
        float pitchDelta = Math.abs(targetPitch - basePitch);
        float maxYawChange = moving ? (diagonal ? 45.0F : 26.0F) : 38.0F;
        float maxPitchChange = moving ? (diagonal ? 28.0F : 18.0F) : 24.0F;
        if (yawDelta > 85.0F) {
            maxYawChange += 10.0F;
        }

        if (pitchDelta > 45.0F) {
            maxPitchChange += 8.0F;
        }

        float yaw = updateRotation(baseYaw, targetYaw, maxYawChange);
        float pitch = updateRotation(basePitch, targetPitch, maxPitchChange);
        float[] rotations = quantizeToMouseStep(yaw, MathHelper.clamp(pitch, -90.0F, 90.0F), baseYaw, basePitch);

        if (movementCompatible) {
            rotations = getMovementCompatibleRotations(pos, direction, rotations, traceContext);
        }
        if (canGrimRayTraceHit(pos, direction, rotations, traceContext)) {
            return rotations;
        }

        float[] quantizedExact = quantizeToMouseStep(
                currentTarget[0], MathHelper.clamp(currentTarget[1], -90.0F, 90.0F), baseYaw, basePitch);
        if (movementCompatible) {
            float[] compatible = getMovementCompatibleRotations(pos, direction, quantizedExact, traceContext);
            if (canGrimRayTraceHit(pos, direction, compatible, traceContext)) {
                return compatible;
            }
        }

        return findRayTraceableRotation(pos, direction, quantizedExact, traceContext);
    }

    public static float[] getImmediatePlacementRotations(BlockPos pos, Direction direction,
                                                          float referenceYaw, float referencePitch) {
        PlacementTraceContext traceContext = new PlacementTraceContext();
        float[] target = getPlacementRotations(pos, direction, mc.player.getPositionVec(), referenceYaw);
        float[] quantized = quantizeToMouseStep(
                target[0], MathHelper.clamp(target[1], -90.0F, 90.0F), referenceYaw, referencePitch);
        return findRayTraceableRotation(pos, direction, quantized, traceContext);
    }

    public static float[] getImmediatePlacementRotations(BlockPos pos, Direction direction,
                                                          float referenceYaw, float referencePitch,
                                                          Vector3d playerPosition, Vector3d rayOrigin) {
        PlacementTraceContext traceContext = new PlacementTraceContext(rayOrigin);
        float[] target = getPlacementRotations(pos, direction, playerPosition, referenceYaw);
        float[] quantized = quantizeToMouseStep(
                target[0], MathHelper.clamp(target[1], -90.0F, 90.0F), referenceYaw, referencePitch);
        return findRayTraceableRotation(pos, direction, quantized, traceContext);
    }

    public static BlockRayTraceResult getPlacementRayTrace(BlockPos supportPos, Direction face, float yaw, float pitch) {
        return getPlacementRayTrace(supportPos, face, yaw, pitch, new PlacementTraceContext());
    }

    public static BlockRayTraceResult getPlacementRayTrace(BlockPos supportPos, Direction face, float yaw, float pitch,
                                                            Vector3d rayOrigin) {
        return getPlacementRayTrace(supportPos, face, yaw, pitch, new PlacementTraceContext(rayOrigin));
    }

    private static BlockRayTraceResult getPlacementRayTrace(BlockPos supportPos, Direction face, float yaw, float pitch, PlacementTraceContext traceContext) {
        Vector3d lookVector = getLookVector(yaw, pitch);
        if (!canRayReachFace(traceContext.lastReportedStart, lookVector, traceContext.reach, supportPos, face)
                && !canRayReachFace(traceContext.currentStart, lookVector, traceContext.reach, supportPos, face)) {
            return null;
        }

        BlockRayTraceResult fromLastReported = rayTraceFromPosition(
                supportPos, face, lookVector, traceContext.reach, traceContext.lastReportedStart
        );
        if (fromLastReported != null) {
            return fromLastReported;
        }

        if (samePosition(traceContext.lastReportedStart, traceContext.currentStart)) {
            return null;
        }

        return rayTraceFromPosition(
                supportPos, face, lookVector, traceContext.reach, traceContext.currentStart
        );
    }

    private static BlockRayTraceResult rayTraceFromPosition(
            BlockPos supportPos,
            Direction face,
            Vector3d lookVector,
            double reach,
            Vector3d start
    ) {
        Vector3d end = start.add(lookVector.scale(reach));
        BlockRayTraceResult result = mc.world.rayTraceBlocks(
                new RayTraceContext(start, end, RayTraceContext.BlockMode.OUTLINE, RayTraceContext.FluidMode.NONE, mc.player)
        );
        if (result == null || result.getType() == RayTraceResult.Type.MISS) {
            return null;
        }

        return result.getPos().equals(supportPos) && result.getFace() == face ? result : null;
    }

    public static float[] getStableKeepRotations(float previousYaw, float previousPitch, boolean hasPreviousRotation) {
        float baseYaw = hasPreviousRotation ? previousYaw : mc.player.rotationYaw;
        float basePitch = hasPreviousRotation ? previousPitch : mc.player.rotationPitch;
        float yaw = updateRotation(baseYaw, baseYaw, 16.0F);
        float pitch = updateRotation(basePitch, basePitch, 14.0F);
        float[] rotations = quantizeToMouseStep(yaw, MathHelper.clamp(pitch, -90.0F, 90.0F), baseYaw, basePitch);
        return rotations;
    }

    private static float[] getPlacementRotations(BlockPos pos, Direction direction, Vector3d playerPosition, float yawReference) {
        float xOffset = 0.0F;
        float zOffset = 0.0F;
        float yOffset = 0.0F;

        switch (direction) {
            case EAST:
                xOffset += 0.49F;
                break;
            case NORTH:
                zOffset -= 0.49F;
                break;
            case SOUTH:
                zOffset += 0.49F;
                break;
            case WEST:
                xOffset -= 0.49F;
                break;
            case UP:
                yOffset += 0.0F;
            case DOWN:
                yOffset++;
        }

        double x = (double) pos.getX() + 0.5 - playerPosition.x + (double) xOffset;
        double y = (double) pos.getY() - 0.02 - (playerPosition.y + (double) mc.player.getEyeHeight()) + (double) yOffset;
        double z = (double) pos.getZ() + 0.5 - playerPosition.z + (double) zOffset;
        double horizontalDistance = MathHelper.sqrt(x * x + z * z);
        float yaw = (float) (Math.atan2(z, x) * 180.0 / Math.PI) - 90.0F;
        float pitch = (float) (-(Math.atan2(y, horizontalDistance) * 180.0 / Math.PI));
        return new float[]{yawReference + MathHelper.wrapDegrees(yaw - yawReference), pitch};
    }

    private static float[] getGrimSafeRotations(BlockPos pos, Vector3d playerPosition, float yawReference) {
        Vector3d aimPoint = getGrimSafeAimPoint(pos);
        double x = aimPoint.x - playerPosition.x;
        double y = aimPoint.y - (playerPosition.y + (double) mc.player.getEyeHeight());
        double z = aimPoint.z - playerPosition.z;
        double horizontalDistance = MathHelper.sqrt(x * x + z * z);
        float yaw = (float) (Math.atan2(z, x) * 180.0 / Math.PI) - 90.0F;
        float pitch = (float) (-(Math.atan2(y, horizontalDistance) * 180.0 / Math.PI));
        return new float[]{yawReference + MathHelper.wrapDegrees(yaw - yawReference), pitch};
    }

    private static Vector3d getGrimSafeAimPoint(BlockPos pos) {
        double seed = (double) pos.getX() * 0.37
                + (double) pos.getY() * 0.19
                + (double) pos.getZ() * 0.29;
        double x = 0.5 + Math.sin(seed * 0.83) * 0.11;
        double y = 0.5 + Math.sin(seed * 0.47 + 1.2) * 0.07;
        double z = 0.5 + Math.cos(seed * 0.71) * 0.11;
        return new Vector3d((double) pos.getX() + x, (double) pos.getY() + y, (double) pos.getZ() + z);
    }

    private static float[] finalizeRotations(float[] rotations, float baseYaw, BlockPos pos, Direction direction, PlacementTraceContext traceContext) {
        float deltaYaw = MathHelper.wrapDegrees(rotations[0] - baseYaw);

        if (Math.abs(deltaYaw) > REPEAT_DELTA_MIN
                && Math.abs(Math.abs(deltaYaw) - lastEmittedDeltaYaw) < REPEAT_DELTA_EPSILON) {
            float[] nudged = new float[]{rotations[0] + (deltaYaw > 0.0F ? getMouseStep() : -getMouseStep()), rotations[1]};
            if (canGrimRayTraceHit(pos, direction, nudged, traceContext)) {
                rotations = nudged;
                deltaYaw = MathHelper.wrapDegrees(rotations[0] - baseYaw);
            }
        }

        if (Math.abs(deltaYaw) > REPEAT_DELTA_MIN) {
            lastEmittedDeltaYaw = Math.abs(deltaYaw);
        }

        return rotations;
    }

    private static float getMouseStep() {
        float sensitivity = (float) mc.gameSettings.mouseSensitivity;
        float step = sensitivity * 0.6F + 0.2F;
        return step * step * step * 8.0F * 0.15F;
    }

    private static float[] findRayTraceableRotation(BlockPos pos, Direction direction, float[] baseRotation,
                                                     PlacementTraceContext traceContext) {
        if (canGrimRayTraceHit(pos, direction, baseRotation, traceContext)) {
            return finalizeRotations(baseRotation, baseRotation[0], pos, direction, traceContext);
        }

        float mouseStep = getMouseStep();
        if (mouseStep <= 0.0F || Float.isNaN(mouseStep) || Float.isInfinite(mouseStep)) {
            return null;
        }

        float[] best = null;
        float bestScore = Float.MAX_VALUE;
        for (int yawSteps = -4; yawSteps <= 4; yawSteps++) {
            for (int pitchSteps = -4; pitchSteps <= 4; pitchSteps++) {
                if (yawSteps == 0 && pitchSteps == 0) {
                    continue;
                }

                float pitch = MathHelper.clamp(baseRotation[1] + pitchSteps * mouseStep, -90.0F, 90.0F);
                float[] candidate = new float[]{baseRotation[0] + yawSteps * mouseStep, pitch};
                if (!canGrimRayTraceHit(pos, direction, candidate, traceContext)) {
                    continue;
                }

                float score = Math.abs(yawSteps) + Math.abs(pitchSteps) * 1.25F;
                if (score < bestScore) {
                    bestScore = score;
                    best = candidate;
                }
            }
        }

        return best == null ? null : finalizeRotations(best, baseRotation[0], pos, direction, traceContext);
    }

    private static float[] getMovementCompatibleRotations(BlockPos pos, Direction direction, float[] rotations,
                                                            PlacementTraceContext traceContext) {
        float forward = (mc.gameSettings.keyBindForward.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindBack.isKeyDown() ? 1.0F : 0.0F);
        float strafe = (mc.gameSettings.keyBindLeft.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindRight.isKeyDown() ? 1.0F : 0.0F);
        if (forward == 0.0F && strafe == 0.0F) {
            return rotations;
        }

        double intendedAngle = MathHelper.wrapDegrees(Math.toDegrees(MovementUtil.direction(mc.player.rotationYaw, forward, strafe)));
        float bestYaw = rotations[0];
        float bestDifference = Float.MAX_VALUE;
        for (float predictedForward = -1.0F; predictedForward <= 1.0F; predictedForward += 1.0F) {
            for (float predictedStrafe = -1.0F; predictedStrafe <= 1.0F; predictedStrafe += 1.0F) {
                if (predictedForward == 0.0F && predictedStrafe == 0.0F) continue;
                double inputOffset = MathHelper.wrapDegrees(Math.toDegrees(MovementUtil.direction(0.0F, predictedForward, predictedStrafe)));
                float candidateYaw = rotations[0] + MathHelper.wrapDegrees((float) (intendedAngle - inputOffset) - rotations[0]);
                if (!canGrimRayTraceHit(pos, direction, new float[]{candidateYaw, rotations[1]}, traceContext)) continue;
                float difference = Math.abs(MathHelper.wrapDegrees(candidateYaw - rotations[0]));
                if (difference < bestDifference) {
                    bestDifference = difference;
                    bestYaw = candidateYaw;
                }
            }
        }
        return new float[]{bestYaw, rotations[1]};
    }

    private static float updateRotation(float current, float target, float maxDelta) {
        float delta = MathHelper.wrapDegrees(target - current);
        delta = MathHelper.clamp(delta, -maxDelta, maxDelta);
        return current + delta;
    }

    private static float[] quantizeToMouseStep(float yaw, float pitch, float previousYaw, float previousPitch) {
        float gcd = getMouseStep();
        if (gcd <= 0.0F || Float.isNaN(gcd) || Float.isInfinite(gcd)) {
            return new float[]{yaw, MathHelper.clamp(pitch, -90.0F, 90.0F)};
        }

        float fixedYaw = previousYaw + Math.round(MathHelper.wrapDegrees(yaw - previousYaw) / gcd) * gcd;
        float fixedPitch = previousPitch + Math.round((pitch - previousPitch) / gcd) * gcd;
        return new float[]{fixedYaw, MathHelper.clamp(fixedPitch, -90.0F, 90.0F)};
    }

    private static boolean canGrimRayTraceHit(BlockPos pos, Direction face, float[] rotations, PlacementTraceContext traceContext) {
        return getPlacementRayTrace(pos, face, rotations[0], rotations[1], traceContext) != null;
    }

    private static boolean canRayReachFace(Vector3d start, Vector3d direction, double reach, BlockPos pos, Direction face) {
        double directionAxis = getAxisValue(direction, face);
        if (Math.abs(directionAxis) < TRACE_EPSILON) {
            return false;
        }

        double facePlane = getFacePlane(pos, face);
        double distance = (facePlane - getAxisValue(start, face)) / directionAxis;
        if (distance < -TRACE_EPSILON || distance > reach + TRACE_EPSILON) {
            return false;
        }

        double hitX = start.x + direction.x * distance;
        double hitY = start.y + direction.y * distance;
        double hitZ = start.z + direction.z * distance;
        return hitX >= (double) pos.getX() - TRACE_EPSILON
                && hitX <= (double) pos.getX() + 1.0 + TRACE_EPSILON
                && hitY >= (double) pos.getY() - TRACE_EPSILON
                && hitY <= (double) pos.getY() + 1.0 + TRACE_EPSILON
                && hitZ >= (double) pos.getZ() - TRACE_EPSILON
                && hitZ <= (double) pos.getZ() + 1.0 + TRACE_EPSILON;
    }

    private static double getAxisValue(Vector3d vector, Direction face) {
        switch (face.getAxis()) {
            case X:
                return vector.x;
            case Y:
                return vector.y;
            case Z:
            default:
                return vector.z;
        }
    }

    private static double getFacePlane(BlockPos pos, Direction face) {
        switch (face) {
            case EAST:
                return (double) pos.getX() + 1.0;
            case WEST:
                return pos.getX();
            case UP:
                return (double) pos.getY() + 1.0;
            case DOWN:
                return pos.getY();
            case SOUTH:
                return (double) pos.getZ() + 1.0;
            case NORTH:
            default:
                return pos.getZ();
        }
    }

    private static boolean samePosition(Vector3d first, Vector3d second) {
        return first.squareDistanceTo(second) < 1.0E-8;
    }

    private static Vector3d getLookVector(float yaw, float pitch) {
        float yawRadians = (float) Math.toRadians(yaw);
        float pitchRadians = (float) Math.toRadians(pitch);
        float x = -MathHelper.sin(yawRadians) * MathHelper.cos(pitchRadians);
        float y = -MathHelper.sin(pitchRadians);
        float z = MathHelper.cos(yawRadians) * MathHelper.cos(pitchRadians);
        return new Vector3d(x, y, z);
    }

    private static class PlacementTraceContext {
        private final double reach;
        private final Vector3d lastReportedStart;
        private final Vector3d currentStart;

        private PlacementTraceContext() {
            this.reach = mc.playerController.getBlockReachDistance();
            double eyeHeight = mc.player.getEyeHeight();
            this.lastReportedStart = new Vector3d(
                    mc.player.lastReportedPosX,
                    mc.player.lastReportedPosY + eyeHeight,
                    mc.player.lastReportedPosZ
            );
            this.currentStart = new Vector3d(
                    mc.player.getPosX(),
                    mc.player.getPosY() + eyeHeight,
                    mc.player.getPosZ()
            );
        }

        private PlacementTraceContext(Vector3d rayOrigin) {
            this.reach = mc.playerController.getBlockReachDistance();
            Vector3d eyeOrigin = rayOrigin.add(0.0, mc.player.getEyeHeight(), 0.0);
            this.lastReportedStart = eyeOrigin;
            this.currentStart = eyeOrigin;
        }
    }
}
