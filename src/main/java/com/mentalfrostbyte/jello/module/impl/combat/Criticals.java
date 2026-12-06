/*
 * Semantic port of LiquidBounce ModuleCriticals and its portable modes.
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventJump;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMoveInput;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.data.ModuleWithModuleSettings;
import com.mentalfrostbyte.jello.module.impl.combat.criticals.*;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.block.WebBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.play.client.CEntityActionPacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.potion.Effects;
import net.minecraft.util.math.BlockPos;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

/** LB ModuleCriticals / Packet / NoGround / Jump (7be2a92), on this client's native attack packet hook. */
public class Criticals extends ModuleWithModuleSettings {
    private boolean injecting;
    private LivingEntity lastInjectedTarget;
    private int lastInjectedTick = Integer.MIN_VALUE;

    public Criticals() {
        super(ModuleCategory.COMBAT, "Criticals", "Automatically performs critical hits",
                new PacketCriticals(), new NoGroundCriticals(), new MinisCriticals(), new HoverCriticals(),
                new MinemenCriticals(), new AAC4Criticals(), new JumpCriticals());
        registerSetting(new BooleanSetting("When Sprinting", "Allow packet criticals while sprinting (modern protocols stop sprinting first)", false));
        registerSetting(new BooleanSetting("Visuals", "Show critical hit particles for injected attacks", false));
    }

    /** Actual connection protocol decides sprint/cooldown rules; selecting another Via version is not enough. */
    public static boolean isLegacyCombat() {
        return JelloPortal.getVersion().olderThanOrEqualTo(ProtocolVersion.v1_8);
    }

    public static boolean allowsCriticalHit(boolean ignoreGround) {
        if (mc.player == null || mc.world == null || mc.getConnection() == null || !mc.player.isAlive()
                || mc.player.isSpectator() || mc.player.isInWaterOrBubbleColumn() || mc.player.isInLava()
                || mc.player.isOnLadder() || mc.player.isPassenger() || mc.player.isElytraFlying()
                || mc.player.abilities.isFlying || mc.player.hasNoGravity() || mc.player.isHandActive()
                || mc.player.isPotionActive(Effects.BLINDNESS) || mc.player.isPotionActive(Effects.LEVITATION)
                || mc.player.isPotionActive(Effects.SLOW_FALLING) || (!ignoreGround && mc.player.isOnGround())) return false;
        var box = mc.player.getBoundingBox();
        for (BlockPos pos : BlockPos.getAllInBoxMutable(new BlockPos(box.minX, box.minY, box.minZ),
                new BlockPos(box.maxX - 1.0e-7, box.maxY - 1.0e-7, box.maxZ - 1.0e-7))) {
            if (mc.world.getBlockState(pos).getBlock() instanceof WebBlock) return false;
        }
        return true;
    }

    public static boolean wouldDoCriticalHit() {
        return allowsCriticalHit(false) && mc.player.fallDistance > 0.0F
                && (isLegacyCombat() || !mc.player.isSprinting() && mc.player.getCooledAttackStrength(0.5F) > 0.9F);
    }

    /** WTap must not immediately undo a modern packet critical's sprint state. */
    public static boolean willInjectCritical(LivingEntity target) {
        if (Client.getInstance().moduleManager == null) return false;
        Criticals module = (Criticals) Client.getInstance().moduleManager.getModuleByClass(Criticals.class);
        if (module == null || !module.isEnabled() || mc.player == null) return false;
        if (module.lastInjectedTarget == target && module.lastInjectedTick == mc.player.ticksExisted) return true;
        return module.getModWithTypeSetToName() instanceof PacketCriticals mode
                && allowsCriticalHit(true) && mode.canInject(target)
                && (isLegacyCombat() || mc.player.getCooledAttackStrength(0.5F) > 0.9F
                    && (!mc.player.isSprinting() || module.getBooleanValueFromSettingName("When Sprinting")));
    }

    @Override
    public void onDisable() {
        injecting = false;
        resetModes();
        super.onDisable();
    }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) {
        injecting = false;
        resetModes();
    }

    private void resetModes() {
        lastInjectedTarget = null;
        lastInjectedTick = Integer.MIN_VALUE;
        for (Module mode : moduleArray) {
            if (mode instanceof PacketCriticals packets) packets.reset();
            if (mode instanceof NoGroundCriticals ground) ground.reset();
            if (mode instanceof JumpCriticals jump) jump.reset();
        }
    }

    @EventTarget
    @LowestPriority
    public void onSend(EventSendPacket event) {
        if (!isEnabled() || event.cancelled || injecting || mc.player == null || mc.world == null
                || mc.getConnection() == null) return;
        Module mode = getModWithTypeSetToName();
        if (mode instanceof NoGroundCriticals ground && event.packet instanceof CPlayerPacket movement) {
            if (allowsCriticalHit(true) && !mc.playerController.getIsHittingBlock()) ground.modify(movement);
            return;
        }
        if (!(mode instanceof PacketCriticals packets) || !(event.packet instanceof CUseEntityPacket use)
                || use.getAction() != CUseEntityPacket.Action.ATTACK || !allowsCriticalHit(true)) return;
        Entity entity = use.getEntityFromWorld(mc.world);
        if (!(entity instanceof LivingEntity target) || !target.isAlive() || !packets.canInject(target)) return;
        if (!isLegacyCombat()) {
            if (mc.player.getCooledAttackStrength(0.5F) <= 0.9F) return;
            if (mc.player.isSprinting()) {
                if (!getBooleanValueFromSettingName("When Sprinting")) return;
                mc.getConnection().sendPacket(new CEntityActionPacket(mc.player, CEntityActionPacket.Action.STOP_SPRINTING));
                mc.player.setSprinting(false);
                mc.player.serverSprintState = false;
            }
        }
        injecting = true;
        try {
            if (packets.inject(target)) {
                lastInjectedTarget = target;
                lastInjectedTick = mc.player.ticksExisted;
                if (getBooleanValueFromSettingName("Visuals")) mc.player.onCriticalHit(target);
            }
        } finally {
            injecting = false;
        }
    }

    @EventTarget
    public void onInput(EventMoveInput event) {
        if (isEnabled() && getModWithTypeSetToName() instanceof JumpCriticals jump) jump.onInput(event);
    }

    @EventTarget
    public void onJump(EventJump event) {
        if (isEnabled() && !event.cancelled && getModWithTypeSetToName() instanceof JumpCriticals jump) jump.onJump(event);
    }
}
