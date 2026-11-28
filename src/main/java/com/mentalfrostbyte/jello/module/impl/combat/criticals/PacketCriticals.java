package com.mentalfrostbyte.jello.module.impl.combat.criticals;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EnderCrystalEntity;
import net.minecraft.network.IPacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HigherPriority;

/**
 * Criticals by packet injection: the attack packet is intercepted before it leaves the client, the fake falling
 * movement is pushed out first, and then the attack continues. This is the ordering every working crit module
 * relies on - writing the move packets on a hit event fires them either too early or too late for the server to
 * still see a falling player when the attack lands.
 */
public class PacketCriticals extends Module {

    private final NumberSetting<Float> hurtTime;
    private final NumberSetting<Float> cooldown;
    private final BooleanSetting onlyGround;

    private long lastInjectAt;

    public PacketCriticals() {
        super(ModuleCategory.COMBAT, "Packet", "Criticals injected right before the attack packet");

        this.registerSetting(hurtTime = new NumberSetting<>("HurtTime", "Skip targets that already registered a hit",
                10.0F, 0.0F, 20.0F, 1.0F));
        this.registerSetting(cooldown = new NumberSetting<>("Cooldown", "Minimum milliseconds between two injections",
                0.0F, 0.0F, 500.0F, 5.0F));
        this.registerSetting(new ModeSetting("Mode", "Crit packet pattern", 0,
                "NCP", "Strict", "OldNCP", "NewNCP", "Hypixel"));
        this.registerSetting(onlyGround = new BooleanSetting("OnlyGround", "Only inject while standing on the ground", true));
    }

    @EventTarget
    @HigherPriority
    public void onSendPacket(EventSendPacket event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null) {
            return;
        }

        IPacket<?> packet = event.packet;
        if (!(packet instanceof CUseEntityPacket)) {
            return;
        }
        CUseEntityPacket use = (CUseEntityPacket) packet;
        if (use.getAction() != CUseEntityPacket.Action.ATTACK) {
            return;
        }

        Entity target = use.getEntityFromWorld(mc.world);
        // Crystals are aura work. Injecting crit moves for them only adds packets the server can flag.
        if (target == null || !target.isAlive() || target instanceof EnderCrystalEntity) {
            return;
        }
        if ((float) target.hurtResistantTime > this.hurtTime.getCurrentValue()) {
            return;
        }
        if (mc.player.isInWater() || mc.player.isInLava() || mc.player.isOnLadder()
                || mc.player.isPassenger() || mc.player.isElytraFlying()) {
            return;
        }
        if (this.onlyGround.getCurrentValue() && !mc.player.isOnGround() && !mc.player.abilities.isFlying) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - this.lastInjectAt < (long) (float) this.cooldown.getCurrentValue()) {
            return;
        }
        this.lastInjectAt = now;

        this.inject();
    }

    private void inject() {
        double x = mc.player.getPosX();
        double y = mc.player.getPosY();
        double z = mc.player.getPosZ();
        String mode = this.getStringSettingValueByName("Mode");

        if (mode.equals("Strict")) {
            sendMove(x, y + 0.062600301692775D, z, false);
            sendMove(x, y + 0.07260029960661D, z, false);
            sendMove(x, y, z, false);
            sendMove(x, y, z, false);
        } else if (mode.equals("OldNCP")) {
            sendMove(x, y + 0.00001058293536D, z, false);
            sendMove(x, y + 0.00000916580235D, z, false);
            sendMove(x, y + 0.00000010371854D, z, false);
        } else if (mode.equals("NewNCP")) {
            sendMove(x, y + 0.000000271875D, z, false);
            sendMove(x, y, z, false);
        } else if (mode.equals("Hypixel")) {
            sendMove(x, y + 0.0045D, z, true);
            sendMove(x, y + 0.000152121D, z, false);
            // Falls back to the ground position in two steps so the server sees a real drop, not a teleport.
            sendMove(x, y + 0.3D, z, false);
            sendMove(x, y + 0.025D, z, false);
        } else {
            sendMove(x, y + 0.0625D, z, false);
            sendMove(x, y, z, false);
        }
    }

    private static void sendMove(double x, double y, double z, boolean onGround) {
        mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(x, y, z, onGround));
    }
}
