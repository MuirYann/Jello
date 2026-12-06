package net.minecraft.network;

import net.minecraft.network.play.client.CPlayerPacket;

/** Per-connection history of movement which actually reaches the channel event loop. */
public final class MovementPacketStream {
    private static final int MAX_LEGACY_PACKETS_WITHOUT_POSITION = 20;
    private int packetsWithoutPosition;
    private boolean hasPosition;
    private double x, y, z;
    private boolean hasRotation;
    private float yaw, pitch;

    /**
     * Preserve the movement boundary and ground state even when a module repeats a look.
     * Passenger movement bypasses walking history and heartbeat promotion.
     * Legacy heartbeat promotion uses the last wire position, never a newer render-thread
     * position, and preserves a new look carried by the packet being promoted.
     */
    public CPlayerPacket normalize(CPlayerPacket packet, boolean legacy) {
        return this.normalize(packet, legacy, false);
    }

    public CPlayerPacket normalize(CPlayerPacket packet, boolean legacy, boolean passenger) {
        if (passenger) {
            this.reset();
            return packet;
        }
        boolean position = packet instanceof CPlayerPacket.PositionPacket
                || packet instanceof CPlayerPacket.PositionRotationPacket;
        boolean rotation = packet instanceof CPlayerPacket.RotationPacket
                || packet instanceof CPlayerPacket.PositionRotationPacket;

        // The pre-1.9 passenger sentinel contains velocity, not a walking position.
        if (position && packet.getY(0.0D) == -999.0D) {
            return packet;
        }

        float nextYaw = packet.getYaw(this.yaw);
        float nextPitch = packet.getPitch(this.pitch);
        if (rotation && this.hasRotation && nextYaw == this.yaw && nextPitch == this.pitch) {
            rotation = false;
        }

        if (position) {
            this.x = packet.getX(0.0D);
            this.y = packet.getY(0.0D);
            this.z = packet.getZ(0.0D);
            this.hasPosition = true;
        } else if (legacy && this.hasPosition
                && this.packetsWithoutPosition >= MAX_LEGACY_PACKETS_WITHOUT_POSITION) {
            position = true;
        }

        this.packetsWithoutPosition = position ? 0 : this.packetsWithoutPosition + 1;
        if (rotation) {
            this.yaw = nextYaw;
            this.pitch = nextPitch;
            this.hasRotation = true;
        }

        boolean originalPosition = packet instanceof CPlayerPacket.PositionPacket
                || packet instanceof CPlayerPacket.PositionRotationPacket;
        boolean originalRotation = packet instanceof CPlayerPacket.RotationPacket
                || packet instanceof CPlayerPacket.PositionRotationPacket;
        if (position == originalPosition && rotation == originalRotation) {
            return packet;
        }
        if (position && rotation) {
            return new CPlayerPacket.PositionRotationPacket(this.x, this.y, this.z,
                    nextYaw, nextPitch, packet.isOnGround());
        }
        if (position) {
            return new CPlayerPacket.PositionPacket(this.x, this.y, this.z, packet.isOnGround());
        }
        return new CPlayerPacket(packet.isOnGround());
    }

    public void reset() {
        this.packetsWithoutPosition = 0;
        this.hasPosition = false;
        this.hasRotation = false;
        this.x = this.y = this.z = 0.0D;
        this.yaw = this.pitch = 0.0F;
    }
}
