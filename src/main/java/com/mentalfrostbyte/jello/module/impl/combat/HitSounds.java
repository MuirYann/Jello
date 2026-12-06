/*
 * Adapted from LiquidBounce render/hitfx/ModuleHitFX.kt target/sound correlation.
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.network.play.server.SPlaySoundPacket;
import net.minecraft.network.play.server.SPlaySoundEffectPacket;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvents;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowerPriority;

import java.util.Set;

public class HitSounds extends Module {
    private static final Set<String> HIT_SOUNDS = Set.of("minecraft:entity.player.hurt", "minecraft:entity.player.attack.crit",
            "minecraft:entity.player.attack.strong", "minecraft:entity.player.attack.weak",
            "minecraft:entity.player.attack.knockback", "minecraft:entity.player.attack.sweep",
            "minecraft:entity.arrow.hit_player");
    private Entity lastTarget;
    private long attackedAt;
    private volatile long generation;

    public HitSounds() {
        super(ModuleCategory.COMBAT, "HitSounds", "Play effects for sounds near the most recent attacked target");
        registerSetting(new BooleanSetting("Hypixel", "Add a hit sound at the target", false));
        registerSetting(new BooleanSetting("Criticals", "Add a critical-hit sound at the target", false));
        registerSetting(new NumberSetting<>("Sound Pitch", "Effect pitch", 1F, 1F, 4F, 0.1F));
    }

    private void reset() { generation++; lastTarget = null; attackedAt = 0; }
    @Override public void onEnable() { reset(); }
    @Override public void onDisable() { reset(); }
    @EventTarget public void onWorld(EventLoadWorld event) { reset(); }

    @EventTarget
    @LowerPriority
    public void onAttack(EventSendPacket event) {
        if (!isEnabled() || event.cancelled || !(event.packet instanceof CUseEntityPacket packet)
                || packet.getAction() != CUseEntityPacket.Action.ATTACK) return;
        long session = generation;
        mc.execute(() -> {
            if (session != generation || !isEnabled() || mc.world == null) return;
            Entity entity = packet.getEntityFromWorld(mc.world);
            if (entity instanceof LivingEntity && entity.isAlive()) {
                lastTarget = entity;
                attackedAt = System.nanoTime();
            }
        });
    }

    @EventTarget
    @LowerPriority
    public void onSound(EventReceivePacket event) {
        if (!isEnabled() || event.cancelled) return;
        String name;
        SoundCategory category;
        double x, y, z;
        if (event.packet instanceof SPlaySoundPacket packet) {
            name = packet.getSoundName().toString(); category = packet.getCategory();
            x = packet.getX(); y = packet.getY(); z = packet.getZ();
        } else if (event.packet instanceof SPlaySoundEffectPacket packet && packet.getSound() != null) {
            name = packet.getSound().getName().toString(); category = packet.getCategory();
            x = packet.getX(); y = packet.getY(); z = packet.getZ();
        } else return;
        if (!HIT_SOUNDS.contains(name) || category != SoundCategory.PLAYERS
                && category != SoundCategory.HOSTILE && category != SoundCategory.NEUTRAL) return;
        long session = generation;
        mc.execute(() -> {
            if (session != generation || !isEnabled() || mc.player == null || mc.world == null || lastTarget == null
                    || lastTarget.world != mc.world || !lastTarget.isAlive() || System.nanoTime() - attackedAt > 750_000_000L
                    || lastTarget.getDistanceSq(x, y, z) > 16) return;
            lastTarget = null;
            float pitch = Math.max(1F, Math.min(4F, getNumberValueBySettingName("Sound Pitch")));
            if (getBooleanValueFromSettingName("Criticals")) {
                mc.world.playSound(mc.player, x, y, z,
                        SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 1F, pitch);
            } else if (getBooleanValueFromSettingName("Hypixel")) {
                mc.world.playSound(mc.player, x, y, z,
                        SoundEvents.ENTITY_PLAYER_HURT, SoundCategory.PLAYERS, 1F, pitch);
            }
        });
    }
}
