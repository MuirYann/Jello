package net.minecraft.entity;

import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Direction;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.vector.Vector3d;

import java.util.List;
import java.util.TreeSet;

/**
 * Target-version gates and pure movement math shared by the client movement path.
 * This class deliberately has no Netty, Via connection, or diagnostics dependency.
 */
public final class ModernMovementPhysics {
    private static final String ENABLED_PROPERTY = "sigma.viamcp.packetFix1_21";
    private static final String GRIM_VANILLA_COMPAT_PROPERTY = "sigma.viamcp.grimVanillaCompat";
    private static final String ENABLED_1_21_5_PROPERTY = "sigma.viamcp.packetFix1_21_5";
    private static final ProtocolVersion FIRST_1_21_3_PROTOCOL = ProtocolVersion.v1_21_2;

    private static final double LEGACY_1_8_THRESHOLD = 0.005D;
    private static final double MODERN_AXIS_THRESHOLD = 0.003D;
    private static final double COMBINED_HORIZONTAL_THRESHOLD_SQUARED = 9.0E-6D;
    private static final double INPUT_SCALE_1_21_5 = 0.98D;
    public static final double MINOR_COLLISION_ANGLE_THRESHOLD_RADIANS = 0.13962634015954636D;

    private ModernMovementPhysics() {
    }

    /** Uses the target fixed for the active connection by JelloPortal. */
    public static ProtocolVersion getTargetVersion() {
        ProtocolVersion version = JelloPortal.getVersion();
        return version == null ? ProtocolVersion.v1_16_4 : version;
    }

    private static boolean isEnabled() {
        return Boolean.parseBoolean(System.getProperty(ENABLED_PROPERTY, "true"));
    }

    private static boolean is1_21_5FixEnabled() {
        return Boolean.parseBoolean(System.getProperty(ENABLED_1_21_5_PROPERTY, "true"));
    }

    public static boolean isAtLeast1_21_3Protocol(ProtocolVersion version) {
        return version != null && version.newerThanOrEqualTo(FIRST_1_21_3_PROTOCOL);
    }

    public static boolean shouldUseVanilla1_21MovementPhysics() {
        return isEnabled() && isAtLeast1_21_3Protocol(getTargetVersion());
    }

    public static boolean shouldUseVanilla1_21_5InputPhysics() {
        return isEnabled() && is1_21_5FixEnabled()
                && getTargetVersion().newerThanOrEqualTo(ProtocolVersion.v1_21_5);
    }

    public static boolean shouldUseGrimVanillaMovement() {
        return shouldUseVanilla1_21MovementPhysics()
                && Boolean.parseBoolean(System.getProperty(GRIM_VANILLA_COMPAT_PROPERTY, "false"));
    }

    /**
     * 1.8 uses a 21-tick position reminder, 1.21.3+ uses 20, and the intervening
     * target protocols use 19 in this client's legacy movement cadence.
     */
    public static int getPositionPacketInterval(boolean legacy) {
        if (legacy) {
            return 21;
        }
        return shouldUseVanilla1_21MovementPhysics() ? 20 : 19;
    }

    public static boolean isInSprintStopBand_1_21_5_to_1_21_7() {
        ProtocolVersion version = getTargetVersion();
        return isEnabled() && is1_21_5FixEnabled()
                && version.newerThan(ProtocolVersion.v1_21_4)
                && version.olderThanOrEqualTo(ProtocolVersion.v1_21_7);
    }

    public static boolean isInModernSprintStopBand() {
        return isEnabled() && is1_21_5FixEnabled()
                && getTargetVersion().newerThan(ProtocolVersion.v1_21_7);
    }

    /** Vanilla's run-sprint shallow-water restriction; swim sprint passes true. */
    public static boolean isShallowWaterSprintAllowed(boolean allowedInShallowWater) {
        if (allowedInShallowWater) {
            return true;
        }
        return getTargetVersion().olderThanOrEqualTo(ProtocolVersion.v1_12_2);
    }

    public static double axisMovementThreshold() {
        return getTargetVersion().olderThanOrEqualTo(ProtocolVersion.v1_8)
                ? LEGACY_1_8_THRESHOLD
                : MODERN_AXIS_THRESHOLD;
    }

    public static Vector3d applyMovementThreshold(Vector3d motion, boolean isPlayer) {
        if (motion == null) {
            return Vector3d.ZERO;
        }

        boolean combinedHorizontal = isPlayer && is1_21_5FixEnabled()
                && getTargetVersion().newerThanOrEqualTo(ProtocolVersion.v1_21_5);
        return applyMovementThreshold(motion.x, motion.y, motion.z, axisMovementThreshold(), combinedHorizontal);
    }

    /** Pure threshold transform, also used by the standalone regression checks. */
    public static Vector3d applyMovementThreshold(double x, double y, double z, double axisThreshold,
                                                  boolean combinedHorizontalThreshold) {
        if (combinedHorizontalThreshold) {
            if (x * x + z * z < 9.0E-6D) {
                x = 0.0D;
                z = 0.0D;
            }
        } else {
            if (Math.abs(x) < axisThreshold) {
                x = 0.0D;
            }
            if (Math.abs(z) < axisThreshold) {
                z = 0.0D;
            }
        }

        if (Math.abs(y) < axisThreshold) {
            y = 0.0D;
        }
        return new Vector3d(x, y, z);
    }

    /** Modern 1.21.5 KeyboardInput normalization, performed before slowdown. */
    public static void normalizeRaw1_21_5MovementInput(MovementInput input) {
        if (!shouldUseVanilla1_21_5InputPhysics() || input == null) {
            return;
        }

        float[] normalized = normalizeRawMovementInput(input.moveStrafe, input.moveForward);
        input.moveStrafe = normalized[0];
        input.moveForward = normalized[1];
    }

    /** Pure form of the raw-input normalization, preserving inputs with length <= 1. */
    public static float[] normalizeRawMovementInput(float strafe, float forward) {
        float lengthSquared = strafe * strafe + forward * forward;
        if (lengthSquared > 1.0F) {
            float inverseLength = (float) (1.0D / Math.sqrt(lengthSquared));
            strafe *= inverseLength;
            forward *= inverseLength;
        }
        return new float[]{strafe, forward};
    }

    /** Applies the 0.98 travel factor and (for the local 1.21.5+ player) square compensation. */
    public static void applyTravelInputFactors(LivingEntity entity) {
        if (entity == null) {
            return;
        }

        boolean compensateSquare = entity instanceof ClientPlayerEntity
                && shouldUseVanilla1_21_5InputPhysics();
        float[] adjusted = applyTravelInputFactors(entity.moveStrafing, entity.moveForward, compensateSquare);
        entity.moveStrafing = adjusted[0];
        entity.moveForward = adjusted[1];
    }

    /** Pure travel-input transform; sneak/item slowdown and raw normalization precede this stage. */
    public static float[] applyTravelInputFactors(float strafe, float forward, boolean compensateSquare) {
        strafe *= (float) INPUT_SCALE_1_21_5;
        forward *= (float) INPUT_SCALE_1_21_5;
        if (!compensateSquare) {
            return new float[]{strafe, forward};
        }
        return modifyInputSpeedForSquareMovement(strafe, forward);
    }

    /** Modern LocalPlayer.modifyInputSpeedForSquareMovement on already-scaled input. */
    public static float[] modifyInputSpeedForSquareMovement(float strafe, float forward) {
        float length = MathHelper.sqrt(strafe * strafe + forward * forward);
        if (length <= 0.0F) {
            return new float[]{strafe, forward};
        }

        float unitStrafe = strafe / length;
        float unitForward = forward / length;
        float distance = distanceToUnitSquare(unitStrafe, unitForward);
        float cappedLength = Math.min(length * distance, 1.0F);
        return new float[]{unitStrafe * cappedLength, unitForward * cappedLength};
    }

    public static float distanceToUnitSquare(float unitStrafe, float unitForward) {
        float absStrafe = Math.abs(unitStrafe);
        float absForward = Math.abs(unitForward);
        float ratio = absForward > absStrafe
                ? (absForward == 0.0F ? 0.0F : absStrafe / absForward)
                : (absStrafe == 0.0F ? 0.0F : absForward / absStrafe);
        return MathHelper.sqrt(1.0F + ratio * ratio);
    }

    /**
     * Returns whether resolved horizontal movement differs from the yaw-rotated
     * input direction by less than vanilla's 8-degree soft-collision angle.
     */
    public static boolean isHorizontalCollisionMinor(float yawDegrees, float strafe, float forward,
                                                      double resolvedX, double resolvedZ) {
        double inputLengthSquared = (double) strafe * strafe + (double) forward * forward;
        double resolvedLengthSquared = resolvedX * resolvedX + resolvedZ * resolvedZ;
        if (inputLengthSquared <= 0.0D || resolvedLengthSquared <= 0.0D) {
            return false;
        }

        float yawRadians = yawDegrees * ((float) Math.PI / 180.0F);
        double sin = MathHelper.sin(yawRadians);
        double cos = MathHelper.cos(yawRadians);
        double inputX = strafe * cos - forward * sin;
        double inputZ = forward * cos + strafe * sin;
        double cosine = (inputX * resolvedX + inputZ * resolvedZ)
                / Math.sqrt(inputLengthSquared * resolvedLengthSquared);
        cosine = Math.max(-1.0D, Math.min(1.0D, cosine));
        return Math.acos(cosine) < MINOR_COLLISION_ANGLE_THRESHOLD_RADIANS;
    }

    /** Modern step-up uses every collision edge between the feet and step height. */
    public static boolean shouldUseModernStepCollision() {
        return isEnabled() && is1_21_5FixEnabled()
                && getTargetVersion().newerThan(ProtocolVersion.v1_20_5);
    }

    /** 1.8-1.13.2 use the older raise-first, axis-by-axis step-up algorithm. */
    public static boolean shouldUseLegacyStepCollision() {
        return isEnabled() && getTargetVersion().olderThanOrEqualTo(ProtocolVersion.v1_13_2);
    }

    public static float[] collectCandidateStepUpHeights(AxisAlignedBB box, List<VoxelShape> shapes,
                                                         float stepHeight, float collidedY) {
        TreeSet<Float> candidates = new TreeSet<>();
        if (box == null || shapes == null) {
            return new float[0];
        }

        for (VoxelShape shape : shapes) {
            if (shape == null || shape.isEmpty()) {
                continue;
            }

            DoubleList planes = shape.getCoords(Direction.Axis.Y);
            for (int i = 0; i < planes.size(); ++i) {
                float height = (float) (planes.getDouble(i) - box.minY);
                if (height < 0.0F || height == collidedY) {
                    continue;
                }
                if (height > stepHeight) {
                    break;
                }
                candidates.add(height);
            }
        }

        float[] result = new float[candidates.size()];
        int index = 0;
        for (float candidate : candidates) {
            result[index++] = candidate;
        }
        return result;
    }
}
