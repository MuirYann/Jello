package com.mentalfrostbyte.jello.util.game.network;

import net.minecraft.network.IPacket;
import net.minecraft.network.play.client.CKeepAlivePacket;
import net.minecraft.network.play.server.SKeepAlivePacket;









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


    public static long getLatency() {
        return smoothed;
    }

    public static long getLastSample() {
        return lastSample;
    }


    public static long sampleAge() {
        return lastSampleAt == 0L ? -1L : System.currentTimeMillis() - lastSampleAt;
    }


    public static void reset() {
        lastSendAt = -1L;
        lastSample = 0L;
        lastSampleAt = 0L;
        smoothed = 0L;
    }
}
