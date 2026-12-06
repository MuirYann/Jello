package com.mentalfrostbyte.jello.module.impl.combat.criticals;

import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.play.client.CPlayerPacket;

/** LB CriticalsPacket (7be2a92), dispatched by Criticals on an actual outgoing attack. */
public class PacketCriticals extends Module {
    private long lastInjectAt;

    public PacketCriticals() {
        this("Packet", "LB packet criticals", "NCP", "Strict", "OldNCP", "NewNCP", "Hypixel",
                "Vanilla", "Falling", "Low", "Down", "Grim", "BlocksMC");
    }

    protected PacketCriticals(String name, String description, String... modes) {
        super(ModuleCategory.COMBAT, name, description);
        registerSetting(new NumberSetting<>("HurtTime", "Maximum target hurt animation ticks", 10.0F, 0.0F, 20.0F, 1.0F));
        registerSetting(new NumberSetting<>("Cooldown", "Minimum milliseconds between injections", 0.0F, 0.0F, 500.0F, 5.0F));
        registerSetting(new ModeSetting("Mode", "LB packet pattern (old names remain aliases)", 0, modes));
        registerSetting(new BooleanSetting("OnlyGround", "Only spoof while standing on the ground", true));
        registerSetting(new ModeSetting("Packet Type", "Movement packet format", 0, "Full", "Position"));
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }

    public void reset() {
        lastInjectAt = 0L;
    }

    public boolean accepts(LivingEntity target) {
        return target.hurtTime <= getNumberValueBySettingName("HurtTime")
                && (!getBooleanValueFromSettingName("OnlyGround") || mc.player.isOnGround()
                    || "Grim".equals(getStringSettingValueByName("Mode")));
    }

    public boolean canInject(LivingEntity target) {
        if (!accepts(target)) return false;
        long cooldown = (long) (Math.max(0.0F, getNumberValueBySettingName("Cooldown")) * 1_000_000L);
        return (lastInjectAt == 0L || System.nanoTime() - lastInjectAt >= cooldown)
                && CriticalPacketPatterns.forMode(getStringSettingValueByName("Mode"),
                    mc.player.ticksExisted, mc.player.isOnGround()).length != 0;
    }

    public boolean inject(LivingEntity target) {
        if (!canInject(target)) return false;
        long now = System.nanoTime();
        CriticalPacketPatterns.Move[] pattern = CriticalPacketPatterns.forMode(
                getStringSettingValueByName("Mode"), mc.player.ticksExisted, mc.player.isOnGround());
        for (CriticalPacketPatterns.Move move : pattern) {
            double x = mc.player.getPosX(), y = mc.player.getPosY() + move.offset(), z = mc.player.getPosZ();
            CPlayerPacket packet = "Position".equals(getStringSettingValueByName("Packet Type"))
                    ? new CPlayerPacket.PositionPacket(x, y, z, move.onGround())
                    : new CPlayerPacket.PositionRotationPacket(x, y, z, mc.player.lastReportedYaw,
                            mc.player.lastReportedPitch, move.onGround());
            mc.getConnection().sendPacket(packet.withHorizontalCollision(mc.player.collidedHorizontally));
        }
        lastInjectAt = now;
        return true;
    }
}
