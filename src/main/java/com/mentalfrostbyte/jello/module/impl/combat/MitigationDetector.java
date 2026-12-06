package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.mitigation.DamageObservation;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.attributes.Attributes;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.potion.Effects;
import net.minecraft.util.CombatRules;
import net.minecraft.util.DamageSource;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Local diagnostic: LB 7be2a92 has no corresponding mitigation detector.
 * Damage estimates follow this tree's PlayerEntity/LivingEntity formulas. Only observed health
 * decreases near an attack are samples; hurt animation packets and absent metadata are not damage.
 * Other attackers and server plugins remain unobservable, so the display reports low damage, not proof of anticheat.
 */
public class MitigationDetector extends Module {
    private final Map<LivingEntity, DamageObservation> pending = new HashMap<>();
    private int lowDamageSamples;
    private boolean mitigating;
    private float mitigationRatio = 1.0F;
    private float lastExpectedDamage;
    private float lastActualDamage;
    private long lastMitigationAt;

    public MitigationDetector() {
        super(ModuleCategory.COMBAT, "MitigationDetector", "Reports repeated unexpectedly low observed damage");
        registerSetting(new NumberSetting<>("Threshold", "Observed/estimated damage ratio", 0.5F, 0.1F, 1.0F, 0.05F));
        registerSetting(new NumberSetting<>("Samples", "Consecutive low damage observations before warning", 3, 2, 10, 1));
    }

    @Override
    public void onEnable() { reset(); }

    @Override
    public void onDisable() { reset(); }

    @EventTarget
    public void onWorldChange(EventLoadWorld event) { reset(); }

    private void reset() {
        pending.clear();
        lowDamageSamples = 0;
        mitigating = false;
        mitigationRatio = 1.0F;
        lastExpectedDamage = 0.0F;
        lastActualDamage = 0.0F;
        lastMitigationAt = 0L;
    }

    private float expectedDamage(LivingEntity target) {
        boolean legacy = Criticals.isLegacyCombat();
        float strength = legacy ? 1.0F : mc.player.getCooledAttackStrength(0.5F);
        float base = (float) mc.player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        base *= 0.2F + strength * strength * 0.8F;
        if (Criticals.wouldDoCriticalHit() || Criticals.willInjectCritical(target)) base *= 1.5F;
        float enchant = legacy
                ? EnchantmentHelper.getEnchantmentLevel(Enchantments.SHARPNESS, mc.player.getHeldItemMainhand()) * 1.25F
                : EnchantmentHelper.getModifierForCreature(mc.player.getHeldItemMainhand(), target.getCreatureAttribute()) * strength;
        float damage = base + enchant;
        DamageSource source = DamageSource.causePlayerDamage(mc.player);
        if (legacy) damage *= 1.0F - Math.min(20, target.getTotalArmorValue()) * 0.04F;
        else damage = CombatRules.getDamageAfterAbsorb(damage, target.getTotalArmorValue(),
                (float) target.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        if (target.isPotionActive(Effects.RESISTANCE)) {
            damage *= Math.max(0.0F, 1.0F - (target.getActivePotionEffect(Effects.RESISTANCE).getAmplifier() + 1) * 0.2F);
        }
        int protection = EnchantmentHelper.getEnchantmentModifierDamage(target.getArmorInventoryList(), source);
        damage = CombatRules.getDamageAfterMagicAbsorb(damage, protection);
        return Math.max(0.0F, damage);
    }

    @EventTarget
    @LowestPriority
    public void onSendPacket(EventSendPacket event) {
        if (!isEnabled() || event.cancelled || mc.world == null || mc.player == null
                || !(event.packet instanceof CUseEntityPacket use) || use.getAction() != CUseEntityPacket.Action.ATTACK) return;
        if (use.getEntityFromWorld(mc.world) instanceof LivingEntity target) record(target);
    }

    /** Retained for existing callers; identity and health snapshots are taken now, not after the hurt animation. */
    public void recordAttack(int entityId) {
        if (isEnabled() && mc.world != null && mc.player != null
                && mc.world.getEntityByID(entityId) instanceof LivingEntity target) record(target);
    }

    private void record(LivingEntity target) {
        if (!target.isAlive() || target.hurtTime > 0 || target.isActiveItemStackBlocking()
                || (!Criticals.isLegacyCombat() && mc.player.getCooledAttackStrength(0.5F) <= 0.9F)) return;
        long now = System.nanoTime();
        DamageObservation previous = pending.get(target);
        if (previous != null && !previous.isFinished(now)) return;
        float before = target.getHealth() + target.getAbsorptionAmount();
        float expected = Math.min(before, expectedDamage(target));
        if (expected > 1.0F) pending.put(target, new DamageObservation(now, before, expected));
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (!isEnabled() || mc.world == null || mc.player == null) {
            reset();
            return;
        }
        long now = System.nanoTime();
        if (now - lastMitigationAt > 3_000_000_000L) mitigating = false;
        Iterator<Map.Entry<LivingEntity, DamageObservation>> iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<LivingEntity, DamageObservation> entry = iterator.next();
            LivingEntity target = entry.getKey();
            DamageObservation observation = entry.getValue();
            if (mc.world.getEntityByID(target.getEntityId()) != target) {
                iterator.remove();
                continue;
            }
            Float observed = observation.observe(now, target.getHealth() + target.getAbsorptionAmount());
            if (observed != null) {
                lastActualDamage = observed;
                lastExpectedDamage = observation.expected();
                mitigationRatio = observed / observation.expected();
                if (mitigationRatio < getNumberValueBySettingName("Threshold")) {
                    if (++lowDamageSamples >= getNumberValueBySettingName("Samples")) {
                        mitigating = true;
                        lastMitigationAt = now;
                    }
                } else {
                    lowDamageSamples = 0;
                    mitigating = false;
                }
            }
            if (observation.isFinished(now)) iterator.remove();
        }
    }

    @EventTarget
    public void onRender2D(EventRender2DOffset event) {
        if (!isEnabled() || !mitigating || mc.player == null || mc.world == null) return;
        String text = "LOW OBSERVED DAMAGE";
        float x = (mc.getMainWindow().getWidth() - ResourceRegistry.JelloLightFont20.getWidth(text)) / 2.0F;
        int y = event.getYOffset() + 30;
        RenderUtil.drawString(ResourceRegistry.JelloLightFont20, x, y, text, 0xFFFF6655);
        String detail = String.format("Observed %.1f / estimated %.1f (%.0f%%)",
                lastActualDamage, lastExpectedDamage, mitigationRatio * 100.0F);
        float detailX = (mc.getMainWindow().getWidth() - ResourceRegistry.JelloLightFont14.getWidth(detail)) / 2.0F;
        RenderUtil.drawString(ResourceRegistry.JelloLightFont14, detailX, y + 22, detail, 0xFFFFAAAA);
    }
}
