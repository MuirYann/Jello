/*
 * Semantic port of LiquidBounce ModuleOldRegen.
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.potion.EffectInstance;
import net.minecraft.potion.EffectType;
import net.minecraft.potion.Effects;
import team.sdhq.eventBus.annotations.EventTarget;

/** LB ModuleOldRegen (7be2a92): bounded health/fire/harmful-effect time shift on legacy servers only. */
public class Regen extends Module {
    public Regen() {
        super(ModuleCategory.COMBAT, "Regen", "Accelerates legacy server regeneration (1.8 and older)");
        registerSetting(new NumberSetting<>("Packet amount", "Maximum extra packets per tick", 50.0F, 1.0F, 100.0F, 1.0F));
        registerSetting(new BooleanSetting("Only OnGround", "Only run while on ground", true));
        registerSetting(new BooleanSetting("Health", "Accelerate natural health regeneration", true));
        registerSetting(new NumberSetting<>("Trigger Health", "Health below which to regenerate", 16.0F, 0.0F, 20.0F, 0.5F));
        registerSetting(new NumberSetting<>("Increment", "Extra packets per missing health point", 20, 0, 60, 1));
        registerSetting(new BooleanSetting("Bad Effects", "Accelerate finite harmful potion effects", false));
        registerSetting(new BooleanSetting("Fire", "Accelerate fire duration", false));
        registerSetting(new BooleanSetting("Not During Move", "Only run while stationary", false));
        registerSetting(new BooleanSetting("Not During Regeneration", "Skip regeneration potion effects", false));
        registerSetting(new BooleanSetting("Do Not Cause Hunger", "Require a full hunger bar", false));
        registerSetting(new ModeSetting("Packet Type", "Legacy time shift packet format", 0, "Full", "Position", "OnGroundOnly"));
    }

    @EventTarget
    public void method16007(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || mc.currentScreen != null || !mc.player.isAlive() || mc.player.abilities.isCreativeMode
                || mc.player.isSpectator() || mc.player.isPassenger()
                || JelloPortal.getVersion().newerThan(ProtocolVersion.v1_8)
                || getBooleanValueFromSettingName("Only OnGround") && !mc.player.isOnGround()
                || getBooleanValueFromSettingName("Not During Move") && (mc.player.getMotion().x != 0.0 || mc.player.getMotion().z != 0.0)
                || getBooleanValueFromSettingName("Not During Regeneration") && mc.player.isPotionActive(Effects.REGENERATION)
                || getBooleanValueFromSettingName("Do Not Cause Hunger") && mc.player.getFoodStats().getFoodLevel() < 20) return;
        int maximum = Math.max(1, Math.min(100, (int) getNumberValueBySettingName("Packet amount")));
        int packets = 0;
        if (getBooleanValueFromSettingName("Health") && mc.player.getFoodStats().getFoodLevel() > 17) {
            float trigger = Math.min(mc.player.getMaxHealth(), getNumberValueBySettingName("Trigger Health"));
            packets = Math.max(0, (int) ((trigger - mc.player.getHealth()) * getNumberValueBySettingName("Increment")));
        }
        if (getBooleanValueFromSettingName("Fire") && mc.player.isBurning() && !mc.player.isWet()) packets = Math.max(packets, 9);
        if (getBooleanValueFromSettingName("Bad Effects")) {
            for (EffectInstance effect : mc.player.getActivePotionEffects()) {
                if (effect.getPotion().getEffectType() == EffectType.HARMFUL && effect.getDuration() > 0) {
                    packets = Math.max(packets, effect.getDuration() / 20);
                }
            }
        }
        packets = Math.min(maximum, packets);
        for (int i = 0; i < packets; i++) {
            CPlayerPacket packet = switch (getStringSettingValueByName("Packet Type")) {
                case "Position" -> new CPlayerPacket.PositionPacket(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ(), mc.player.isOnGround());
                case "OnGroundOnly" -> new CPlayerPacket(mc.player.isOnGround());
                default -> new CPlayerPacket.PositionRotationPacket(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ(),
                        mc.player.rotationYaw, mc.player.rotationPitch, mc.player.isOnGround());
            };
            mc.getConnection().sendPacket(packet.withHorizontalCollision(mc.player.collidedHorizontally));
        }
    }
}
