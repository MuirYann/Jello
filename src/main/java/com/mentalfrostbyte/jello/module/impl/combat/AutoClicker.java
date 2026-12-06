/*
 * Semantic port of LiquidBounce ModuleAutoClicker/CrosshairAttacker.
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.action.EventClick;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.EventRunLoop;
import com.mentalfrostbyte.jello.event.impl.player.action.EventPlace;
import com.mentalfrostbyte.jello.event.impl.player.action.EventUseItem;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.autoclicker.ClickerCadence;
import com.mentalfrostbyte.jello.module.impl.combat.killaura.ClickDelayCalculator;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.item.SwordItem;
import net.minecraft.network.play.client.CPlayerDiggingPacket;
import net.minecraft.util.math.RayTraceResult;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Semantic port of LiquidBounce ModuleAutoClicker/CrosshairAttacker (7be2a92, MC26.3).
 * Uses this client's tick input hook and its existing monotonic KillAura clock, not render events.
 */
public class AutoClicker extends Module {
    public static int del, cpsdel;
    private final ClickerCadence cadence = new ClickerCadence();
    private final ClickDelayCalculator delays = new ClickDelayCalculator(8.0, 12.0);
    private boolean generatingClick;
    private long lastFinishBreak;

    public AutoClicker() {
        super(ModuleCategory.COMBAT, "AutoClicker", "Automatically clicks while holding the attack key");
        registerSetting(new NumberSetting<>("Base CPS", "Base clicks per second", 10, 1, 20, 1));
        registerSetting(new NumberSetting<>("Min CPS", "Maximum random decrease from Base CPS", 2, 0, 20, 1));
        registerSetting(new NumberSetting<>("Max CPS", "Maximum random increase from Base CPS", 2, 0, 20, 1));
        registerSetting(new BooleanSetting("AutoBlock", "Use legacy sword blocking", false));
        registerSetting(new BooleanSetting("Hover Check", "Only block while pointing at an entity", false));
        registerSetting(new NumberSetting<>("Auto Block Ticks", "Ticks between legacy blocking attempts", 1, 1, 5, 1));
        registerSetting(new BooleanSetting("1.9+ Cooldown", "Wait for modern attack cooldown", false));
        registerSetting(new BooleanSetting("Delay On Broken", "Wait 300ms after finishing a block", true));
    }

    /** Legacy API: returns an offset in [-min, max], including reversed imported bounds. */
    public static int randomNumber(int max, int min) {
        int low = -Math.max(0, Math.min(20, min));
        int high = Math.max(0, Math.min(20, max));
        return ThreadLocalRandom.current().nextInt(low, high + 1);
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }

    private void reset() {
        cadence.reset();
        generatingClick = false;
        lastFinishBreak = 0L;
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) {
        reset();
    }

    private boolean hasInput() {
        return isEnabled() && mc.player != null && mc.world != null && mc.playerController != null
                && mc.currentScreen == null && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.gameSettings.keyBindAttack.isKeyDown();
    }

    private boolean canClick() {
        return hasInput() && !mc.player.isHandActive() && !mc.playerController.getIsHittingBlock()
                && (!getBooleanValueFromSettingName("Delay On Broken")
                    || lastFinishBreak == 0L || System.nanoTime() - lastFinishBreak >= 300_000_000L);
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        // EventPlace is not fired while using an item or when a screen consumes input.
        if (!canClick()) {
            cadence.reset();
        }
    }

    @EventTarget
    public void onRunLoop(EventRunLoop event) {
        // Paused singleplayer screens do not produce EventUpdate; this hook only cancels state.
        if (!hasInput()) cadence.reset();
    }

    @EventTarget
    @HighestPriority
    public void onPlaceEvent(EventPlace event) {
        double base = getNumberValueBySettingName("Base CPS");
        delays.setMinMax(base - getNumberValueBySettingName("Min CPS"),
                base + getNumberValueBySettingName("Max CPS"));
        boolean ready = canClick();
        if (ready && getBooleanValueFromSettingName("1.9+ Cooldown")
                && JelloPortal.getVersion().newerThan(ProtocolVersion.v1_8)
                && mc.player.getCooledAttackStrength(0.0F) < 1.0F) {
            return;
        }
        if (!cadence.poll(System.nanoTime(), mc.player == null ? 0 : mc.player.ticksExisted,
                ready, delays.getClickDelayNanos())) {
            return;
        }
        generatingClick = true;
        try {
            mc.clickMouse();
        } finally {
            generatingClick = false;
            del = (int) delays.getClickDelay();
            cpsdel = Math.max(1, (int) Math.round(1_000_000_000.0 / delays.getClickDelayNanos()));
            delays.nextClickDelay();
        }
    }

    @EventTarget
    @LowestPriority
    public void onNativeClick(EventClick event) {
        if (event.getButton() == EventClick.Button.LEFT && !event.cancelled && !generatingClick && hasInput()) {
            cadence.recordNativeClick(System.nanoTime(), mc.player.ticksExisted, delays.nextClickDelay());
        }
    }

    @EventTarget
    @LowestPriority
    public void onPacket(EventSendPacket event) {
        if (!event.cancelled && event.packet instanceof CPlayerDiggingPacket packet
                && packet.getAction() == CPlayerDiggingPacket.Action.STOP_DESTROY_BLOCK) {
            lastFinishBreak = System.nanoTime();
            cadence.reset();
        }
    }

    @EventTarget
    @HighestPriority
    public void onUseItem(EventUseItem event) {
        if (!hasInput() || !getBooleanValueFromSettingName("AutoBlock")
                || JelloPortal.getVersion().newerThan(ProtocolVersion.v1_8)
                || !(mc.player.getHeldItemMainhand().getItem() instanceof SwordItem)) {
            return;
        }
        if (getBooleanValueFromSettingName("Hover Check")
                && (mc.objectMouseOver == null || mc.objectMouseOver.getType() != RayTraceResult.Type.ENTITY)) {
            return;
        }
        int ticks = Math.max(1, (int) getNumberValueBySettingName("Auto Block Ticks"));
        if (mc.player.ticksExisted % ticks == 0) {
            event.useItem = true;
        }
    }
}
