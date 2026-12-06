package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.world.ClientWorld;

/** Immutable identity snapshot, published by the client thread for inbound routing only. */
public final class AntiKBSession {
    public final ClientPlayerEntity player;
    public final ClientWorld world;
    public final ClientPlayNetHandler connection;
    public final int playerId;

    public AntiKBSession(ClientPlayerEntity player, ClientWorld world, ClientPlayNetHandler connection) {
        this.player = player;
        this.world = world;
        this.connection = connection;
        this.playerId = player.getEntityId();
    }

    /** Call only on the client thread. Never resolve a world or entity on the Netty thread. */
    public boolean isCurrent() {
        Minecraft client = Minecraft.getInstance();
        return client.isOnExecutionThread() && client.player == player && client.world == world
                && player.world == world && client.getConnection() == connection
                && connection.getNetworkManager().isChannelOpen();
    }
}
