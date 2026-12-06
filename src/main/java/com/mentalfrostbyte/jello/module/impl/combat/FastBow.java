/*
 * Semantic port of LiquidBounce AutoBowFastChargeFeature/AutoBowAutoShootFeature.
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.item.BowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.potion.Effects;
import team.sdhq.eventBus.annotations.EventTarget;

/** LB AutoBowFastChargeFeature + AutoBowAutoShootFeature (7be2a92), without aiming changes. */
public class FastBow extends Module {
    private ItemStack using = ItemStack.EMPTY;
    private int acceleratedCharge;

    public FastBow() {
        super(ModuleCategory.COMBAT, "FastBow", "Fast legacy bow charging and automatic release");
        registerSetting(new NumberSetting<>("Speed", "Extra charge packets per legacy tick", 20, 3, 20, 1));
        registerSetting(new BooleanSetting("Not In The Air", "Only accelerate while on ground", true));
        registerSetting(new BooleanSetting("Not During Move", "Only accelerate while stationary", false));
        registerSetting(new BooleanSetting("Not During Regeneration", "Skip regeneration effects", false));
        registerSetting(new ModeSetting("Packet Type", "Legacy charge packet format", 0, "Full", "Position", "OnGroundOnly"));
        registerSetting(new BooleanSetting("Auto Shoot", "Release a charged bow automatically", true));
        registerSetting(new NumberSetting<>("Charged", "Charge ticks before automatic release", 20, 3, 20, 1));
    }

    @Override
    public void onEnable() { reset(); }

    @Override
    public void onDisable() { reset(); }

    private void reset() {
        using = ItemStack.EMPTY;
        acceleratedCharge = 0;
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) { reset(); }

    @EventTarget
    public void TickEvent(EventUpdate event) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || mc.playerController == null || mc.currentScreen != null || !mc.player.isAlive()
                || mc.player.isSpectator() || !mc.gameSettings.keyBindUseItem.isKeyDown()
                || !mc.player.isHandActive() || !(mc.player.getActiveItemStack().getItem() instanceof BowItem)) {
            reset();
            return;
        }
        ItemStack active = mc.player.getActiveItemStack();
        if (active != using) {
            reset();
            using = active;
        }
        int charge = mc.player.getItemInUseMaxCount();
        boolean canAccelerate = JelloPortal.getVersion().olderThanOrEqualTo(ProtocolVersion.v1_8)
                && (!getBooleanValueFromSettingName("Not In The Air") || mc.player.isOnGround())
                && (!getBooleanValueFromSettingName("Not During Move") || mc.player.getMotion().x == 0.0 && mc.player.getMotion().z == 0.0)
                && (!getBooleanValueFromSettingName("Not During Regeneration") || !mc.player.isPotionActive(Effects.REGENERATION));
        if (canAccelerate) {
            int speed = Math.max(3, Math.min(20, (int) getNumberValueBySettingName("Speed")));
            for (int i = 0; i < speed && mc.player.isHandActive(); i++) {
                CPlayerPacket packet = switch (getStringSettingValueByName("Packet Type")) {
                    case "Position" -> new CPlayerPacket.PositionPacket(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ(), mc.player.isOnGround());
                    case "OnGroundOnly" -> new CPlayerPacket(mc.player.isOnGround());
                    default -> new CPlayerPacket.PositionRotationPacket(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ(),
                            mc.player.rotationYaw, mc.player.rotationPitch, mc.player.isOnGround());
                };
                mc.getConnection().sendPacket(packet.withHorizontalCollision(mc.player.collidedHorizontally));
            }
            acceleratedCharge += speed;
        }
        // Modern servers count real ticks; extra movement packets cannot accelerate their bow.
        charge += acceleratedCharge;
        if (getBooleanValueFromSettingName("Auto Shoot") && charge >= getNumberValueBySettingName("Charged")) {
            mc.playerController.onStoppedUsingItem(mc.player);
            reset();
        }
    }
}
