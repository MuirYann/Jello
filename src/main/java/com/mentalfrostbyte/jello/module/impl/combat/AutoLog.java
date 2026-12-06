/*
 * Semantic port of LiquidBounce ModuleAutoLeave.
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.MainMenuHolder;
import net.minecraft.client.gui.screen.MultiplayerScreen;
import net.minecraft.item.Items;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TranslationTextComponent;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;

/** LB ModuleAutoLeave (7be2a92): consecutive low-health delay and held-totem exemption. */
public class AutoLog extends Module {
    private int dangerTicks;
    private boolean disconnecting;
    private final RearmListener rearm = new RearmListener(this);

    public AutoLog() {
        super(ModuleCategory.COMBAT, "AutoLog", "Automatically disconnects when in danger");
        registerSetting(new NumberSetting<>("Min Health", "Health threshold in hearts at normal maximum health", 2.5F, 0.0F, 10.0F, 0.01F));
        registerSetting(new BooleanSetting("No Totems", "Also disconnect when no inventory totems remain", false));
        registerSetting(new BooleanSetting("One Time Use", "Disable after disconnecting", true));
        registerSetting(new BooleanSetting("Smart Enable", "Rearm after reconnecting and recovering", false));
        registerSetting(new BooleanSetting("Totem Check", "Held totems exempt the low-health condition", true));
        registerSetting(new NumberSetting<>("Delay", "Consecutive danger ticks before disconnecting", 0, 0, 60, 1));
    }

    @Override
    public void onEnable() {
        dangerTicks = 0;
        disconnecting = false;
        EventBus.unregister(rearm);
    }

    @Override
    public void onDisable() {
        dangerTicks = 0;
        disconnecting = false;
        EventBus.unregister(rearm);
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) {
        dangerTicks = 0;
        disconnecting = false;
    }

    private boolean validSession() {
        return mc.player != null && mc.world != null && mc.getConnection() != null
                && mc.getIntegratedServer() == null && mc.getCurrentServerData() != null
                && mc.player.isAlive() && !mc.player.abilities.isCreativeMode && !mc.player.isSpectator();
    }

    private boolean missingTotems() {
        return getBooleanValueFromSettingName("No Totems") && !mc.player.inventory.hasAny(Items.TOTEM_OF_UNDYING);
    }

    private boolean lowHealth() {
        // Preserve the historical configuration scale (0..10, normalized to maximum health).
        float health = mc.player.getHealth() / Math.max(1.0F, mc.player.getMaxHealth()) * 10.0F;
        boolean protectedByTotem = getBooleanValueFromSettingName("Totem Check")
                && (mc.player.getHeldItemMainhand().getItem() == Items.TOTEM_OF_UNDYING
                    || mc.player.getHeldItemOffhand().getItem() == Items.TOTEM_OF_UNDYING);
        return health < getNumberValueBySettingName("Min Health") && !protectedByTotem;
    }

    @EventTarget
    public void playerTick(EventUpdate event) {
        if (!isEnabled() || disconnecting || !validSession()) {
            dangerTicks = 0;
            return;
        }
        if (!lowHealth() && !missingTotems()) {
            dangerTicks = 0;
            return;
        }
        if (dangerTicks++ < Math.max(0, (int) getNumberValueBySettingName("Delay"))) return;
        disconnecting = true;
        boolean oneTime = getBooleanValueFromSettingName("One Time Use");
        boolean smartEnable = oneTime && getBooleanValueFromSettingName("Smart Enable");
        // Disable before unloading, so world events cannot recursively trigger another disconnect.
        if (oneTime) setEnabled(false);
        mc.world.sendQuittingDisconnectingPacket();
        mc.unloadWorld();
        mc.displayGuiScreen(new DisconnectedScreen(new MultiplayerScreen(new MainMenuHolder()),
                new TranslationTextComponent("disconnect.lost"),
                new StringTextComponent("AutoLog disconnected you: low health or no totems."
                        + (oneTime ? " AutoLog is now disabled." : " AutoLog remains enabled."))));
        if (smartEnable) EventBus.register(rearm);
    }

    /** Disabled modules receive no updates; this narrowly scoped listener implements the old Smart Enable key. */
    private static final class RearmListener {
        private final AutoLog owner;

        private RearmListener(AutoLog owner) {
            this.owner = owner;
        }

        @EventTarget
        public void onTick(EventUpdate event) {
            if (owner.isEnabled() || !owner.getBooleanValueFromSettingName("Smart Enable")) {
                EventBus.unregister(this);
            } else if (owner.validSession() && !owner.lowHealth() && !owner.missingTotems()) {
                EventBus.unregister(this);
                owner.setEnabled(true);
            }
        }
    }
}
