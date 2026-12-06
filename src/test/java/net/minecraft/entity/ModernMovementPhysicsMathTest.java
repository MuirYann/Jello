package net.minecraft.entity;

import java.util.Arrays;
import java.util.stream.Stream;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.util.ReuseableStream;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.shapes.VoxelShapes;
import net.minecraft.util.math.vector.Vector3d;

/** Small standalone checks for the pure movement transforms. */
public final class ModernMovementPhysicsMathTest {
    private ModernMovementPhysicsMathTest() {
    }

    public static void main(String[] args) {
        testMovementThresholds();
        testInputNormalizationAndSquareCompensation();
        testMinorHorizontalCollisionAngle();
        testStepCandidateHeights();
        testCornerCollisionOrder();
        System.out.println("ModernMovementPhysicsMathTest: PASS");
    }

    private static void testMovementThresholds() {
        Vector3d perAxis = ModernMovementPhysics.applyMovementThreshold(0.0024D, 0.002D, 0.0024D,
                0.003D, false);
        check(perAxis.x == 0.0D && perAxis.y == 0.0D && perAxis.z == 0.0D,
                "pre-1.21.5 movement thresholds zero each small axis");

        Vector3d combined = ModernMovementPhysics.applyMovementThreshold(0.0024D, 0.002D, 0.0024D,
                0.003D, true);
        check(close(combined.x, 0.0024D) && combined.y == 0.0D && close(combined.z, 0.0024D),
                "combined player threshold retains a diagonal above the combined cutoff");
    }

    private static void testInputNormalizationAndSquareCompensation() {
        float[] normalized = ModernMovementPhysics.normalizeRawMovementInput(1.0F, 1.0F);
        check(close(normalized[0], Math.sqrt(0.5D)) && close(normalized[1], Math.sqrt(0.5D)),
                "diagonal raw input normalizes to unit length");

        float[] diagonal = ModernMovementPhysics.applyTravelInputFactors(normalized[0], normalized[1], true);
        check(close(diagonal[0], Math.sqrt(0.5D)) && close(diagonal[1], Math.sqrt(0.5D)),
                "square compensation keeps normalized diagonal magnitude bounded");

        float[] forward = ModernMovementPhysics.applyTravelInputFactors(0.0F, 1.0F, true);
        check(forward[0] == 0.0F && close(forward[1], 0.98D),
                "straight input retains the 0.98 travel factor");
    }

    private static void testMinorHorizontalCollisionAngle() {
        double sevenDegrees = Math.toRadians(7.0D);
        double nineDegrees = Math.toRadians(9.0D);
        check(ModernMovementPhysics.isHorizontalCollisionMinor(0.0F, 0.0F, 1.0F,
                        Math.sin(sevenDegrees), Math.cos(sevenDegrees)),
                "deflection below eight degrees is minor");
        check(!ModernMovementPhysics.isHorizontalCollisionMinor(0.0F, 0.0F, 1.0F,
                        Math.sin(nineDegrees), Math.cos(nineDegrees)),
                "deflection above eight degrees is hard collision");
        check(!ModernMovementPhysics.isHorizontalCollisionMinor(0.0F, 0.0F, 0.0F, 0.0D, 0.0D),
                "zero movement cannot be a minor collision");
    }

    private static void testStepCandidateHeights() {
        AxisAlignedBB playerBox = new AxisAlignedBB(0.0D, 0.0D, 0.0D, 1.0D, 2.0D, 1.0D);
        float[] candidates = ModernMovementPhysics.collectCandidateStepUpHeights(playerBox,
                Arrays.asList(VoxelShapes.create(0.0D, 0.1D, 0.0D, 1.0D, 0.375D, 1.0D)),
                0.6F, 0.1F);
        check(candidates.length == 1 && close(candidates[0], 0.375D),
                "candidate collection skips the collided plane and keeps the reachable top edge");

        candidates = ModernMovementPhysics.collectCandidateStepUpHeights(playerBox,
                Arrays.asList(VoxelShapes.create(0.0D, 0.125D, 0.0D, 1.0D, 0.375D, 1.0D)),
                0.6F, 0.125F);
        check(Arrays.equals(candidates, new float[]{0.0F, 0.25F, 0.375F, 0.5F}),
                "step candidates retain voxel grid planes hidden by merged collision boxes");
    }

    private static void testCornerCollisionOrder() {
        AxisAlignedBB playerBox = new AxisAlignedBB(0.0D, 0.0D, 0.0D, 1.0D, 2.0D, 1.0D);
        Vector3d requested = new Vector3d(0.2D, 0.0D, 0.4D);
        for (ProtocolVersion target : new ProtocolVersion[]{ProtocolVersion.v1_8, ProtocolVersion.v1_12_2,
                ProtocolVersion.v1_13_2, ProtocolVersion.v1_14, ProtocolVersion.v1_16_4, ProtocolVersion.v1_21_5}) {
            Vector3d resolved = Entity.collideBoundingBox(requested, playerBox,
                    new ReuseableStream<>(Stream.of(VoxelShapes.create(1.1D, 0.0D, 1.1D, 2.0D, 2.0D, 3.0D))), target);
            if (target.olderThanOrEqualTo(ProtocolVersion.v1_13_2)) {
                check(close(resolved.x, 0.2D) && close(resolved.z, 0.1D),
                        "legacy corner collision resolves X before Z for " + target);
            } else {
                check(close(resolved.x, 0.1D) && close(resolved.z, 0.4D),
                        "modern corner collision resolves the larger Z movement first for " + target);
            }
        }
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) < 1.0E-6D;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
