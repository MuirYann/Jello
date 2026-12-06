/*
 * Item-use routing adapted from LiquidBounce ModuleNoSlow/NoSlowUseActionHandler,
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 * Historical NCP/Grim packet routines below are retained Jello implementations.
 */
package com.mentalfrostbyte.jello.module.impl.movement;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventSlowDown;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.impl.player.OldHitting;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.util.game.player.combat.CombatUtil;
import net.minecraft.item.ShieldItem;
import net.minecraft.item.SwordItem;
import net.minecraft.item.UseAction;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.util.Hand;
import team.sdhq.eventBus.annotations.EventTarget;

public class NoSlow extends Module {
    private final BooleanSetting sprint;
    private final BooleanSetting shields;
    private final BooleanSetting refresh;
    private final BooleanSetting airStrict;
    private boolean blocking;
    private boolean shiftPressed;
    private long lastRefreshAt;

    public NoSlow() {
        super(ModuleCategory.MOVEMENT, "NoSlow", "Removes the slowdown from items, shields and sword blocking");
        this.registerSetting(new ModeSetting("Mode", "Item slowdown mode", 0, "Vanilla", "NCP", "Grim", "None"));
        this.registerSetting(sprint = new BooleanSetting("Sprint", "Keep sprinting while an item is in use", false));
        this.registerSetting(shields = new BooleanSetting("Shields", "Also remove the shield slowdown", true));
        this.registerSetting(refresh = new BooleanSetting("Refresh", "Re-send the held slot while slowed (NCP)", true));
        this.registerSetting(airStrict = new BooleanSetting("AirStrict", "Hold the shift packet while using an item in the air", false));
        this.registerSetting(new BooleanSetting("Consume", "Remove eating and drinking slowdown", true));
        this.registerSetting(new BooleanSetting("Bow", "Remove bow, crossbow and trident slowdown", true));
        this.registerSetting(new BooleanSetting("Blocking", "Remove blocking slowdown", true));
    }

    private boolean handlesCurrentUse() {
        if (mc.player == null || "None".equals(this.mode()) || mc.player.isPassenger()) {
            return false;
        }
        if (!mc.player.isHandActive()) {
            return OldHitting.field23408 && mc.player.getHeldItemMainhand().getItem() instanceof SwordItem
                    && this.getBooleanValueFromSettingName("Blocking");
        }
        if (!this.shields.getCurrentValue() && mc.player.getActiveItemStack().getItem() instanceof ShieldItem) {
            return false;
        }
        UseAction action = mc.player.getActiveItemStack().getUseAction();
        return switch (action) {
            case EAT, DRINK -> this.getBooleanValueFromSettingName("Consume");
            case BOW, CROSSBOW, SPEAR -> this.getBooleanValueFromSettingName("Bow");
            case BLOCK -> this.getBooleanValueFromSettingName("Blocking");
            default -> false;
        };
    }

    @EventTarget
    public void onSlowDown(EventSlowDown event) {
        if (this.isEnabled() && this.handlesCurrentUse()) {
            // In 1.16 the item multiplier is a single event rather than LB's per-axis use multiplier.
            event.cancelled = true;
        }
    }

    @EventTarget
    public void onMotion(EventMotion event) {
        if (!this.isEnabled() || mc.player == null || mc.getConnection() == null) {
            return;
        }
        boolean using = this.handlesCurrentUse();
        boolean ncp = "NCP".equals(this.mode());
        boolean grim = "Grim".equals(this.mode());
        boolean sword = mc.player.getHeldItemMainhand().getItem() instanceof SwordItem;
        KillAura auraModule = (KillAura) Client.getInstance().moduleManager.getModuleByClass(KillAura.class);
        boolean aura = auraModule != null && auraModule.isEnabled2();
        if (!event.isPre()) {
            if (this.sprint.getCurrentValue() && using && !mc.player.isSneaking()
                    && mc.player.movementInput.moveForward > 0.0F
                    && (mc.player.getFoodStats().getFoodLevel() > 6 || mc.player.abilities.allowFlying)) {
                mc.player.setSprinting(true);
            }
            if (ncp && this.refresh.getCurrentValue() && using) {
                long now = System.currentTimeMillis();
                if (now - this.lastRefreshAt >= 100L) {
                    this.lastRefreshAt = now;
                    mc.getConnection().sendPacket(new CHeldItemChangePacket(mc.player.inventory.currentItem));
                }
            }
            if (grim && using) {
                mc.getConnection().sendPacket(new CPlayerTryUseItemPacket(Hand.OFF_HAND));
            }
            boolean shouldShift = this.airStrict.getCurrentValue() && using && !mc.player.isOnGround()
                    && !mc.player.isPassenger();
            if (shouldShift != this.shiftPressed) {
                this.shiftPressed = shouldShift;
                mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, shouldShift
                        ? CEntityActionPacket.Action.PRESS_SHIFT_KEY : CEntityActionPacket.Action.RELEASE_SHIFT_KEY));
            }
            return;
        }
        if (ncp && !aura && sword && mc.gameSettings.keyBindUseItem.isKeyDown()) {
            if (!this.blocking) {
                CombatUtil.block();
                this.blocking = true;
            }
        } else if (this.blocking) {
            CombatUtil.unblock();
            this.blocking = false;
        }
    }

    @Override
    public void onDisable() {
        if (this.blocking) {
            if (mc.player != null && mc.getConnection() != null) {
                CombatUtil.unblock();
            }
            this.blocking = false;
        }
        if (this.shiftPressed) {
            if (mc.player != null && mc.getConnection() != null) {
                mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, CEntityActionPacket.Action.RELEASE_SHIFT_KEY));
            }
            this.shiftPressed = false;
        }
        this.lastRefreshAt = 0L;
    }

    private String mode() {
        return this.getStringSettingValueByName("Mode");
    }
}
