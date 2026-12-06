/*
 * Velocity routing / pause behavior adapted from LiquidBounce ModuleVelocity.kt.
 * https://github.com/CCBlueX/LiquidBounce/tree/7be2a92c2c79b4ce33b9d1dc87e9049940bdf335
 * Copyright (c) 2015 - 2026 CCBlueX
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the GNU General Public License, version 3 or any later version, WITHOUT ANY
 * WARRANTY; without even MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See https://www.gnu.org/licenses/ for the GNU General Public License.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventRunLoop;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.data.ModuleWithModuleSettings;
import com.mentalfrostbyte.jello.module.impl.combat.antikb.*;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.*;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

/** Owns all event subscriptions: this event bus does not discover inherited handler methods. */
public class AntiKnockback extends ModuleWithModuleSettings {
    private final NumberSetting<Float> pauseOnFlag;
    private final WorldChangeGate worldChange = new WorldChangeGate();
    private volatile InboundContext inbound;
    private long tick;
    private int pause;

    public AntiKnockback() {
        super(ModuleCategory.COMBAT, "AntiKnockBack", "Changes incoming knockback; server compatibility varies",
                new BasicAntiKB(), new AACAntiKB(), new DelayAntiKB(), new SpartanAntiKB(),
                new MinemenAntiKB(), new GommeAntiKB(), new VulcanAntiKB(), new GrimAntiKB(),
                new PredictionAntiKB(), new JumpResetAntiKB(), new AttackReduceAntiKB());
        registerSetting(pauseOnFlag = new NumberSetting<>("PauseOnFlag", "Ticks to pause modifications after a position correction", 0, 0, 20, 1));
        // The parent's observer first updates child enable states (including releasing Delay).
        modeSetting.addObserver(setting -> mc.execute(() -> {
            inbound = null;
            resetModes(true);
            pause = 0;
            refreshContext();
        }));
    }

    @Override
    public void onEnable() {
        mc.execute(() -> {
            resetModes(false);
            tick = 0;
            pause = 0;
            super.onEnable();
            refreshContext();
        });
    }

    @Override
    public void onDisable() {
        inbound = null;
        mc.execute(() -> {
            resetModes(true);
            pause = 0;
            super.onDisable();
        });
    }

    @EventTarget
    public void onLoadWorld(EventLoadWorld event) {
        inbound = null;
        resetModes(false);
        tick = 0;
        pause = 0;
    }

    @EventTarget
    public void onRunLoop(EventRunLoop event) {
        // unloadWorld does not emit EventLoadWorld, and no player update runs in the menu.
        if ((inbound != null || worldChange.isPending())
                && (mc.world == null || mc.player == null || mc.getConnection() == null
                || !mc.getConnection().getNetworkManager().isChannelOpen())) {
            inbound = null;
            worldChange.clear();
            resetModes(false);
            pause = 0;
        }
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        tick++;
        if (pause > 0) {
            pause--;
        }
        InboundContext current = refreshContext();
        if (current != null && !current.paused) {
            current.mode.tick(current.session, tick);
        }
    }

    @EventTarget
    public void onMoveInput(EventMoveInput event) {
        InboundContext current = refreshContext();
        if (current != null && !current.paused) {
            current.mode.moveInput(event, current.session, tick);
        }
    }

    @EventTarget
    @LowestPriority
    public void onReceivePacket(EventReceivePacket event) {
        // NetworkManager fires this on Netty. Only packet data and an immutable snapshot are read here.
        if (event.cancelled) {
            return;
        }
        IPacket<?> packet = event.packet;
        if (packet instanceof SRespawnPacket || packet instanceof SJoinGamePacket) {
            // Subsequent packets in this same Netty batch belong to the new player/world.
            // Let the boundary and those packets use vanilla's ordered client-thread queue.
            WorldChangeGate.Transition transition = worldChange.begin();
            inbound = null;
            mc.execute(() -> {
                worldChange.beforeProcessing(transition, mc.player);
                resetModes(false);
                pause = 0;
            });
            return;
        }
        InboundContext captured = inbound;
        if (captured == null || worldChange.isPending()) {
            return;
        }
        boolean velocity = packet instanceof SEntityVelocityPacket value && value.getEntityID() == captured.session.playerId;
        boolean damage = captured.damageEvents && packet instanceof SEntityStatusPacket status
                && (status.getOpCode() == 2 || status.getOpCode() == 33);
        boolean boundary = packet instanceof SPlayerPositionLookPacket;
        if (!velocity && !(packet instanceof SExplosionPacket) && !damage && !boundary) {
            return;
        }
        event.cancelled = true;
        // Same executor and submission order as PacketThreadUtil; no secondary replay event is fired.
        mc.execute(() -> receiveOnClient(packet, captured));
    }

    private void receiveOnClient(IPacket<?> packet, InboundContext captured) {
        AntiKBSession session = captured.session;
        if (!session.isCurrent()) {
            return; // Never apply an old world's pending impulse to a new player or connection.
        }
        if (packet instanceof SPlayerPositionLookPacket) {
            resetModes(false);
            pause = VelocityMath.ticks(pauseOnFlag.getCurrentValue(), 0, 20, 0);
            refreshContext();
            NetworkManager.processPacket(packet, session.connection);
            return;
        }
        InboundContext current = refreshContext();
        boolean modify = current != null && current.session == session && current.mode == captured.mode && !current.paused;
        if (packet instanceof SEntityStatusPacket status) {
            boolean local = status.getEntity(session.world) == session.player;
            session.connection.handleEntityStatus(status);
            if (modify && local) {
                current.mode.onDamage(session, tick);
            }
        } else if (!modify) {
            // A toggle between receipt and execution must not eat an otherwise valid server update.
            NetworkManager.processPacket(packet, session.connection);
        } else if (packet instanceof SEntityVelocityPacket velocity) {
            current.mode.handleVelocity(velocity, session, tick);
        } else if (packet instanceof SExplosionPacket explosion) {
            current.mode.handleExplosion(explosion, session, tick);
        }
    }

    /** Client thread only. Netty receives just the resulting volatile identity snapshot. */
    private InboundContext refreshContext() {
        InboundContext old = inbound;
        if (worldChange.blocks(mc.player)) {
            inbound = null;
            return null;
        }
        if (!isEnabled() || mc.world == null || mc.player == null || mc.player.world != mc.world
                || mc.getConnection() == null || !mc.getConnection().getNetworkManager().isChannelOpen()
                || !mc.player.isAlive() || mc.player.isSpectator()) {
            if (old != null) {
                inbound = null;
                resetModes(false);
            }
            return null;
        }
        AntiKBMode mode = (AntiKBMode) getModWithTypeSetToName();
        if (!mode.isOperational()) {
            if (old != null) {
                inbound = null;
                resetModes(false);
            }
            return null;
        }
        if (old == null || old.mode != mode || old.session.player != mc.player
                || old.session.world != mc.world || old.session.connection != mc.getConnection()) {
            if (old != null) {
                resetModes(false);
            }
            old = new InboundContext(new AntiKBSession(mc.player, mc.world, mc.getConnection()), mode, pause > 0);
            inbound = old;
        } else if (old.paused != (pause > 0)) {
            old = new InboundContext(old.session, mode, pause > 0);
            inbound = old;
        }
        return old;
    }

    private void resetModes(boolean releasePending) {
        for (com.mentalfrostbyte.jello.module.Module mode : moduleArray) {
            ((AntiKBMode) mode).reset(releasePending);
        }
    }

    @Override
    public String getDescription() {
        if (modeSetting != null && getModWithTypeSetToName() instanceof InactiveAntiKB legacy) {
            return legacy.getDescription();
        }
        return super.getDescription();
    }

    @Override
    public String getFormattedName() {
        return Client.getInstance().clientMode != ClientMode.CLASSIC ? super.getFormattedName() : "AntiVelocity";
    }

    private static final class InboundContext {
        private final AntiKBSession session;
        private final AntiKBMode mode;
        private final boolean paused;
        private final boolean damageEvents;

        private InboundContext(AntiKBSession session, AntiKBMode mode, boolean paused) {
            this.session = session;
            this.mode = mode;
            this.paused = paused;
            this.damageEvents = mode.needsDamageEvents();
        }
    }
}
