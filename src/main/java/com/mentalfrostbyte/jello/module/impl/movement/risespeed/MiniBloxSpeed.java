package com.mentalfrostbyte.jello.module.impl.movement.risespeed;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.player.movement.*;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.SnowBlock;
import net.minecraft.network.IPacket;
import net.minecraft.network.play.client.CConfirmTransactionPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import java.util.ArrayDeque;

final class MiniBloxSpeed extends RiseSpeedMode {
    private boolean payloadSent;
    private int payloadTick;
    private final ArrayDeque<Delayed> transactions = new ArrayDeque<>();
    private record Delayed(IPacket<?> packet, long due) { }
    MiniBloxSpeed(RiseSpeedContext c) { super(c); }
    @Override public void enable() { payload(false); }
    @Override public boolean cancelPush() { return true; }
    @Override public void strafe(EventMoveFlying e) {
        c.diagonal(true);
        if (c.ground() && c.moving()) { c.jump(); c.vertical(0.399); }
        if (c.sinceTeleport > 0) c.strafe(c.base() * (payloadSent ? c.number("MiniBlox Speed") : 1.24));
    }
    @Override public void motion(EventMotion e) {
        if (!e.isPre()) { flush(false); return; }
        if (payloadSent && c.p.ticksExisted - payloadTick >= 24) payloadSent = false;
        if (c.p.ticksExisted % 24 == 0) payload(true);
    }
    private void payload(boolean fallback) {
        BlockPos pos = nearest();
        if (pos != null) {
            payloadSent = true; // means submitted locally, not accepted remotely
            payloadTick = c.p.ticksExisted;
            c.position(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            c.position(c.p.getPosX() + c.p.getMotion().x, c.p.getPosY() + c.y(), c.p.getPosZ() + c.p.getMotion().z);
        } else if (fallback) {
            double yaw = Math.toRadians(c.p.rotationYaw);
            c.position(Math.sin(yaw) * 9.5, c.p.getPosY(), Math.cos(yaw) * 9.5);
        }
    }
    private BlockPos nearest() {
        int x = MathHelper.floor(c.p.getPosX()), y = MathHelper.floor(c.p.getPosY()), z = MathHelper.floor(c.p.getPosZ());
        BlockPos best = null;
        double distance = Double.MAX_VALUE;
        // Same 500-block horizontal radius, searched in expanding rings. Once a
        // ring's minimum distance exceeds the best hit, later rings cannot win.
        // Only loaded chunks are inspected: never cause a million chunk loads.
        for (int radius = 0; radius <= 500; radius++) {
            if (best != null && radius - 1 > Math.sqrt(distance)) break;
            int perimeter = radius == 0 ? 1 : radius * 8;
            for (int edge = 0; edge < perimeter; edge++) {
                int dx = 0, dz = 0;
                if (radius != 0) {
                    int side = edge / (2 * radius), offset = edge % (2 * radius) - radius;
                    switch (side) {
                        case 0 -> { dx = offset; dz = -radius; }
                        case 1 -> { dx = radius; dz = offset; }
                        case 2 -> { dx = -offset; dz = radius; }
                        case 3 -> { dx = -radius; dz = -offset; }
                    }
                }
                double d = c.p.getDistanceSq(x + dx + 0.5, y, z + dz + 0.5);
                if (d >= distance) continue;
                BlockPos pos = new BlockPos(x + dx, y, z + dz);
                if (!c.world.isBlockLoaded(pos)) continue;
                var state = c.world.getBlockState(pos);
                if (!state.getMaterial().isSolid() || !state.hasOpaqueCollisionShape(c.world, pos)
                        || state.getBlock() instanceof LeavesBlock || state.getBlock() instanceof SnowBlock) continue;
                distance = d; best = pos;
            }
        }
        return best;
    }
    @Override public void send(EventSendPacket e) {
        if (!(e.packet instanceof CConfirmTransactionPacket)) return;
        if (transactions.size() >= 512) flush(true);
        transactions.addLast(new Delayed(e.packet, System.nanoTime() + 25_000_000_000L));
        e.cancelled = true;
        // Blink's first channel explicitly contains C0F; its other two classes
        // are obfuscated a/ad, whose protocol identities are not recoverable.
        // They are not guessed as unrelated native packet types.
    }
    private void flush(boolean all) {
        long now = System.nanoTime();
        while (!transactions.isEmpty() && (all || now >= transactions.peekFirst().due)) c.noEvent(transactions.removeFirst().packet);
    }
    @Override public void teleport() {
        payloadSent = false;
        flush(true);
        // Never cancel native corrections or claim 'silently accepted': modern
        // corrections include teleport ids/relative flags requiring vanilla ack.
    }
    @Override public void disable(boolean live) {
        if (live) { flush(true); c.stop(); }
        transactions.clear();
    }
}
