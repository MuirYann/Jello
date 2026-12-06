package com.mentalfrostbyte.jello.module.impl.combat.antibot;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.managers.util.combat.AntiBotBase;
import com.mentalfrostbyte.jello.module.impl.combat.AntiBot;
import net.minecraft.client.network.play.NetworkPlayerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.play.server.SEntityPacket;
import net.minecraft.world.World;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * LB 7be2a92 CustomAntiBotMode: invalid-ground VL, illegal pitch/ID, optional name/tab checks.
 * Missing movement history is deliberately neutral. Packet callbacks only enqueue observations;
 * world access and evidence updates happen on the client tick.
 */
public class MovementAntiBot extends AntiBotBase {
    protected final AntiBot owner;
    private final Map<PlayerEntity, BotEvidence> evidence = new HashMap<>();
    private final ConcurrentLinkedQueue<Observation> movement = new ConcurrentLinkedQueue<>();
    private volatile World observedWorld;

    public MovementAntiBot() {
        this(null);
    }

    public MovementAntiBot(AntiBot owner) {
        super("Movement", "LB positive-evidence bot checks");
        this.owner = owner;
        observedWorld = mc.world;
    }

    protected boolean option(String name, boolean defaultValue) {
        return owner == null ? defaultValue : owner.getBooleanValueFromSettingName(name);
    }

    protected int grace() {
        return owner == null ? 40 : Math.max(0, (int) owner.getNumberValueBySettingName("Tab Grace"));
    }

    @Override
    public boolean isBot(Entity entity) {
        if (!(entity instanceof PlayerEntity player) || player == mc.player || mc.world == null
                || mc.getConnection() == null || !player.isAlive()) {
            return false;
        }
        if (option("Illegal Pitch", true) && (!Float.isFinite(player.rotationPitch)
                || Math.abs(player.rotationPitch) > 90.0F)) return true;
        if (option("Fake Entity ID", true) && (player.getEntityId() < 0
                || player.getEntityId() > 1_000_000_000)) return true;
        BotEvidence state = evidence.get(player);
        int limit = owner == null ? 10 : (int) owner.getNumberValueBySettingName("Ground Violations");
        if (option("Invalid Ground", true) && state != null && state.hasInvalidGround(limit)) return true;

        if (player.ticksExisted < grace()) return false;
        NetworkPlayerInfo info = mc.getConnection().getPlayerInfo(player.getUniqueID());
        if (option("Not In TabList", false) && info == null) return true;
        String name = player.getGameProfile().getName();
        if (option("Name", false) && (name == null || !name.matches("[A-Za-z0-9_]{3,16}"))) return true;
        return option("Duplicate", false) && mc.getConnection().getPlayerInfoMap().stream().anyMatch(other ->
                other.getGameProfile().getName().equals(name)
                        && !other.getGameProfile().getId().equals(player.getUniqueID()));
    }

    @Override
    public boolean isNotBot(Entity entity) {
        return !isBot(entity);
    }

    public void clear() {
        evidence.clear();
        movement.clear();
        observedWorld = mc.world;
    }

    public void onTick(EventUpdate event) {
        if (mc.world != observedWorld) clear();
        if (mc.world == null || mc.player == null) return;
        evidence.keySet().removeIf(player -> mc.world.getEntityByID(player.getEntityId()) != player || !player.isAlive());
        Observation observation;
        while ((observation = movement.poll()) != null) {
            if (observation.world != mc.world) continue;
            Entity entity = observation.packet.getEntity(mc.world);
            if (entity instanceof PlayerEntity player && player != mc.player) {
                evidence.computeIfAbsent(player, ignored -> new BotEvidence())
                        .movement(observation.packet.getOnGround(), observation.packet.posY != 0);
            }
        }
    }

    public void onReceive(EventReceivePacket event) {
        if (event.cancelled || mc.world == null || movement.size() >= 4096) return;
        if (event.packet instanceof SEntityPacket packet && packet.func_229745_h_()) {
            movement.add(new Observation(mc.world, packet));
        }
    }

    private record Observation(World world, SEntityPacket packet) { }
}
