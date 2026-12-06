package net.minecraft.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.play.client.CPlayerPacket;

/** Packet-level regressions; no Minecraft instance, OpenGL context, or server required. */
public final class MovementPacketStreamCheck {
    private static int checks;

    public static void main(String[] args) throws Exception {
        repeatedLookKeepsGroundAndBoundary();
        legacyHeartbeatKeepsNewRotation();
        repeatedLookKeepsPosition();
        modernPacketsDoNotAcquireLegacyPositions();
        resetAndSeparateConnections();
        passengerSentinelDoesNotBecomeWalkingPosition();
        ridingLookDoesNotAcquireWalkingHeartbeat();
        collisionMetadataDoesNotChangeNativeWireFormat();
        System.out.println("MovementPacketStreamCheck: " + checks + " checks passed");
    }

    private static void repeatedLookKeepsGroundAndBoundary() throws Exception {
        MovementPacketStream stream = new MovementPacketStream();
        stream.normalize(new CPlayerPacket.PositionRotationPacket(10, 64, 20, 35, -12, true), true);
        CPlayerPacket result = stream.normalize(new CPlayerPacket.RotationPacket(35, -12, false), true);
        require(result != null && result.getClass() == CPlayerPacket.class, "duplicate look retains a status boundary");
        require(!result.isOnGround(), "walking off a ledge must not lose onGround=false");
        PacketBuffer bytes = encode(result);
        try {
            require(bytes.readableBytes() == 1 && bytes.readUnsignedByte() == 0, "status serializes the new ground state");
        } finally { bytes.release(); }
        result = stream.normalize(new CPlayerPacket.RotationPacket(36, -12, true), true);
        require(result instanceof CPlayerPacket.RotationPacket && result.getYaw(0) == 36, "changed look is preserved");
    }

    private static void legacyHeartbeatKeepsNewRotation() throws Exception {
        MovementPacketStream stream = new MovementPacketStream();
        stream.normalize(new CPlayerPacket.PositionRotationPacket(10, 64, 20, 35, -12, true), true);
        for (int i = 0; i < 20; i++) {
            require(stream.normalize(new CPlayerPacket(true), true).getClass() == CPlayerPacket.class,
                    "twenty legacy status packets stay status packets");
        }
        CPlayerPacket result = stream.normalize(new CPlayerPacket.RotationPacket(90, 22, false), true);
        require(result instanceof CPlayerPacket.PositionRotationPacket, "heartbeat promotion retains the new look");
        PacketBuffer bytes = encode(result);
        try {
            require(bytes.readableBytes() == 33, "promoted position+rotation wire length");
            require(bytes.readDouble() == 10 && bytes.readDouble() == 64 && bytes.readDouble() == 20,
                    "heartbeat uses last wire coordinates");
            require(bytes.readFloat() == 90 && bytes.readFloat() == 22 && bytes.readUnsignedByte() == 0,
                    "promotion retains exact rotation and ground values");
        } finally { bytes.release(); }
        require(stream.normalize(new CPlayerPacket.RotationPacket(90, 22, true), true).getClass() == CPlayerPacket.class,
                "promoted look is recorded in actual stream history");
    }

    private static void repeatedLookKeepsPosition() {
        MovementPacketStream stream = new MovementPacketStream();
        stream.normalize(new CPlayerPacket.PositionRotationPacket(10, 64, 20, 35, -12, true), false);
        CPlayerPacket result = stream.normalize(new CPlayerPacket.PositionRotationPacket(11, 65, 21, 35, -12, false), false);
        require(result instanceof CPlayerPacket.PositionPacket, "duplicate C06 look retains its position");
        require(result.getX(0) == 11 && result.getY(0) == 65 && result.getZ(0) == 21 && !result.isOnGround(),
                "duplicate C06 retains all position and ground values");
    }

    private static void modernPacketsDoNotAcquireLegacyPositions() {
        MovementPacketStream stream = new MovementPacketStream();
        stream.normalize(new CPlayerPacket.PositionPacket(10, 64, 20, true), false);
        for (int i = 0; i < 80; i++) {
            CPlayerPacket result = stream.normalize(new CPlayerPacket.RotationPacket(i, 0, true), false);
            require(!(result instanceof CPlayerPacket.PositionPacket)
                    && !(result instanceof CPlayerPacket.PositionRotationPacket), "modern look does not inject positions");
        }
    }

    private static void resetAndSeparateConnections() {
        MovementPacketStream first = new MovementPacketStream();
        MovementPacketStream second = new MovementPacketStream();
        first.normalize(new CPlayerPacket.RotationPacket(35, -12, true), true);
        require(second.normalize(new CPlayerPacket.RotationPacket(35, -12, true), true) instanceof CPlayerPacket.RotationPacket,
                "another connection has independent look history");
        first.reset();
        require(first.normalize(new CPlayerPacket.RotationPacket(35, -12, true), true) instanceof CPlayerPacket.RotationPacket,
                "teleport/respawn reset accepts its first look");
        for (int i = 0; i < 30; i++) {
            require(first.normalize(new CPlayerPacket(true), true).getClass() == CPlayerPacket.class,
                    "no fabricated coordinates before a wire position exists");
        }
    }

    private static void passengerSentinelDoesNotBecomeWalkingPosition() {
        MovementPacketStream stream = new MovementPacketStream();
        stream.normalize(new CPlayerPacket.PositionPacket(10, 64, 20, true), true);
        CPlayerPacket sentinel = new CPlayerPacket.PositionRotationPacket(0.5, -999, 0.7, 12, 5, false);
        require(stream.normalize(sentinel, true) == sentinel, "legacy passenger velocity packet remains untouched");
        for (int i = 0; i < 20; i++) stream.normalize(new CPlayerPacket(true), true);
        CPlayerPacket result = stream.normalize(new CPlayerPacket(true), true);
        require(result instanceof CPlayerPacket.PositionPacket && result.getY(0) == 64,
                "passenger sentinel does not overwrite walking coordinates");
    }

    private static void ridingLookDoesNotAcquireWalkingHeartbeat() {
        MovementPacketStream stream = new MovementPacketStream();
        stream.normalize(new CPlayerPacket.PositionPacket(10, 64, 20, true), true);
        for (int i = 0; i < 100; ++i) {
            CPlayerPacket look = new CPlayerPacket.RotationPacket(i, 0, false);
            require(stream.normalize(look, true, true) == look, "riding look never promotes old walking coordinates");
        }
        require(stream.normalize(new CPlayerPacket(false), true, false).getClass() == CPlayerPacket.class,
                "dismount waits for a fresh foot position");
    }

    private static void collisionMetadataDoesNotChangeNativeWireFormat() throws Exception {
        CPlayerPacket packet = new CPlayerPacket(false).withHorizontalCollision(true);
        require(packet.getHorizontalCollision(false), "collision metadata is retained locally");
        PacketBuffer bytes = encode(packet);
        try {
            require(bytes.readableBytes() == 1 && bytes.readUnsignedByte() == 0,
                    "native 754 encodes boolean ground, not modern flags");
        } finally { bytes.release(); }
    }

    private static PacketBuffer encode(CPlayerPacket packet) throws Exception {
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        packet.writePacketData(buffer);
        return buffer;
    }

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
