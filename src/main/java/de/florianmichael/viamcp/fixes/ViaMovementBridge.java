package de.florianmichael.viamcp.fixes;

import com.viaversion.viabackwards.protocol.v1_21_2to1_21.Protocol1_21_2To1_21;
import com.viaversion.viabackwards.protocol.v1_21_2to1_21.storage.BackwardsStorables1_21_2;
import com.viaversion.viabackwards.protocol.v1_21_2to1_21.storage.PlayerStorage;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.StorableObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.data.entity.EntityTracker;
import com.viaversion.viaversion.api.protocol.ProtocolPathEntry;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.ServerboundPacketType;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.packet.provider.PacketTypeMap;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v1_21to1_21_2.packet.ServerboundPackets1_21_2;
import com.viaversion.viaversion.protocols.v1_16_1to1_16_2.packet.ServerboundPackets1_16_2;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import net.minecraft.util.MovementInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.network.NetworkManager;

import java.lang.ref.WeakReference;
import java.util.List;

/** Native 754 input and movement flags which a protocol proxy cannot infer reliably. */
public final class ViaMovementBridge implements StorableObject {
    private int lastInput;
    private boolean inputDirty;
    private WeakReference<Object> playerIdentity;
    private Boolean movementCollision;
    private ProtocolVersion movementTarget;
    private PacketTypeMap<? extends ServerboundPacketType> movementTypes;

    private ViaMovementBridge() {
    }

    /** Only an active, translated native 1.16.4/5 connection owns these controls. */
    public static boolean isModernConnection(UserConnection user) {
        return isModernTarget(user) && isPlaying(user);
    }

    private static boolean isModernTarget(UserConnection user) {
        if (user == null || !user.isClientSide() || !user.isActive()
                || user.isPendingDisconnect() || !user.shouldTransformPacket()) return false;
        ProtocolInfo info = user.getProtocolInfo();
        return ProtocolVersion.v1_16_4.equals(info.protocolVersion())
                && info.serverProtocolVersion() != null
                && info.serverProtocolVersion().newerThanOrEqualTo(ProtocolVersion.v1_21_2)
                && info.getPipeline() != null
                && info.getPipeline().contains(Protocol1_21_2To1_21.class);
    }

    /** Movement from a native PLAY-only client must stay silent during modern configuration. */
    public static boolean isPlayState(UserConnection user) {
        return user != null && user.isActive() && !user.isPendingDisconnect() && isPlaying(user);
    }

    private static boolean isPlaying(UserConnection user) {
        ProtocolInfo info = user.getProtocolInfo();
        return info.getClientState() == State.PLAY && info.getServerState() == State.PLAY;
    }

    /** Copy controls on the game thread, after travel and before this tick's native packets. */
    public static void captureInput(NetworkManager manager, ClientPlayerEntity player) {
        if (manager == null || player == null) return;
        UserConnection user = manager.getViaUserConnection();
        if (user == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != player) return;
        MovementInput input = player.movementInput;
        int flags = (input.forwardKeyDown ? 1 : 0)
                | (input.backKeyDown ? 2 : 0)
                | (input.leftKeyDown ? 4 : 0)
                | (input.rightKeyDown ? 8 : 0)
                | (input.jump ? 16 : 0)
                | (input.sneaking ? 32 : 0)
                | (minecraft.gameSettings.keyBindSprint.isKeyDown() ? 64 : 0);
        boolean passenger = player.isPassenger();
        Channel channel = user.getChannel();
        if (channel == null || !channel.isOpen()) return;
        if (channel.eventLoop().inEventLoop()) captureInput(user, flags, player, passenger);
        else channel.eventLoop().execute(() -> captureInput(user, flags, player, passenger));
    }

    /** Connection-event-loop entry point; accepts copied values, never reads a later player tick. */
    public static void captureInput(UserConnection user, int flags, Object player, boolean passenger) {
        if (!isModernTarget(user)) return;
        ViaMovementBridge bridge = state(user);
        if (!isPlaying(user)) {
            bridge.inputDirty = true;
            return;
        }
        if (user.get(PlayerStorage.class) == null) return;
        if (player != null) {
            if (bridge.playerIdentity == null) {
                // Initial attachment must preserve a pending resync from a mounted first tick.
                bridge.playerIdentity = new WeakReference<>(player);
            } else if (bridge.playerIdentity.get() != player) {
                bridge.playerIdentity = new WeakReference<>(player);
                bridge.inputDirty = true;
                // A new player must reassert even EMPTY input and release the old player's keys.
            }
        }
        if (passenger || isPassenger(user)) {
            // Native CInputPacket has its own translation while mounted. Reassert on dismount.
            bridge.inputDirty = true;
            return;
        }
        flags &= 0x7F;
        if (flags == bridge.lastInput && !bridge.inputDirty) return;
        PacketWrapper packet = PacketWrapper.create(ServerboundPackets1_21_2.PLAYER_INPUT, user);
        packet.write(Types.BYTE, (byte) flags);
        // A synchronous pipeline write can re-enter callbacks; publish deduplication first.
        bridge.lastInput = flags;
        bridge.inputDirty = false;
        try {
            packet.sendToServer(Protocol1_21_2To1_21.class);
        } catch (RuntimeException | Error failure) {
            bridge.inputDirty = true;
            throw failure;
        }
    }

    /** Begin exactly one native movement write on its event loop; always pair with finishMovement. */
    public static void captureMovement(UserConnection user, boolean horizontalCollision) {
        if (isModernConnection(user)) state(user).movementCollision = horizontalCollision;
    }

    /** Rewrite the owned final wire buffer after Via's complete outgoing transformation. */
    public static void rewriteMovementFlags(UserConnection user, ByteBuf packet) throws Exception {
        if (!isModernConnection(user) || isPassenger(user)) return;
        ViaMovementBridge bridge = user.get(ViaMovementBridge.class);
        if (bridge == null || bridge.movementCollision == null || !packet.isReadable()) return;
        PacketTypeMap<? extends ServerboundPacketType> types = bridge.movementTypes(user);
        if (types == null) return;
        ByteBuf input = packet.duplicate();
        ServerboundPacketType type = types.typeById(Types.VAR_INT.readPrimitive(input));
        if (type == null) return;
        int bodyBytes;
        switch (type.getName()) {
            case "MOVE_PLAYER_POS": bodyBytes = 25; break;
            case "MOVE_PLAYER_POS_ROT": bodyBytes = 33; break;
            case "MOVE_PLAYER_ROT": bodyBytes = 9; break;
            case "MOVE_PLAYER_STATUS_ONLY": bodyBytes = 1; break;
            default: return;
        }
        // Never treat a teleport acknowledgement or an unfamiliar body as ordinary movement.
        if (input.readableBytes() != bodyBytes) return;
        int offset = packet.writerIndex() - 1;
        int flags = (packet.getUnsignedByte(offset) & ~2) | (bridge.movementCollision ? 2 : 0);
        packet.setByte(offset, flags);
    }

    /** Clear even when Via cancels a packet, a write fails, or translation has been disabled. */
    public static void finishMovement(UserConnection user) {
        if (user == null) return;
        ViaMovementBridge bridge = user.get(ViaMovementBridge.class);
        if (bridge != null) bridge.movementCollision = null;
    }

    /** Called by the platform's real game-tick task on this connection's event loop. */
    public static boolean finishTick(UserConnection user, PlayerStorage player) {
        if (!isModernTarget(user)) return false;
        ViaMovementBridge bridge = state(user);
        if (!isPlaying(user)) {
            bridge.inputDirty = true;
            bridge.movementCollision = null;
            return true;
        }
        if (player == null) return false;
        Protocol1_21_2To1_21 protocol = user.getProtocolInfo().getPipeline().getProtocol(Protocol1_21_2To1_21.class);
        EntityTracker tracker = user.getEntityTracker(protocol);
        if (tracker == null || !tracker.hasClientEntityId()) return true;
        if (isPassenger(user)) {
            bridge.inputDirty = true;
            bridge.movementCollision = null;
            return false;
        }
        // Suppress displacement-based input guessing; the real controls were already captured.
        if (player.endTick()) {
            PacketWrapper packet = PacketWrapper.create(ServerboundPackets1_21_2.CLIENT_TICK_END, user);
            packet.sendToServer(Protocol1_21_2To1_21.class);
        }
        return true;
    }

    /** Native 754 movement is serialized before Via changes the packet id and body. */
    public static boolean isNativeMovement(UserConnection user, ByteBuf packet) {
        if (!isModernConnection(user) || !packet.isReadable()) return false;
        int id = packet.getUnsignedByte(packet.readerIndex());
        return id == ServerboundPackets1_16_2.MOVE_PLAYER_POS.getId()
                || id == ServerboundPackets1_16_2.MOVE_PLAYER_POS_ROT.getId()
                || id == ServerboundPackets1_16_2.MOVE_PLAYER_ROT.getId()
                || id == ServerboundPackets1_16_2.MOVE_PLAYER_STATUS_ONLY.getId();
    }

    /** Leave closure to the real client tick instead of Via's consecutive-movement heuristic. */
    public static void movementTranslated(UserConnection user) {
        PlayerStorage player = user.get(PlayerStorage.class);
        if (player != null && !player.endTick()) player.endTick();
    }

    private static boolean isPassenger(UserConnection user) {
        BackwardsStorables1_21_2 storables = user.storables(Protocol1_21_2To1_21.class);
        return storables != null && storables.clientVehicleStorage() != null;
    }

    private PacketTypeMap<? extends ServerboundPacketType> movementTypes(UserConnection user) {
        ProtocolInfo info = user.getProtocolInfo();
        ProtocolVersion target = info.serverProtocolVersion();
        if (!target.equals(movementTarget)) {
            movementTarget = target;
            movementTypes = null;
            List<ProtocolPathEntry> path = Via.getManager().getProtocolManager()
                    .getProtocolPath(info.protocolVersion(), target);
            if (path != null && !path.isEmpty()) {
                movementTypes = path.get(path.size() - 1).protocol().getPacketTypesProvider()
                        .mappedServerboundPacketTypes().get(State.PLAY);
            }
        }
        return movementTypes;
    }

    private static ViaMovementBridge state(UserConnection user) {
        ViaMovementBridge bridge = user.get(ViaMovementBridge.class);
        if (bridge == null) {
            bridge = new ViaMovementBridge();
            user.put(bridge);
        }
        return bridge;
    }
}
