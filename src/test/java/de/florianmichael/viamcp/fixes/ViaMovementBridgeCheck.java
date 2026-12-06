package de.florianmichael.viamcp.fixes;

import com.viaversion.viabackwards.protocol.v1_21_2to1_21.Protocol1_21_2To1_21;
import com.viaversion.viabackwards.protocol.v1_21_2to1_21.storage.BackwardsStorables1_21_2;
import com.viaversion.viabackwards.protocol.v1_21_2to1_21.storage.PlayerStorage;
import com.viaversion.viabackwards.protocol.v1_21_2to1_21.task.PlayerPacketsTickTask;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.protocol.ProtocolPathEntry;
import com.viaversion.viaversion.api.protocol.packet.ServerboundPacketType;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.packet.provider.PacketTypeMap;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.connection.UserConnectionImpl;
import com.viaversion.viaversion.protocol.ProtocolPipelineImpl;
import com.viaversion.viaversion.protocols.v1_16_1to1_16_2.packet.ServerboundPackets1_16_2;
import com.viaversion.viaversion.protocols.v1_21to1_21_2.storage.ClientVehicleStorage;
import de.florianmichael.vialoadingbase.ViaLoadingBase;
import de.florianmichael.vialoadingbase.netty.VLBPipeline;
import de.florianmichael.vialoadingbase.netty.handler.VLBViaEncodeHandler;
import de.florianmichael.vialoadingbase.platform.ViaVersionPlatformImpl;
import de.florianmichael.vialoadingbase.util.VLBTask;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CInputPacket;
import net.minecraft.network.play.client.CPlayerPacket;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Permission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Standalone offline replay: real native 754 packets, full Via paths, production codec and tick task. */
public final class ViaMovementBridgeCheck {
    private static int assertions;
    private static ViaVersionPlatformImpl platform;

    public static void main(String[] args) {
        int exit = 0;
        try {
            System.setProperty("log4j2.disable.jmx", "true");
            System.setSecurityManager(new SecurityManager() {
                @Override public void checkPermission(Permission permission) { }
                @Override public void checkConnect(String host, int port) { throw new SecurityException("Movement replay forbids sockets/DNS"); }
                @Override public void checkListen(int port) { throw new SecurityException("Movement replay forbids listeners"); }
                @Override public void checkAccept(String host, int port) { throw new SecurityException("Movement replay forbids accepts"); }
            });
            Path config = Files.createTempDirectory("sigma-via-movement-");
            Path viaConfig = Files.createDirectories(config.resolve("ViaLoadingBase"));
            Files.write(viaConfig.resolve("viaversion.yml"),
                    "checkforupdates: false\ncheck-for-updates: false\n".getBytes(StandardCharsets.UTF_8));
            ViaLoadingBase.ViaLoadingBaseBuilder.create().runDirectory(config.toFile()).nativeVersion(754).build();
            for (Protocol<?, ?, ?, ?> protocol : Via.getManager().getProtocolManager().getProtocols()) {
                Via.getManager().getProtocolManager().completeMappingDataLoading(protocol.getClass());
            }
            platform = (ViaVersionPlatformImpl) Via.getPlatform();
            VLBTask task = platform.runRepeatingSync(new PlayerPacketsTickTask(), 1);
            require(task.getObject() instanceof Runnable, "Native player task has no independent scheduler timer");
            VLBTask async = platform.runRepeatingAsync(new PlayerPacketsTickTask(), 1);
            require(task.getStatus() == com.viaversion.viaversion.api.scheduler.TaskStatus.STOPPED,
                    "Replacing player task cancels the previous real-tick registration");
            require(async.getObject() instanceof Runnable, "Async registration also intercepts the native player task");
            require(ViaVersionPlatformImpl.createVersionList().containsAll(Arrays.asList(ProtocolVersion.v26_1, ProtocolVersion.v26_2)),
                    "Menu includes 26.1 and 26.2");
            require(ViaVersionPlatformImpl.createVersionList().stream().noneMatch(version -> version.newerThan(ProtocolVersion.v26_2)),
                    "Menu never offers a version newer than 26.2");
            flagsAndOrder(ProtocolVersion.v26_2);
            consecutiveMovements();
            inputAndLifecycle();
            replacementPlayerReleasesInput();
            connectionIsolation();
            scopeChecks();
            System.out.println("PASS ViaMovementBridgeCheck (" + assertions
                    + " assertions; real native754 codec paths; no sockets, Minecraft singleton or OpenGL)");
        } catch (Throwable failure) {
            failure.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void flagsAndOrder(ProtocolVersion target) throws Exception {
        try (Fixture fixture = new Fixture(target)) {
            Object player = new Object();
            fixture.input(1, player, false);
            fixture.move(new CPlayerPacket.PositionRotationPacket(2D, 64D, -3D, 20F, -10F, true), true);
            fixture.end();
            List<Wire> wire = fixture.drain();
            require(names(wire).equals(Arrays.asList("PLAYER_INPUT", "MOVE_PLAYER_POS_ROT", "CLIENT_TICK_END")),
                    "Native input precedes movement and its real tick end for " + target + ": " + names(wire));
            require(wire.get(0).flags == 1 && wire.get(1).flags == 3, "Actual native key and collision flags reach " + target);
            require(wire.get(1).x == 2D && wire.get(1).y == 64D && wire.get(1).z == -3D,
                    "Collision rewriting preserves exact native positions for " + target);
            for (CPlayerPacket movement : Arrays.asList(new CPlayerPacket(false),
                    new CPlayerPacket.PositionPacket(5D, 66D, 9D, false),
                    new CPlayerPacket.RotationPacket(40F, 30F, false),
                    new CPlayerPacket.PositionRotationPacket(9D, 80D, 12D, 50F, 10F, false))) {
                fixture.move(movement, true);
                fixture.end();
                List<Wire> observed = fixture.drain();
                require(observed.size() == 2 && observed.get(0).flags == 2 && observed.get(1).name.equals("CLIENT_TICK_END"),
                        "Every movement variant preserves ground=false plus collision=true for " + target);
            }
            fixture.queue(() -> {
                ViaMovementBridge.captureMovement(fixture.user, true);
                // Model a movement cancelled before/inside Via, including disabled translation.
                fixture.user.setActive(false);
                ViaMovementBridge.finishMovement(fixture.user);
                fixture.user.setActive(true);
            });
            fixture.rawMovement(new CPlayerPacket(true));
            fixture.end();
            wire = fixture.drain();
            require(wire.get(0).flags == 1, "Cancelled collision snapshot cannot contaminate the following packet for " + target);
            fixture.queue(() -> {
                ByteBuf unrelated = Unpooled.buffer();
                try {
                    Types.VAR_INT.writePrimitive(unrelated, fixture.types.typeByName("ACCEPT_TELEPORTATION").getId());
                    Types.VAR_INT.writePrimitive(unrelated, 123);
                    int reader = unrelated.readerIndex(), writer = unrelated.writerIndex(), refs = unrelated.refCnt();
                    byte tail = unrelated.getByte(writer - 1);
                    ViaMovementBridge.captureMovement(fixture.user, true);
                    ViaMovementBridge.rewriteMovementFlags(fixture.user, unrelated);
                    require(unrelated.getByte(writer - 1) == tail, "Teleport ids are never movement flags for " + target);
                    require(unrelated.readerIndex() == reader && unrelated.writerIndex() == writer && unrelated.refCnt() == refs,
                            "Inspection preserves ByteBuf indices and ownership for " + target);
                } finally {
                    ViaMovementBridge.finishMovement(fixture.user);
                    unrelated.release();
                }
            });
            fixture.drain();
        }
    }

    private static void consecutiveMovements() throws Exception {
        try (Fixture fixture = new Fixture(ProtocolVersion.v26_2)) {
            Object player = new Object();
            fixture.input(5, player, false);
            fixture.move(new CPlayerPacket.PositionRotationPacket(1D, 64D, 2D, 30F, 10F, true), true);
            fixture.move(new CPlayerPacket.PositionPacket(2D, 65D, 3D, false), false);
            fixture.move(new CPlayerPacket.RotationPacket(60F, 20F, false), true);
            List<Wire> beforeEnd = fixture.drain();
            require(names(beforeEnd).equals(Arrays.asList("PLAYER_INPUT", "MOVE_PLAYER_POS_ROT", "MOVE_PLAYER_POS", "MOVE_PLAYER_ROT")),
                    "Consecutive native movement is preserved without a guessed early tick: " + names(beforeEnd));
            require(beforeEnd.get(1).flags == 3 && beforeEnd.get(2).flags == 0 && beforeEnd.get(3).flags == 2,
                    "Each same-tick movement keeps its own ground and collision snapshot");
            fixture.end();
            require(names(fixture.drain()).equals(Arrays.asList("CLIENT_TICK_END")), "One real boundary closes all same-tick movement");
            fixture.end();
            require(names(fixture.drain()).equals(Arrays.asList("CLIENT_TICK_END")), "A stationary real tick still closes exactly once");
        }
    }

    private static void inputAndLifecycle() throws Exception {
        try (Fixture fixture = new Fixture(ProtocolVersion.v26_2)) {
            Object a = new Object(), b = new Object();
            fixture.input(0, a, false);
            fixture.end();
            require(names(fixture.drain()).equals(Arrays.asList("CLIENT_TICK_END")), "Initial EMPTY sends only the real tick end");
            for (int flags : new int[]{3, 3, 12, 16, 0}) {
                fixture.input(flags, a, false);
                fixture.end();
            }
            List<Wire> wire = fixture.drain();
            require(inputFlags(wire).equals(Arrays.asList(3, 12, 16, 0)),
                    "Opposite keys, held jump and release retain change-only input: " + inputFlags(wire) + "; " + names(wire));
            require(count(wire, "CLIENT_TICK_END") == 5, "No movement and unchanged input still produce one end per real tick");
            fixture.input(1, a, false);
            fixture.end();
            fixture.drain();
            fixture.input(1, b, false);
            fixture.end();
            require(inputFlags(fixture.drain()).equals(Arrays.asList(1)), "Replacement native player reasserts held input");
            fixture.queue(() -> fixture.user.getProtocolInfo().setServerState(State.CONFIGURATION));
            fixture.input(64, b, false);
            fixture.end();
            require(fixture.drain().isEmpty(), "Configuration is silent for captured input and native tick end");
            fixture.queue(() -> fixture.user.getProtocolInfo().setServerState(State.PLAY));
            fixture.input(1, b, false);
            fixture.end();
            require(inputFlags(fixture.drain()).equals(Arrays.asList(1)), "Returning PLAY forces held input resync");
            fixture.queue(() -> fixture.storables().setClientVehicleStorage(new ClientVehicleStorage(42)));
            fixture.input(1, b, true);
            fixture.ridingInput();
            fixture.end();
            wire = fixture.drain();
            require(names(wire).equals(Arrays.asList("PLAYER_INPUT", "CLIENT_TICK_END")),
                    "Vehicle CInputPacket retains its single translated input and one fallback end");
            require(inputFlags(wire).equals(Arrays.asList(17)), "Mounted native forward/jump input survives the existing translation");
            fixture.queue(() -> fixture.storables().setClientVehicleStorage(null));
            fixture.input(1, b, false);
            fixture.end();
            require(inputFlags(fixture.drain()).equals(Arrays.asList(1)), "Dismount reasserts unchanged native foot input");
            fixture.move(new CPlayerPacket.PositionPacket(0D, 64.42D, 1D, false), false);
            fixture.end();
            wire = fixture.drain();
            require(count(wire, "PLAYER_INPUT") == 0, "Movement deltas never reactivate the proxy input heuristic");
        }
    }

    private static void replacementPlayerReleasesInput() throws Exception {
        try (Fixture fixture = new Fixture(ProtocolVersion.v26_2)) {
            Object previous = new Object(), replacement = new Object();
            fixture.input(1, previous, false);
            fixture.end();
            fixture.drain();
            fixture.input(0, replacement, false);
            fixture.end();
            List<Wire> wire = fixture.drain();
            require(inputFlags(wire).equals(Arrays.asList(0)), "Replacement native player explicitly releases previous held keys");
            require(names(wire).equals(Arrays.asList("PLAYER_INPUT", "CLIENT_TICK_END")),
                    "Replacement EMPTY input precedes its real tick end");
            fixture.input(0, replacement, false);
            fixture.end();
            require(names(fixture.drain()).equals(Arrays.asList("CLIENT_TICK_END")),
                    "Replacement EMPTY input returns to change-only deduplication");
        }
    }

    private static void connectionIsolation() throws Exception {
        try (Fixture a = new Fixture(ProtocolVersion.v26_2); Fixture b = new Fixture(ProtocolVersion.v26_2)) {
            a.input(1, new Object(), false);
            b.input(16, new Object(), false);
            a.move(new CPlayerPacket(true), true);
            b.move(new CPlayerPacket(true), false);
            platform.onClientTickEnd();
            List<Wire> aw = a.drain(), bw = b.drain();
            require(inputFlags(aw).equals(Arrays.asList(1)) && inputFlags(bw).equals(Arrays.asList(16)),
                    "Simultaneous translated connections own independent input state");
            require(aw.get(1).flags == 3 && bw.get(1).flags == 1, "Simultaneous connections own independent collision snapshots");
            require(count(aw, "CLIENT_TICK_END") == 1 && count(bw, "CLIENT_TICK_END") == 1,
                    "One real platform boundary reaches every registered connection exactly once");
        }
    }

    private static void scopeChecks() throws Exception {
        require(!ViaMovementBridge.isModernConnection(null) && !ViaMovementBridge.isPlayState(null), "Missing connections are inactive");
        try (Fixture fixture = new Fixture(ProtocolVersion.v26_2)) {
            for (State state : new State[]{State.HANDSHAKE, State.LOGIN, State.CONFIGURATION}) {
                fixture.user.getProtocolInfo().setClientState(state);
                require(!ViaMovementBridge.isModernConnection(fixture.user) && !ViaMovementBridge.isPlayState(fixture.user), "Client prePLAY is inactive: " + state);
                fixture.user.getProtocolInfo().setClientState(State.PLAY);
                fixture.user.getProtocolInfo().setServerState(state);
                require(!ViaMovementBridge.isModernConnection(fixture.user) && !ViaMovementBridge.isPlayState(fixture.user), "Server prePLAY is inactive: " + state);
                fixture.user.getProtocolInfo().setServerState(State.PLAY);
            }
            fixture.user.setPendingDisconnect(true);
            require(!ViaMovementBridge.isModernConnection(fixture.user) && !ViaMovementBridge.isPlayState(fixture.user), "Pending disconnect rejects native movement work");
            fixture.user.setPendingDisconnect(false);
            fixture.user.setActive(false);
            require(!ViaMovementBridge.isModernConnection(fixture.user), "Inactive translation is outside bridge scope");
            fixture.user.setActive(true);
            fixture.user.getProtocolInfo().setProtocolVersion(ProtocolVersion.v1_8);
            require(!ViaMovementBridge.isModernConnection(fixture.user), "Other native versions remain outside 754 bridge scope");
            fixture.user.getProtocolInfo().setProtocolVersion(ProtocolVersion.v1_16_4);
            fixture.user.getProtocolInfo().setServerProtocolVersion(ProtocolVersion.v1_21);
            require(!ViaMovementBridge.isModernConnection(fixture.user), "Pre-1.21.2 targets retain their native behavior");
        }
    }

    private interface Checked { void run() throws Exception; }

    private static final class Fixture implements AutoCloseable {
        final EmbeddedChannel channel;
        final UserConnectionImpl user;
        final PacketTypeMap<? extends ServerboundPacketType> types;
        Throwable failure;

        Fixture(ProtocolVersion target) throws Exception {
            ChannelDuplexHandler anchor = new ChannelDuplexHandler();
            channel = new EmbeddedChannel(anchor);
            user = new UserConnectionImpl(channel, true);
            user.getProtocolInfo().setProtocolVersion(ProtocolVersion.v1_16_4);
            user.getProtocolInfo().setServerProtocolVersion(target);
            user.getProtocolInfo().setUuid(UUID.randomUUID());
            new ProtocolPipelineImpl(user);
            List<ProtocolPathEntry> path = Via.getManager().getProtocolManager().getProtocolPath(ProtocolVersion.v1_16_4, target);
            require(path != null && !path.isEmpty(), "Real native754 path exists for " + target);
            List<Protocol> protocols = new ArrayList<>();
            for (ProtocolPathEntry entry : path) protocols.add(entry.protocol());
            user.getProtocolInfo().getPipeline().add(protocols);
            user.getProtocolInfo().setClientState(State.PLAY);
            user.getProtocolInfo().setServerState(State.PLAY);
            // Explicit fixture boundary: omit Join Game/world creation, assigning only its entity id.
            for (var tracker : user.getEntityTrackers()) tracker.setClientEntityId(1);
            require(user.get(PlayerStorage.class) != null, "Full path initializes real PlayerStorage for " + target);
            channel.pipeline().addBefore(channel.pipeline().context(anchor).name(), VLBPipeline.VIA_ENCODER_HANDLER_NAME,
                    new VLBViaEncodeHandler(user));
            types = path.get(path.size() - 1).protocol().getPacketTypesProvider().mappedServerboundPacketTypes().get(State.PLAY);
            Via.getManager().getConnectionManager().onLoginSuccess(user);
        }

        com.viaversion.viabackwards.protocol.v1_21_2to1_21.storage.BackwardsStorables1_21_2 storables() {
            return user.storables(Protocol1_21_2To1_21.class);
        }

        void queue(Checked action) {
            channel.eventLoop().execute(() -> {
                try { action.run(); } catch (Throwable thrown) { failure = thrown; }
            });
        }

        void input(int flags, Object player, boolean passenger) {
            queue(() -> ViaMovementBridge.captureInput(user, flags, player, passenger));
        }

        void move(CPlayerPacket packet, boolean collision) {
            queue(() -> {
                ViaMovementBridge.captureMovement(user, collision);
                writeMovement(packet);
            });
        }

        void rawMovement(CPlayerPacket packet) {
            queue(() -> writeMovement(packet));
        }

        void ridingInput() {
            queue(() -> {
                ByteBuf bytes = Unpooled.buffer();
                Types.VAR_INT.writePrimitive(bytes, ServerboundPackets1_16_2.PLAYER_INPUT.getId());
                new CInputPacket(0F, 1F, true, false).writePacketData(new PacketBuffer(bytes));
                channel.writeAndFlush(bytes).addListener(future -> {
                    if (!future.isSuccess()) failure = future.cause();
                });
            });
        }

        void writeMovement(CPlayerPacket packet) throws Exception {
            ServerboundPackets1_16_2 type = packet instanceof CPlayerPacket.PositionRotationPacket ? ServerboundPackets1_16_2.MOVE_PLAYER_POS_ROT
                    : packet instanceof CPlayerPacket.PositionPacket ? ServerboundPackets1_16_2.MOVE_PLAYER_POS
                    : packet instanceof CPlayerPacket.RotationPacket ? ServerboundPackets1_16_2.MOVE_PLAYER_ROT
                    : ServerboundPackets1_16_2.MOVE_PLAYER_STATUS_ONLY;
            ByteBuf bytes = Unpooled.buffer();
            Types.VAR_INT.writePrimitive(bytes, type.getId());
            packet.writePacketData(new PacketBuffer(bytes));
            channel.writeAndFlush(bytes).addListener(future -> {
                if (!future.isSuccess()) failure = future.cause();
            });
        }

        void end() { platform.onClientTickEnd(); }

        List<Wire> drain() throws Exception {
            channel.runPendingTasks();
            if (failure != null) throw new AssertionError("Unexpected native replay failure", failure);
            List<Wire> packets = new ArrayList<>();
            Object value;
            while ((value = channel.readOutbound()) != null) {
                require(value instanceof ByteBuf, "Actual wire output is a ByteBuf");
                ByteBuf bytes = (ByteBuf) value;
                try {
                    ServerboundPacketType type = types.typeById(Types.VAR_INT.readPrimitive(bytes));
                    require(type != null, "Final wire id belongs to the negotiated target");
                    Wire wire = new Wire(type.getName());
                    switch (wire.name) {
                        case "MOVE_PLAYER_POS": case "MOVE_PLAYER_POS_ROT":
                            wire.x = bytes.readDouble(); wire.y = bytes.readDouble(); wire.z = bytes.readDouble();
                    }
                    if (wire.name.equals("MOVE_PLAYER_POS_ROT") || wire.name.equals("MOVE_PLAYER_ROT")) {
                        bytes.readFloat(); bytes.readFloat();
                    }
                    if (wire.name.startsWith("MOVE_PLAYER_") || wire.name.equals("PLAYER_INPUT")) wire.flags = bytes.readUnsignedByte();
                    require(!bytes.isReadable(), "Exact final body consumption: " + wire.name);
                    packets.add(wire);
                } finally { bytes.release(); }
            }
            return packets;
        }

        @Override public void close() {
            Via.getManager().getConnectionManager().onDisconnect(user);
            channel.finishAndReleaseAll();
        }
    }

    private static final class Wire {
        final String name;
        int flags = -1;
        double x, y, z;
        Wire(String name) { this.name = name; }
    }

    private static List<String> names(List<Wire> wire) {
        List<String> names = new ArrayList<>();
        for (Wire packet : wire) names.add(packet.name);
        return names;
    }

    private static List<Integer> inputFlags(List<Wire> wire) {
        List<Integer> flags = new ArrayList<>();
        for (Wire packet : wire) if (packet.name.equals("PLAYER_INPUT")) flags.add(packet.flags);
        return flags;
    }

    private static int count(List<Wire> wire, String name) {
        int count = 0;
        for (Wire packet : wire) if (packet.name.equals(name)) count++;
        return count;
    }

    private static void require(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
