/*
 * Semantic port of LiquidBounce ModuleAntiBot/CustomAntiBotMode.
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.managers.util.combat.AntiBotBase;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.antibot.HypixelAntiBot;
import com.mentalfrostbyte.jello.module.impl.combat.antibot.MovementAntiBot;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;

/** Port of LB ModuleAntiBot/CustomAntiBotMode (7be2a92); unknown players are not bots. */
public class AntiBot extends Module {
    public AntiBot() {
        super(ModuleCategory.COMBAT, "AntiBot", "Filters players with explicit bot evidence");
        registerSetting(new ModeSetting("Mode", "Bot detection profile", 0, "Advanced", "Hypixel")
                .addObserver(setting -> setup()));
        registerSetting(new BooleanSetting("Invalid Ground", "Repeated ground packets with vertical movement", true));
        registerSetting(new NumberSetting<>("Ground Violations", "Evidence required for invalid ground", 10, 1, 50, 1));
        registerSetting(new BooleanSetting("Illegal Pitch", "Reject pitch outside vanilla limits", true));
        registerSetting(new BooleanSetting("Fake Entity ID", "Reject invalid player entity IDs", true));
        registerSetting(new BooleanSetting("Name", "Validate vanilla profile names", false));
        registerSetting(new BooleanSetting("Duplicate", "Duplicate profile name with another UUID in tab", false));
        registerSetting(new BooleanSetting("Not In TabList", "Reject missing tab entries after a grace period", false));
        registerSetting(new NumberSetting<>("Tab Grace", "Ticks before optional tab/name checks", 40, 0, 200, 1));
    }

    @Override
    public void initialize() {
        if (isEnabled()) setup();
    }

    @Override
    public void onEnable() {
        setup();
    }

    @Override
    public void onDisable() {
        detach();
    }

    private void detach() {
        AntiBotBase previous = Client.getInstance().botManager.antiBot;
        if (previous != null) {
            EventBus.unregister(previous);
            if (previous instanceof MovementAntiBot detector) detector.clear();
        }
        Client.getInstance().botManager.antiBot = null;
        Client.getInstance().botManager.bots.clear();
    }

    public void setup() {
        detach();
        // Setting observers also run during disabled config loading.
        if (!isEnabled()) return;
        Client.getInstance().botManager.antiBot = "Hypixel".equals(getStringSettingValueByName("Mode"))
                ? new HypixelAntiBot(this) : new MovementAntiBot(this);
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) {
        Client.getInstance().botManager.bots.clear();
        if (Client.getInstance().botManager.antiBot instanceof MovementAntiBot detector) detector.clear();
    }

    @EventTarget
    public void onPacket(EventReceivePacket event) {
        if (Client.getInstance().botManager.antiBot instanceof MovementAntiBot detector) detector.onReceive(event);
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (Client.getInstance().botManager.antiBot instanceof MovementAntiBot detector) detector.onTick(event);
        if (mc.world == null || mc.player == null) {
            Client.getInstance().botManager.bots.clear();
            return;
        }
        Client.getInstance().botManager.bots.removeIf(entity -> entity == mc.player
                || mc.world.getEntityByID(entity.getEntityId()) != entity || !entity.isAlive());
    }
}
