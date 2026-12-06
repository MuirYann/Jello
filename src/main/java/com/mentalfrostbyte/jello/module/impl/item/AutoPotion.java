package com.mentalfrostbyte.jello.module.impl.item;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.KillAura;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.game.player.InvManagerUtil;
import com.mentalfrostbyte.jello.util.game.player.combat.RotationUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SplashPotionItem;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.potion.Effect;
import net.minecraft.potion.EffectInstance;
import net.minecraft.potion.Effects;
import net.minecraft.util.Hand;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Behavior reference: LB AutoBuff Pot/StatusEffectBasedBuff; local 1.16 event/slot adapter. */
public class AutoPotion extends Module {
    public int field23808;
    public int field23809;
    public int field23810 = -1;
    public int field23811;
    private int preparedSlot = -1;
    private ItemStack preparedPotion = ItemStack.EMPTY;

    public AutoPotion() {
        super(ModuleCategory.ITEM, "AutoPotion", "Automatically throws healing or speed splash potions");
        registerSetting(new NumberSetting<Float>("Health", "Maximum health before healing.", 6.0F, 0.5F, 10.0F, 0.5F));
        registerSetting(new BooleanSetting("Predict", "Predicts where to pot when moving.", true));
        registerSetting(new BooleanSetting("Instant", "Instant potting (more packets).", false));
        registerSetting(new BooleanSetting("Speed", "Uses Speed pots.", true));
        registerSetting(new BooleanSetting("Regen", "Uses Regen pots.", true));
        registerSetting(new BooleanSetting("Custom potion", "Allow the use of custom potions", false));
        registerSetting(new BooleanSetting("In fight", "Allows using autopot with killaura", true));
    }

    @Override
    public void onEnable() {
        field23808 = 0;
        field23809 = 0;
        clearPrepared();
    }

    @Override
    public void onDisable() { restore(); }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) {
        clearPrepared();
        field23808 = field23809 = 0;
    }

    @EventTarget
    @LowestPriority
    public void method16629(EventMotion event) {
        if (!isEnabled()) return;
        if (!event.isPre()) {
            if (field23811 == 1) {
                try {
                    if (canOperate() && mc.player.inventory.currentItem == preparedSlot
                            && ItemStack.areItemStacksEqual(mc.player.getHeldItemMainhand(), preparedPotion)) {
                        mc.playerController.processRightClick(mc.player, mc.world, Hand.MAIN_HAND);
                    }
                } finally {
                    restore();
                }
            }
            return;
        }
        if (!canOperate()) {
            restore();
            return;
        }
        field23808++;
        field23809 = mc.player.isOnGround() ? field23809 + 1 : 0;
        if (field23809 < 2 || field23811 != 0 || !getBooleanValueFromSettingName("In fight") && KillAura.targetEntity != null) return;
        int effect = -1;
        if (mc.player.getHealth() <= getNumberValueBySettingName("Health") * 2.0F && field23808 > 18) {
            if (method16632(Effect.getId(Effects.INSTANT_HEALTH)) >= 0) effect = Effect.getId(Effects.INSTANT_HEALTH);
            else if (getBooleanValueFromSettingName("Regen") && method16632(Effect.getId(Effects.REGENERATION)) >= 0) {
                effect = Effect.getId(Effects.REGENERATION);
            }
        }
        if (effect < 0 && field23808 > 60 && getBooleanValueFromSettingName("Speed")) effect = Effect.getId(Effects.SPEED);
        if (effect >= 0) method16634(event, method16631(), effect);
    }

    private boolean canOperate() {
        return mc.player != null && mc.world != null && mc.getConnection() != null && mc.playerController != null
                && mc.player.isAlive() && !mc.player.isSpectator() && mc.currentScreen == null
                && mc.player.openContainer == mc.player.container && mc.player.inventory.getItemStack().isEmpty()
                && !mc.player.isHandActive();
    }

    public float[] method16630() {
        if (!getBooleanValueFromSettingName("Predict")) return new float[]{mc.player.rotationYaw, 90.0F};
        // A short landing horizon stays within the splash radius; the old 26-tick lead threw far ahead.
        float[] rotation = RotationUtil.rotationToPos(mc.player.getPosX() + mc.player.getMotion().x * 4.0,
                mc.player.getPosZ() + mc.player.getMotion().z * 4.0, mc.player.getBoundingBox().minY - 0.1);
        rotation[1] = Math.max(75.0F, Math.min(90.0F, rotation[1]));
        return rotation;
    }

    public int method16631() {
        for (int slot = 36; slot < 45; slot++) if (mc.player.container.getSlot(slot).getStack().isEmpty()) return slot - 36;
        return mc.player.inventory.currentItem;
    }

    /** Chooses the strongest useful splash potion, with duration and hotbar access as tie breakers. */
    public int method16632(int effectId) {
        Effect wanted = Effect.get(effectId);
        if (wanted == null) return -1;
        int best = -1;
        int bestAmplifier = -1;
        int bestDuration = -1;
        EffectInstance active = mc.player.getActivePotionEffect(wanted);
        for (int slot = 9; slot < 45; slot++) {
            ItemStack stack = mc.player.container.getSlot(slot).getStack();
            if (!(stack.getItem() instanceof SplashPotionItem) || InvManagerUtil.hasNegativePotionEffects(stack)) continue;
            List<EffectInstance> effects = InvManagerUtil.getPotionEffects(stack);
            if (effects == null || effects.isEmpty() || !getBooleanValueFromSettingName("Custom potion") && method16633(effects) != 1) continue;
            for (EffectInstance effect : effects) {
                if (effect.getPotion() != wanted || active != null && active.getAmplifier() >= effect.getAmplifier()) continue;
                if (effect.getAmplifier() > bestAmplifier || effect.getAmplifier() == bestAmplifier
                        && (effect.getDuration() > bestDuration || effect.getDuration() == bestDuration && slot >= 36 && best < 36)) {
                    best = slot;
                    bestAmplifier = effect.getAmplifier();
                    bestDuration = effect.getDuration();
                }
            }
        }
        return best;
    }

    public int method16633(List<EffectInstance> effects) {
        Set<Effect> distinct = new HashSet<>();
        if (effects != null) for (EffectInstance effect : effects) distinct.add(effect.getPotion());
        return distinct.size();
    }

    public void method16634(EventMotion event, int hotbarSlot, int effectId) {
        if (!canOperate() || field23811 != 0) return;
        int source = method16632(effectId);
        if (source < 0) return;
        if (source < 36) {
            if (Client.getInstance().playerTracker.getMode() > 2) InvManagerUtil.clickSlot(source, Math.max(0, Math.min(8, hotbarSlot)));
            return;
        }
        field23810 = mc.player.inventory.currentItem;
        preparedSlot = source - 36;
        preparedPotion = mc.player.container.getSlot(source).getStack().copy();
        field23808 = 0;
        field23811 = 1;
        KillAura.attackCooldown = 2;
        mc.player.inventory.currentItem = preparedSlot;
        mc.playerController.syncCurrentPlayItem();
        float[] rotation = method16630();
        if (getBooleanValueFromSettingName("Instant")) {
            mc.getConnection().sendPacket(new CPlayerPacket.RotationPacket(rotation[0], rotation[1], event.isOnGround()));
            mc.playerController.processRightClick(mc.player, mc.world, Hand.MAIN_HAND);
            mc.getConnection().sendPacket(new CPlayerPacket.RotationPacket(event.getYaw(), event.getPitch(), event.isOnGround()));
            restore();
        } else {
            event.setYaw(rotation[0]);
            event.setPitch(rotation[1]);
        }
    }

    private void restore() {
        if (mc.player != null && mc.playerController != null && mc.getConnection() != null
                && mc.player.inventory.currentItem == preparedSlot && field23810 >= 0 && field23810 < 9) {
            mc.player.inventory.currentItem = field23810;
            mc.playerController.syncCurrentPlayItem();
        }
        clearPrepared();
    }

    private void clearPrepared() {
        field23810 = -1;
        field23811 = 0;
        preparedSlot = -1;
        preparedPotion = ItemStack.EMPTY;
    }
}
