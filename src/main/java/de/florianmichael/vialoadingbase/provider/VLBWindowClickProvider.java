/*
 * This file is part of ViaLoadingBase - https://github.com/FlorianMichael/ViaLoadingBase
 * Copyright (C) 2020-2024 FlorianMichael/EnZaXD <florian.michael07@gmail.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package de.florianmichael.vialoadingbase.provider;

import com.viaversion.viaversion.api.platform.providers.Provider;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import de.florianmichael.vialoadingbase.ViaLoadingBase;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.container.ClickType;
import net.minecraft.item.ItemStack;
import net.minecraft.network.IPacket;
import net.minecraft.network.play.client.CClickWindowPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class VLBWindowClickProvider implements Provider {
    private final List<QueuedWindowClick> queuedClicks = new ArrayList<>();
    private boolean flushing;

    /**
     * DISABLED ON PURPOSE.
     *
     * <p>The server reruns {@code Container.slotClick(...)} and compares the packet stack with that
     * method's returned result. This is not necessarily the cursor stack: e.g. {@code THROW} returns
     * {@code ItemStack.EMPTY}. Sending a different stack causes {@code SConfirmTransactionPacket(false)}
     * plus a full container resync.</p>
     */
    public boolean shouldUsePreClickStack() {
        return false;
    }

    @Nullable
    public ItemStack getPreClickStack(int slotId, ClickType mode, PlayerEntity entity) {
        return null;
    }

    public boolean queueWindowClick(IPacket<?> packet, @Nullable GenericFutureListener<? extends Future<? super Void>> listener) {
        if (this.flushing || !(packet instanceof CClickWindowPacket) || !this.shouldDeferWindowClicks()) {
            return false;
        }

        this.queuedClicks.add(new QueuedWindowClick(packet, listener));
        return true;
    }

    public List<QueuedWindowClick> drainBefore(IPacket<?> packet) {
        if (packet instanceof CClickWindowPacket || this.queuedClicks.isEmpty()) {
            return List.of();
        }

        return this.drainAll();
    }

    public List<QueuedWindowClick> drainAll() {
        if (this.queuedClicks.isEmpty()) {
            return List.of();
        }

        List<QueuedWindowClick> clicks = new ArrayList<>(this.queuedClicks);
        this.queuedClicks.clear();
        return clicks;
    }

    public void setFlushing(boolean flushing) {
        this.flushing = flushing;
    }

    /**
     * DISABLED ON PURPOSE. Holding clicks back and flushing them when some unrelated packet arrives
     * reorders them relative to movement/held-item updates, which desyncs the server container.
     * Clicks are now sent immediately, like vanilla.
     */
    private boolean shouldDeferWindowClicks() {
        return false;
    }

    @Nullable
    private ProtocolVersion getTargetVersion() {
        ViaLoadingBase viaLoadingBase = ViaLoadingBase.getInstance();
        return viaLoadingBase == null ? null : viaLoadingBase.getTargetVersion();
    }

    public record QueuedWindowClick(IPacket<?> packet, @Nullable GenericFutureListener<? extends Future<? super Void>> listener) {
    }
}
