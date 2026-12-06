package com.mentalfrostbyte.jello.util.game.player.tracker;

/**
 * Submitting-thread walking history. Only packets which passed cancellation and
 * PLAY checks may enter this accumulator; render/player lastReported fields are
 * deliberately not used as evidence that movement was submitted.
 */
public final class SubmittedMovementAccumulator {
    public record Snapshot(double x, double y, double z, float yaw, float pitch,
                           long generation, boolean hasPosition, boolean hasRotation) {
        private static Snapshot empty() {
            return new Snapshot(0.0D, 0.0D, 0.0D, 0.0F, 0.0F, -1L, false, false);
        }
    }

    private Object connection;
    private Object player;
    private boolean hasPosition;
    private boolean hasRotation;
    private double x, y, z;
    private float yaw, pitch;
    private Snapshot snapshot = Snapshot.empty();

    /** Identity changes must never inherit another connection/player's baseline. */
    public synchronized void bind(Object connection, Object player) {
        if (this.connection != connection || this.player != player) {
            this.connection = connection;
            this.player = player;
            this.reset();
        }
    }

    public synchronized void reset() {
        this.hasPosition = false;
        this.hasRotation = false;
        this.x = this.y = this.z = 0.0D;
        this.yaw = this.pitch = 0.0F;
        this.snapshot = Snapshot.empty();
    }

    /**
     * The native teleport handler applies the authoritative correction before
     * submitting its acknowledgement. Seed that baseline, but do not publish a
     * new movement generation until an actual walking packet is submitted.
     */
    public synchronized void seedCorrection(double x, double y, double z, float yaw, float pitch) {
        this.reset();
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch) || y == -999.0D) {
            return;
        }
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
        this.hasPosition = true;
        this.hasRotation = true;
    }

    /** Merge only the fields carried by this packet with the last submitted baseline. */
    public synchronized void submit(long generation, boolean position, double x, double y, double z,
                                    boolean rotation, float yaw, float pitch, boolean passenger) {
        if (passenger || (position && (y == -999.0D
                || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)))
                || (rotation && (!Float.isFinite(yaw) || !Float.isFinite(pitch)))) {
            this.reset();
            return;
        }
        if (position) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.hasPosition = true;
        }
        if (rotation) {
            this.yaw = yaw;
            this.pitch = pitch;
            this.hasRotation = true;
        }
        this.snapshot = new Snapshot(this.x, this.y, this.z, this.yaw, this.pitch,
                generation, this.hasPosition, this.hasRotation);
    }

    public synchronized Snapshot getSnapshot() {
        return this.snapshot;
    }
}
