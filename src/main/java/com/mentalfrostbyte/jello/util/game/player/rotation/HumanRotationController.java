package com.mentalfrostbyte.jello.util.game.player.rotation;

import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import com.mentalfrostbyte.jello.util.game.player.rotation.util.RotationUtils;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.vector.Vector3d;

import java.util.concurrent.ThreadLocalRandom;

public class HumanRotationController {

    private static final class AxisParams {
        final float maxVel;
        final float freq;
        final float damp;
        final float overP;
        final float overMag;

        AxisParams(float maxVel, float freq, float damp, float overP, float overMag) {
            this.maxVel = maxVel;
            this.freq = freq;
            this.damp = damp;
            this.overP = overP;
            this.overMag = overMag;
        }
    }

    private static final class AimState {
        float vel;
        float filter = Float.NaN;
        float gain = 0.48f;
        float knee = 0.80f;
        float accel;
        float noise;
    }

    private static final float ACCEL_BLEND = 0.45f;
    private static final float NOISE_PHI = 0.90f;
    private static final float NOISE_SIGMA = 0.30f;
    private static final float BRAKE_ACCEL_RATIO = 1.6f;

    private static final class WanderState {
        float offset;

        float phi = 0.78f;
        float sigma = 0.16f;
        float tail = 0.06f;
        float correctionP = 0.012f;
        float share = 0f;
    }

    private static final float REANCHOR_DEG = 6.0f;
    private static final double AIM_OFFSET_XZ = 0.045;
    private static final double AIM_OFFSET_Y = 0.08;
    private final AimState yawAim = new AimState();
    private final AimState pitchAim = new AimState();
    private final WanderState yawWander = new WanderState();
    private final WanderState pitchWander = new WanderState();
    private float aimYaw;
    private float aimPitch;
    private boolean aimInitialized;
    private float lastEmittedYaw;
    private float lastEmittedPitch;
    private boolean tracking;
    private float sharedDrift;

    private static final class TremorState {
        float phase;
        float amp;
        float band;

        TremorState(float amp) {
            this.amp = amp;
        }
    }

    private static final float TREMOR_HZ_YAW = 1.35f;
    private static final float TREMOR_HZ_PITCH = 1.70f;
    private static final float TREMOR_DEG_YAW = 1.5f;
    private static final float TREMOR_DEG_PITCH = 2.2f;
    private static final float TREMOR_BAND_PHI = 0.55f;
    private static final float TREMOR_BAND_SIGMA = 0.30f;
    private final TremorState yawTremor = new TremorState(TREMOR_DEG_YAW);
    private final TremorState pitchTremor = new TremorState(TREMOR_DEG_PITCH);
    private int reactionDelayTicks = 0;
    private int lastTargetId = Integer.MIN_VALUE;
    private long tick = 0;
    private long lastSwitchTick = -1000;
    private final Vector3d aimOffset = new Vector3d(0.0, 0.0, 0.0);
    private int aimOffsetTicks = 0;
    private float aimTargetYaw;
    private float aimTargetPitch;
    private boolean aimLocked;

    private Rotation currentRotation;

    public HumanRotationController() {
        this.currentRotation = new Rotation(0.0F, 0.0F);
    }

    public void reset() {
        resetAim(yawAim);
        resetAim(pitchAim);
        resetWander(yawWander);
        resetWander(pitchWander);
        yawTremor.phase = 0f;
        yawTremor.amp = TREMOR_DEG_YAW;
        yawTremor.band = 0f;
        pitchTremor.phase = 1.1f;
        pitchTremor.amp = TREMOR_DEG_PITCH;
        pitchTremor.band = 0f;
        sharedDrift = 0f;
        reactionDelayTicks = 0;
        lastTargetId = Integer.MIN_VALUE;
        lastSwitchTick = -1000;
        tracking = false;
        aimInitialized = true;
        aimOffset.x = 0.0;
        aimOffset.y = 0.0;
        aimOffset.z = 0.0;
        aimOffsetTicks = 0;
        aimTargetYaw = currentRotation.yaw;
        aimTargetPitch = currentRotation.pitch;
        aimLocked = false;
        anchor(currentRotation.yaw, currentRotation.pitch);
    }

    private void anchor(float yaw, float pitch) {
        aimYaw = yaw;
        aimPitch = pitch;
        lastEmittedYaw = yaw;
        lastEmittedPitch = pitch;
    }

    private static void resetAim(AimState s) {
        s.vel = 0f;
        s.filter = Float.NaN;
        s.gain = 0.48f;
        s.knee = 0.80f;
        s.accel = 0f;
        s.noise = 0f;
    }

    private static void resetWander(WanderState w) {
        w.offset = 0f;
        w.phi = 0.78f;
        w.sigma = 0.16f;
        w.tail = 0.06f;
        w.correctionP = 0.012f;
        w.share = 0f;
    }

    public void setCurrentRotation(Rotation rotation) {
        this.currentRotation = rotation;
        if (!aimInitialized) {
            anchor(rotation.yaw, rotation.pitch);
            aimInitialized = true;
            return;
        }
        float moved = Math.abs(RotationUtils.wrapAngleDifference(lastEmittedYaw, rotation.yaw));
        float pitched = Math.abs(rotation.pitch - lastEmittedPitch);
        if (!tracking || moved > REANCHOR_DEG || pitched > REANCHOR_DEG) {
            anchor(rotation.yaw, rotation.pitch);
        } else {
            lastEmittedYaw = rotation.yaw;
            lastEmittedPitch = rotation.pitch;
        }
    }

    public Rotation getCurrentRotation() {
        return currentRotation;
    }

    public Rotation updateRotation(Entity entity, String rotationMode, boolean throughWalls) {
        tick++;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();

        sharedDrift = MathHelper.clamp(
                sharedDrift * (0.84f + rnd.nextFloat() * 0.12f)
                        + (float) rnd.nextGaussian() * (0.026f + rnd.nextFloat() * 0.046f),
                -0.50f, 0.50f);

        AxisParams[] p = paramsFor(rotationMode);
        if (entity == null || p == null) {
            tracking = false;
            aimLocked = false;
            return emit(rnd);
        }
        tracking = true;

        int id = entity.getEntityId();
        if (id != lastTargetId) {
            boolean chained = lastTargetId != Integer.MIN_VALUE && tick - lastSwitchTick < 12;
            lastTargetId = id;
            lastSwitchTick = tick;
            reactionDelayTicks = chained && rnd.nextFloat() < 0.4f ? 1 : 0;
            yawAim.vel *= 0.5f;
            pitchAim.vel *= 0.5f;
            yawAim.filter = Float.NaN;
            pitchAim.filter = Float.NaN;
            rerollAimOffset(rnd, true);
        } else if (--aimOffsetTicks <= 0) {
            rerollAimOffset(rnd, false);
        }

        if (reactionDelayTicks > 0) {
            reactionDelayTicks--;
            yawAim.vel *= 0.5f;
            pitchAim.vel *= 0.5f;
            aimLocked = false;
            return emit(rnd);
        }

        Rotation raw = RotationUtils.getAdvancedRotation(entity, !throughWalls, aimYaw, aimPitch, aimOffset);
        if (raw == null && !throughWalls) {
            raw = RotationUtils.getAdvancedRotation(entity, false, aimYaw, aimPitch, aimOffset);
        }
        if (raw == null) {
            aimLocked = false;
            return emit(rnd);
        }

        float yawTarget = trackTarget(yawAim, raw.yaw, true, rnd);
        float pitchTarget = trackTarget(pitchAim, raw.pitch, false, rnd);

        aimTargetYaw = yawTarget;
        aimTargetPitch = pitchTarget;
        aimLocked = true;

        float yawErr = RotationUtils.wrapAngleDifference(aimYaw, yawTarget);
        float pitchErr = pitchTarget - aimPitch;

        aimYaw = MathHelper.wrapAngleTo180_float(aimYaw + stepAxis(yawAim, p[0], yawErr, true, rnd));
        aimPitch = MathHelper.clamp(aimPitch + stepAxis(pitchAim, p[1], pitchErr, false, rnd), -90.0F, 90.0F);

        return emit(rnd);
    }

       
                                                                                           
                                                                                        
                                                                                           
       
    public boolean isAimSettled(float yawTolerance, float pitchTolerance) {
        if (!aimLocked) {
            return false;
        }
        return Math.abs(RotationUtils.wrapAngleDifference(currentRotation.yaw, aimTargetYaw)) <= yawTolerance
                && Math.abs(aimPitch - aimTargetPitch) <= pitchTolerance;
    }

    private void rerollAimOffset(ThreadLocalRandom rnd, boolean freshTarget) {
        double scale = freshTarget ? 0.6 : 1.0;

        aimOffset.x = (rnd.nextDouble() * 2.0 - 1.0) * AIM_OFFSET_XZ * scale;
        aimOffset.z = (rnd.nextDouble() * 2.0 - 1.0) * AIM_OFFSET_XZ * scale;
        aimOffset.y = (rnd.nextDouble() * 2.0 - 1.0) * AIM_OFFSET_Y * scale;

        aimOffsetTicks = 6 + rnd.nextInt(11);
    }

    private Rotation emit(ThreadLocalRandom rnd) {
        float yawOffset = humanize(yawWander, true, rnd);
        float pitchOffset = humanize(pitchWander, false, rnd);

        float wrappedTarget = MathHelper.wrapAngleTo180_float(aimYaw + yawOffset);
        lastEmittedYaw = lastEmittedYaw
                + RotationUtils.wrapAngleDifference(lastEmittedYaw, wrappedTarget);
        lastEmittedPitch = MathHelper.clamp(aimPitch + pitchOffset, -90.0F, 90.0F);
        currentRotation.yaw = lastEmittedYaw;
        currentRotation.pitch = lastEmittedPitch;
        return currentRotation;
    }

    private static float advanceTremor(TremorState t, float hz, float deg, ThreadLocalRandom rnd) {
        float twoPi = (float) (2.0 * Math.PI);

        t.phase += twoPi * hz / 20.0f * (1.0f + (rnd.nextFloat() - 0.5f) * 0.06f);
        if (t.phase > twoPi) {
            t.phase -= twoPi;
        }

        float target = deg * (0.6f + rnd.nextFloat() * 0.8f);
        t.amp += (target - t.amp) * 0.02f;

        t.band = t.band * TREMOR_BAND_PHI + (float) rnd.nextGaussian() * TREMOR_BAND_SIGMA;

        return t.amp * (float) Math.sin(t.phase) + t.band;
    }

    private float humanize(WanderState w, boolean isYaw, ThreadLocalRandom rnd) {
        float scale = isYaw ? 1.0f : 0.80f;

        w.phi = MathHelper.clamp(w.phi + (float) rnd.nextGaussian() * 0.055f, 0.40f, 0.95f);
        w.sigma = MathHelper.clamp(
                w.sigma * (0.90f + rnd.nextFloat() * 0.20f) + (float) rnd.nextGaussian() * 0.018f,
                0.03f, 0.50f);
        w.tail = MathHelper.clamp(w.tail + (float) rnd.nextGaussian() * 0.012f, 0.01f, 0.08f);
        w.correctionP = MathHelper.clamp(
                w.correctionP + (float) rnd.nextGaussian() * 0.004f, 0.002f, 0.06f);
        w.share = MathHelper.clamp(w.share + (float) rnd.nextGaussian() * 0.030f, -0.22f, 0.22f);

        float magnitude = Math.min(1.5f, Math.abs(w.offset));
        float pull = w.phi * (1f - 0.22f * magnitude);

        float innovation = heavyTail(rnd, w.tail) * w.sigma * scale;
        if (!isYaw) {
            innovation = enforceMouseGrid(innovation, rnd);
        }
        w.offset = w.offset * pull + innovation;

        float tremor = isYaw
                ? advanceTremor(yawTremor, TREMOR_HZ_YAW, TREMOR_DEG_YAW, rnd)
                : advanceTremor(pitchTremor, TREMOR_HZ_PITCH, TREMOR_DEG_PITCH, rnd);

        return w.offset + sharedDrift * w.share + tremor;
    }

    private static float enforceMouseGrid(float innovation, ThreadLocalRandom rnd) {
        float quantum = RotationUtils.gcdQuantum();
        if (!(quantum > 0f) || Float.isNaN(quantum)) {
            return innovation;
        }

        if (Math.abs(innovation) >= quantum) {
            return innovation;
        }

        float direction = Math.abs(innovation) > 1.0e-4f
                ? Math.signum(innovation)
                : (rnd.nextBoolean() ? 1f : -1f);


        return direction * quantum;
    }

    private static float heavyTail(ThreadLocalRandom rnd, float tail) {
        float g = (float) rnd.nextGaussian();
        if (rnd.nextFloat() < tail) {
            g *= 1.4f + rnd.nextFloat() * 1.0f;
        }
        return g;
    }

    private float trackTarget(AimState s, float raw, boolean isYaw, ThreadLocalRandom rnd) {
        s.gain = MathHelper.clamp(s.gain + (float) rnd.nextGaussian() * 0.006f, 0.30f, 0.62f);
        float alpha = s.gain;
        if (Float.isNaN(s.filter)) {
            s.filter = raw;
        } else if (isYaw) {
            float d = RotationUtils.wrapAngleDifference(s.filter, raw);
            s.filter = MathHelper.wrapAngleTo180_float(s.filter + d * alpha);
        } else {
            s.filter = s.filter + (raw - s.filter) * alpha;
        }
        return s.filter;
    }

    private float stepAxis(AimState s, AxisParams p, float err, boolean isYaw, ThreadLocalRandom rnd) {
        s.knee = MathHelper.clamp(s.knee + (float) rnd.nextGaussian() * 0.004f, 0.72f, 0.88f);
        s.noise = s.noise * NOISE_PHI + (float) rnd.nextGaussian() * NOISE_SIGMA;
        float damp = p.damp;
        if (Math.abs(s.vel) > p.maxVel * p.overP) {
            damp *= 1f - p.overMag * (0.5f + rnd.nextFloat() * 0.5f);
        }
        float spring = p.freq * p.freq * err;
        float accelCommand = spring - 2f * damp * p.freq * s.vel + s.noise;
        s.accel += (accelCommand - s.accel) * ACCEL_BLEND;
        s.vel = softLimit(s.vel + s.accel, p.maxVel, s.knee);
        float step = s.vel;
        float brake = BRAKE_ACCEL_RATIO * p.maxVel;
        float stopStep = (float) Math.sqrt(brake * brake + 2f * brake * Math.abs(err)) - brake;
        if (err != 0f && Math.signum(step) == Math.signum(err) && Math.abs(step) > stopStep) {
            step = Math.copySign(stopStep, step);
        }

        return step;
    }

    private static float softLimit(float vel, float maxVel, float kneeRatio) {
        float abs = Math.abs(vel);
        float knee = maxVel * kneeRatio;
        if (abs <= knee) return vel;
        float margin = maxVel - knee;
        return Math.signum(vel) * (knee + (float) Math.tanh((abs - knee) / margin) * margin);
    }

    private AxisParams[] paramsFor(String mode) {
        switch (mode) {
            case "Test":
            case "Test2":
                return new AxisParams[]{
                        new AxisParams(30.0F, 1.10F, 0.80F, 0.15F, 0.12F),
                        new AxisParams(19.0F, 0.95F, 0.84F, 0.15F, 0.12F)};
            case "NCP":
                return new AxisParams[]{
                        new AxisParams(34.0F, 1.20F, 0.78F, 0.15F, 0.12F),
                        new AxisParams(22.0F, 1.05F, 0.82F, 0.15F, 0.12F)};
            case "AAC":
                return new AxisParams[]{
                        new AxisParams(28.0F, 1.05F, 0.78F, 0.15F, 0.12F),
                        new AxisParams(18.0F, 0.92F, 0.84F, 0.15F, 0.12F)};
            case "Smooth":
                return new AxisParams[]{
                        new AxisParams(24.0F, 0.95F, 0.78F, 0.15F, 0.12F),
                        new AxisParams(16.0F, 0.85F, 0.84F, 0.15F, 0.12F)};
            case "LockView":
                return new AxisParams[]{
                        new AxisParams(36.0F, 1.20F, 0.76F, 0.15F, 0.12F),
                        new AxisParams(24.0F, 1.10F, 0.80F, 0.15F, 0.12F)};
            case "Human":
                return new AxisParams[]{
                        new AxisParams(26.0F, 1.00F, 0.78F, 0.15F, 0.12F),
                        new AxisParams(17.0F, 0.88F, 0.84F, 0.15F, 0.12F)};
            default:
                return null;
        }
    }
}
