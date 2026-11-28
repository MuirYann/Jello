package com.mentalfrostbyte.jello.util.game.network;

import net.minecraft.network.IPacket;
import net.minecraft.network.play.client.CKeepAlivePacket;
import net.minecraft.network.play.server.SKeepAlivePacket;

/**
 * Round-trip time taken from the keep-alive exchange the client already performs, so measuring costs no packets.
 *
 * <p>Every module that needs latency feeds the same tracker: call {@link #observeSend} from an send-packet
 * listener and {@link #observeReceive} from a receive-packet listener. Vanilla answers a server keep-alive
 * immediately, so the gap between our outgoing reply and the next incoming keep-alive is a clean RTT sample.
 * The value is smoothed with a 3:1 EMA so a single delayed keep-alive cannot inflate the timers.</p>
 */
public final class LatencyTracker {

    private static final long MAX_SAMPLE = 800L;

    private static long lastSendAt = -1L;
    private static long lastSample = 0L;
    private static long lastSampleAt = 0L;
    private static long smoothed = 0L;

    private LatencyTracker() {
    }

    public static void observeSend(IPacket<?> packet) {
        if (packet instanceof CKeepAlivePacket) {
            lastSendAt = System.currentTimeMillis();
        }
    }

    public static void observeReceive(IPacket<?> packet) {
        if (!(packet instanceof SKeepAlivePacket)) {
            return;
        }
        long sentAt = lastSendAt;
        if (sentAt < 0L) {
            return;
        }
        lastSendAt = -1L;

        long sample = System.currentTimeMillis() - sentAt;
        if (sample < 0L || sample > MAX_SAMPLE) {
            return;
        }
        lastSample = sample;
        lastSampleAt = System.currentTimeMillis();
        smoothed = smoothed == 0L ? sample : (smoothed * 3L + sample) / 4L;
    }

    /** Smoothed RTT in milliseconds, 0 when nothing has been measured yet (singleplayer, first seconds). */
    public static long getLatency() {
        return smoothed;
    }

    public static long getLastSample() {
        return lastSample;
    }

    /** Milliseconds since the last sample, or -1 when no sample has been taken. */
    public static long sampleAge() {
        return lastSampleAt == 0L ? -1L : System.currentTimeMillis() - lastSampleAt;
    }

    /** Reset on world change so a stale singleplayer zero does not leak into a multiplayer session. */
    public static void reset() {
        lastSendAt = -1L;
        lastSample = 0L;
        lastSampleAt = 0L;
        smoothed = 0L;
    }
}
