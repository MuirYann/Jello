/*
 * Adapted from LiquidBounce killaura/features/KillAuraAutoBlock.kt.
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat.killaura;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.gui.base.JelloPortal;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.combat.support.CombatTargeting;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ShieldItem;
import net.minecraft.item.SwordItem;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerDiggingPacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.concurrent.ThreadLocalRandom;
/** Owns use-item actions; unblock -> attack -> reblock follows the selected protocol's combat sequence. */
public final class AutoBlockController {
    // Shields become effective after five use ticks. Keep one further tick for an
    // actual defensive window instead of releasing as soon as the warmup finishes.
    private static final int MIN_SHIELD_HOLD_TICKS = 6;

    private final Module parent;
    public final Minecraft mc = Minecraft.getInstance();
    private ClickDelayCalculator clickDelayCalculator;
    public boolean blocking;
    private Hand ownedHand;
    private ItemStack ownedStack = ItemStack.EMPTY;
    private int blockStartedTick = Integer.MIN_VALUE;
    private int ownedSlot = -1;
    private int ownedServerSlot = -1;
    private String ownedMode;
    private int lastAttackTick = Integer.MIN_VALUE;
    private int pauseUntilTick;
    private int lastIntaveCycleTick = Integer.MIN_VALUE;
    private PredictionAutoBlock prediction;

    public AutoBlockController(Module parent) {
        this.parent = parent;
        initializeClickDelayCalculator();
    }

    public boolean isBlocking() { return blocking && ("Fake".equals(ownedMode) || ownsCurrentUse()); }
    public boolean isMovementBlocking() { return ownsCurrentUse(); }
    public void setBlockingState(boolean value) { blocking = value; }
    public void setPredictionAutoBlock(PredictionAutoBlock value) { prediction = value; }

    private boolean legacy() {
        return JelloPortal.getVersion().olderThanOrEqualTo(ProtocolVersion.v1_8);
    }

    public boolean isLegacyProtocol() { return legacy(); }

    private Hand blockHand() {
        if (mc.player == null) return null;
        if (legacy()) return mc.player.getHeldItemMainhand().getItem() instanceof SwordItem ? Hand.MAIN_HAND : null;
        if (mc.player.getHeldItemOffhand().getItem() instanceof ShieldItem
                && !mc.player.getCooldownTracker().hasCooldown(mc.player.getHeldItemOffhand().getItem())) return Hand.OFF_HAND;
        return mc.player.getHeldItemMainhand().getItem() instanceof ShieldItem
                && !mc.player.getCooldownTracker().hasCooldown(mc.player.getHeldItemMainhand().getItem()) ? Hand.MAIN_HAND : null;
    }

    public boolean canAutoBlock() {
        String mode = parent.getStringSettingValueByName("Autoblock Mode");
        boolean fake = "Fake".equals(mode);
        if ("None".equals(mode) || "Legit".equals(mode) || "Prediction".equals(mode)) return false;
        if (("Imperfect".equals(mode) || "ReBlock".equals(mode))
                && mc.player != null && lastAttackTick == mc.player.ticksExisted) return false;
        if ("Dual Sword".equals(mode) && legacy() && findAlternateSwordSlot() < 0) return false;
        return mc.player != null && mc.getConnection() != null && !blocking
                && !mc.player.isHandActive()
                && (blockHand() != null || fake && mc.player.getHeldItemMainhand().getItem() instanceof SwordItem)
                && mc.player.ticksExisted >= pauseUntilTick
                && (lastAttackTick == Integer.MIN_VALUE || mc.player.ticksExisted - lastAttackTick >=
                    (int) CombatTargeting.number(parent, "Reblock Ticks", 0));
    }

    public void performAutoBlock(Entity target, float yaw, float pitch) {
        if (!canAutoBlock()) return;
        String mode = parent.getStringSettingValueByName("Autoblock Mode");
        if ("Fake".equals(mode)) {
            blocking = true;
            ownedMode = mode;
            return;
        }

        Hand hand = blockHand();
        if (hand == null) return;
        mc.playerController.syncCurrentPlayItem();
        if (usesInteractSequence(mode)) {
            Vector3d hit = CombatTargeting.hit(target, new Rotation(yaw, pitch),
                    parent.getNumberValueBySettingName("Range"), 0, true);
            if (hit != null) {
                mc.getConnection().sendPacket(new CUseEntityPacket(target, hand,
                        hit.subtract(target.getPositionVec()), mc.player.isSneaking()));
                mc.getConnection().sendPacket(new CUseEntityPacket(target, hand, mc.player.isSneaking()));
            }
        }
        if (usesHeldSlotPulse(mode)) pulseHeldSlot();
        startBlock(hand, mode, yaw, pitch);
    }

    private boolean usesInteractSequence(String mode) {
        // Rise sends Watchdog/Dual Sword entity interactions after the ATTACK packet.
        // These custom modes still use the optional pre-block interaction action.
        return "Interact".equals(mode)
                || "Packet".equals(mode)
                    && parent.getBooleanValueFromSettingName("Interact autoblock");
    }

    private boolean usesPostAttackInteraction(String mode) {
        return "Watchdog".equals(mode) || "Dual Sword".equals(mode);
    }

    /** Emits the reference's post-ATTACK interact packets for Watchdog/Dual Sword. */
    public void afterAttack(Entity target, float yaw, float pitch) {
        String mode = parent.getStringSettingValueByName("Autoblock Mode");
        if (!usesPostAttackInteraction(mode) || target == null || mc.player == null || mc.world == null
                || mc.getConnection() == null || mc.world.getEntityByID(target.getEntityId()) != target) return;
        double reach = CombatTargeting.number(parent, "Range", 4);
        double wallReach = CombatTargeting.flag(parent, "Through walls", false)
                ? Math.min(reach, CombatTargeting.number(parent, "Wall Range", 0)) : 0;
        Vector3d hit = CombatTargeting.hit(target, new Rotation(yaw, pitch), reach, wallReach, false);
        if (hit == null) return;

        Hand hand = blockHand();
        if (hand == null) return;
        Vector3d relativeHit = hit.subtract(target.getPositionVec());
        mc.getConnection().sendPacket(new CUseEntityPacket(target, hand, relativeHit, mc.player.isSneaking()));
        mc.getConnection().sendPacket(new CUseEntityPacket(target, hand, mc.player.isSneaking()));
    }

    private boolean usesHeldSlotPulse(String mode) {
        return "Grim".equals(mode) || "Old Intave".equals(mode) || "New NCP".equals(mode)
                || "WD 1.12".equals(mode);
    }

    private void pulseHeldSlot() {
        if (mc.player == null || mc.getConnection() == null) return;
        int currentSlot = mc.player.inventory.currentItem;
        int alternateSlot = (currentSlot + 1 + ThreadLocalRandom.current().nextInt(8)) % 9;
        mc.getConnection().sendPacket(new CHeldItemChangePacket(alternateSlot));
        mc.getConnection().sendPacket(new CHeldItemChangePacket(currentSlot));
    }

    private void startBlock(Hand hand, String mode, float yaw, float pitch) {
        if (hand == null || mc.player == null || mc.getConnection() == null) return;
        mc.playerController.syncCurrentPlayItem();
        int selectedSlot = mc.player.inventory.currentItem;
        if (ownedSlot < 0) ownedSlot = selectedSlot;
        if ("Dual Sword".equals(mode) && legacy()) {
            int alternateSword = ownedServerSlot >= 0 ? ownedServerSlot : findAlternateSwordSlot();
            if (alternateSword >= 0) {
                if (ownedServerSlot != alternateSword) {
                    mc.getConnection().sendPacket(new CHeldItemChangePacket(alternateSword));
                }
                ownedServerSlot = alternateSword;
            }
        }
        // SwordItem activates the local hand on legacy protocols; ShieldItem does
        // the same on modern ones. Both must take the native item-use path so
        // movement, NoSlow and ownership observe the same use as a manual click.
        mc.playerController.processRightClick(mc.player, mc.world, hand, yaw, pitch);
        if (!mc.player.isHandActive() || mc.player.getActiveHand() != hand) return;
        ownedHand = hand;
        ownedStack = mc.player.getActiveItemStack();
        ownedMode = mode;
        blockStartedTick = mc.player.ticksExisted;
        blocking = true;
    }

    private int findAlternateSwordSlot() {
        if (mc.player == null) return -1;
        int selected = mc.player.inventory.currentItem;
        for (int slot = 0; slot < 9; slot++) {
            if (slot != selected && mc.player.inventory.getStackInSlot(slot).getItem() instanceof SwordItem) return slot;
        }
        return -1;
    }

    @EventTarget
    public void onSendPacket(EventSendPacket event) {
        if (event.cancelled || !parent.isEnabled() || mc.player == null || mc.getConnection() == null
                || !(event.packet instanceof CPlayerPacket movement)
                || !"Intave".equals(parent.getStringSettingValueByName("Autoblock Mode")) || !legacy()
                || !blocking || ownedHand == null || mc.player.ticksExisted == lastIntaveCycleTick) return;

        event.cancelled = true;
        lastIntaveCycleTick = mc.player.ticksExisted;
        Hand hand = ownedHand;
        var connection = mc.getConnection();
        try {
            // Match Rise's packet path: ordinary release/use packets remain visible to
            // packet-order consumers; only the already-cancelled movement packet bypasses events.
            AutoBlockPacketSequence.runIntave(
                    () -> connection.sendPacket(new CPlayerDiggingPacket(
                            CPlayerDiggingPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN)),
                    () -> connection.getNetworkManager().sendNoEventPacket(movement),
                    () -> connection.sendPacket(new CPlayerTryUseItemPacket(hand)),
                    () -> connection.sendPacket(new CPlayerDiggingPacket(
                            CPlayerDiggingPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN)));
        } finally {
            clearOwnedState();
        }
    }

    public void stopAutoBlock() {
        if (shouldReleaseOwnedUse() && mc.getConnection() != null) {
            mc.getConnection().sendPacket(new CPlayerDiggingPacket(
                    CPlayerDiggingPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
        }
        restoreOwnedServerSlot();
        clearOwnedState();
    }

    private void restoreOwnedServerSlot() {
        if (ownedServerSlot >= 0 && mc.player != null && mc.getConnection() != null) {
            // Restore the latest user selection, not the stale selection captured when spoofing began.
            int restoreSlot = mc.player.inventory.currentItem;
            if (ownedServerSlot != restoreSlot) {
                mc.getConnection().sendPacket(new CHeldItemChangePacket(restoreSlot));
            }
        }
        ownedServerSlot = -1;
        ownedSlot = -1;
    }

    /** Drop only the active use state so a Dual Sword attack can use its alternate server slot. */
    private void releaseBlockForAttack() {
        if (shouldReleaseOwnedUse() && mc.getConnection() != null) {
            mc.getConnection().sendPacket(new CPlayerDiggingPacket(
                    CPlayerDiggingPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
        }
        clearActiveHand();
        blocking = false;
    }

    private boolean shouldReleaseOwnedUse() {
        // RELEASE_USE_ITEM has no hand field: never apply it to another active
        // item, but still clean up our server use if the local hand was reset.
        return ownedHand != null && mc.player != null
                && (!mc.player.isHandActive() || ownsCurrentUse());
    }

    private boolean ownsCurrentUse() {
        return ownedHand != null && mc.player != null && mc.player.isHandActive()
                && mc.player.getActiveHand() == ownedHand
                && ItemStack.areItemsEqualIgnoreDurability(mc.player.getActiveItemStack(), ownedStack);
    }

    private void clearActiveHand() {
        if (ownsCurrentUse()) mc.player.resetActiveHand();
        ownedHand = null;
        ownedStack = ItemStack.EMPTY;
        blockStartedTick = Integer.MIN_VALUE;
    }

    private void clearOwnedState() {
        clearActiveHand();
        ownedMode = null;
        ownedSlot = -1;
        ownedServerSlot = -1;
        blocking = false;
    }

    /** Called on world replacement: never sends a release into the new connection. */
    public void reset() {
        clearOwnedState();
        lastAttackTick = Integer.MIN_VALUE;
        pauseUntilTick = 0;
        lastIntaveCycleTick = Integer.MIN_VALUE;
    }

    public void tick(boolean hasTarget) {
        if (mc.player == null) { reset(); return; }
        boolean selectedSlotChanged = ownedSlot >= 0 && ownedSlot != mc.player.inventory.currentItem;
        boolean alternateSwordMissing = ownedServerSlot >= 0
                && (ownedServerSlot > 8 || !(mc.player.inventory.getStackInSlot(ownedServerSlot).getItem() instanceof SwordItem));
        if (!hasTarget || ownedMode != null && !ownedMode.equals(parent.getStringSettingValueByName("Autoblock Mode"))
                || selectedSlotChanged || alternateSwordMissing
                || ownedHand != null && (blockHand() != ownedHand || !ownsCurrentUse())) {
            stopAutoBlock();
        }
    }

    public boolean canAttackThisTick() {
        if (!"Dual Sword".equals(parent.getStringSettingValueByName("Autoblock Mode")) || !legacy()
                || mc.player == null || lastAttackTick == Integer.MIN_VALUE) return true;
        return mc.player.ticksExisted - lastAttackTick >= 2;
    }

    public boolean prepareForAttack() {
        if (mc.player == null || shouldPreservePredictionBlock()) return false;
        String mode = parent.getStringSettingValueByName("Autoblock Mode");
        if (ownedMode != null && !ownedMode.equals(mode)) stopAutoBlock();
        if (ownedHand != null && (!ownsCurrentUse() || blockHand() != ownedHand)) stopAutoBlock();
        if (ownedHand != null && !legacy()
                && mc.player.ticksExisted - blockStartedTick < MIN_SHIELD_HOLD_TICKS) return false;
        if (ownedHand != null) {
            if ("Dual Sword".equals(ownedMode) && legacy()) releaseBlockForAttack();
            else stopAutoBlock();
            pauseUntilTick = mc.player.ticksExisted + (int) CombatTargeting.number(parent, "Pause On Unblock", 0);
        }
        // A meal, potion or manual shield use belongs to the player.
        return !mc.player.isHandActive() && mc.player.ticksExisted >= pauseUntilTick;
    }

    public void onAttackCompleted() {
        lastAttackTick = mc.player == null ? Integer.MIN_VALUE : mc.player.ticksExisted;
    }

    public void releaseFullBlock() { stopAutoBlock(); }
    public boolean shouldPreservePredictionBlock() { return prediction != null && prediction.shouldHoldBlock(); }
    public boolean shouldCancelStopUsingItem() {
        return parent.isEnabled() && ownsCurrentUse() && isPredictionBlockItemStillHeld()
                || shouldPreservePredictionBlock();
    }
    public boolean hasPredictionBlockItem() { return !legacy() && blockHand() != null; }
    public boolean canPredictionBlock() {
        return hasPredictionBlockItem() && !blocking && mc.player != null && !mc.player.isHandActive();
    }
    public boolean startPredictionBlock() {
        if (!canPredictionBlock()) return false;
        startBlock(blockHand(), "Prediction", mc.player.lastReportedYaw, mc.player.lastReportedPitch);
        return ownedHand != null;
    }
    public boolean isPredictionShield() { return hasPredictionBlockItem(); }
    public boolean isPredictionBlockItemStillHeld() { return ownsCurrentUse() && ownedHand == blockHand(); }

    public void initializeClickDelayCalculator() {
        clickDelayCalculator = new ClickDelayCalculator(parent.getNumberValueBySettingName("Min CPS"),
                parent.getNumberValueBySettingName("Max CPS"));
    }
    public long getAttackIntervalNanos() { return clickDelayCalculator.getClickDelayNanos(); }
    public void updateCpsTimings() {
        clickDelayCalculator.setMinMax(parent.getNumberValueBySettingName("Min CPS"), parent.getNumberValueBySettingName("Max CPS"));
        clickDelayCalculator.nextClickDelay();
    }
}
