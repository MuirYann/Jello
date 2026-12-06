package net.minecraft.network;

import net.minecraft.network.play.client.CPlayerPacket;

import java.util.function.Predicate;

/** Scoped feedback from the final, cancellation-checked channel submission path. */
public final class PacketSubmission {
    private static final ThreadLocal<Capture> CURRENT = new ThreadLocal<>();

    private PacketSubmission() { }

    public static Capture capture(NetworkManager connection, Predicate<IPacket<?>> matches) {
        Capture capture = new Capture(connection, matches, CURRENT.get());
        CURRENT.set(capture);
        return capture;
    }

    /** Called only after dispatch/PLAY checks, on the thread submitting the packet. */
    public static void dispatched(NetworkManager connection, IPacket<?> packet) {
        for (Capture capture = CURRENT.get(); capture != null; capture = capture.parent) {
            if (capture.connection != connection || !capture.matches.test(packet)) continue;
            capture.submitted = true;
            if (packet instanceof CPlayerPacket movement) {
                // Snapshot now: a listener may mutate a cancelled outer packet after a nested replay.
                Movement previous = capture.movement;
                capture.movement = new Movement(movement.getX(previous == null ? Double.NaN : previous.x),
                        movement.getY(previous == null ? Double.NaN : previous.y),
                        movement.getZ(previous == null ? Double.NaN : previous.z),
                        movement.getYaw(previous == null ? Float.NaN : previous.yaw),
                        movement.getPitch(previous == null ? Float.NaN : previous.pitch), movement.isOnGround(),
                        movement.getHorizontalCollision(false));
            }
        }
    }

    public record Movement(double x, double y, double z, float yaw, float pitch,
                           boolean onGround, boolean horizontalCollision) {
        public boolean hasPosition() { return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && y != -999.0D; }
        public boolean hasRotation() { return Float.isFinite(yaw) && Float.isFinite(pitch); }
    }

    public static final class Capture implements AutoCloseable {
        private final NetworkManager connection;
        private final Predicate<IPacket<?>> matches;
        private final Capture parent;
        private boolean submitted;
        private Movement movement;
        private boolean closed;

        private Capture(NetworkManager connection, Predicate<IPacket<?>> matches, Capture parent) {
            this.connection = connection;
            this.matches = matches;
            this.parent = parent;
        }

        public boolean wasSubmitted() { return submitted; }
        public Movement movement() { return movement; }

        @Override
        public void close() {
            if (closed) return;
            if (CURRENT.get() != this) throw new IllegalStateException("Packet submission captures closed out of order");
            closed = true;
            if (parent == null) CURRENT.remove();
            else CURRENT.set(parent);
        }
    }
}
