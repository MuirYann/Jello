package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.attributes.Attributes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.network.play.server.SEntityStatusPacket;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowerPriority;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class MitigationDetector extends Module {
    private final NumberSetting<Float> threshold;
    private final Map<Integer, Float> entityHealthMap = new HashMap<>();
    private final Map<Integer, Long> lastAttackMap = new HashMap<>();
    private boolean mitigating = false;
    private float mitigationRatio = 1.0F;
    private int mitigationWarnings = 0;
    private long lastMitigationTime = 0;
    private float lastExpectedDamage = 0;
    private float lastActualDamage = 0;
    private long lastHitTime = 0;
    private int lastAttackedEntityId = -1;

    public MitigationDetector() {
        super(ModuleCategory.COMBAT, "MitigationDetector", "Detects when anticheats like Polar reduce your damage");
        this.registerSetting(this.threshold = new NumberSetting<>("Threshold", "Damage ratio threshold (actual/expected)", 0.5F, 0.1F, 1.0F, 0.05F));
    }

    private float getExpectedDamage(LivingEntity target) {
        if (mc.player == null) return 0;

        float baseDamage = (float) mc.player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        if (baseDamage <= 0) baseDamage = 1;

        boolean critical = !mc.player.isOnGround()
                && !mc.player.isInWater()
                && !mc.player.isInLava()
                && !mc.player.isPassenger()
                && mc.player.fallDistance > 0;

        float damage = baseDamage;
        if (critical) {
            damage *= 1.5F;
        }

        ItemStack heldItem = mc.player.getHeldItemMainhand();
        int sharpness = EnchantmentHelper.getEnchantmentLevel(Enchantments.SHARPNESS, heldItem);
        if (sharpness > 0) {
            damage += 0.5F * sharpness + 0.5F;
        }

        if (target instanceof PlayerEntity) {
            int armorValue = target.getTotalArmorValue();
            if (armorValue > 0) {
                float armorReduction = armorValue * 4.0F;
                damage *= Math.max(0, 1.0F - armorReduction / 100.0F);
            }
        }

        return Math.max(0, damage);
    }

    @EventTarget
    @LowerPriority
    public void onSendPacket(EventSendPacket event) {
        if (!this.isEnabled() || mc.world == null) return;

        if (event.packet instanceof CUseEntityPacket packet) {
            if (packet.getAction() == CUseEntityPacket.Action.ATTACK) {
                net.minecraft.entity.Entity target = packet.getEntityFromWorld(mc.world);
                if (target != null) {
                    if (target instanceof LivingEntity living) {
                        entityHealthMap.put(target.getEntityId(), living.getHealth());
                    }
                    lastAttackMap.put(target.getEntityId(), System.currentTimeMillis());
                }
            }
        }
    }

    @EventTarget
    @LowerPriority
    public void onReceivePacket(EventReceivePacket event) {
        if (!this.isEnabled() || mc.world == null) return;

        if (event.packet instanceof SEntityStatusPacket packet) {
            if (packet.getOpCode() == 2) {
                net.minecraft.entity.Entity hitEntity = packet.getEntity(mc.world);
                if (hitEntity instanceof LivingEntity living) {
                    int entityId = hitEntity.getEntityId();
                    long now = System.currentTimeMillis();
                    long attackTime = lastAttackMap.getOrDefault(entityId, 0L);

                    if (now - attackTime < 500 || now - this.lastHitTime < 100) {
                        return;
                    }
                    this.lastHitTime = now;

                    float healthAfter = living.getHealth();
                    float healthBefore = entityHealthMap.getOrDefault(entityId, healthAfter);
                    if (healthBefore < healthAfter) {
                        healthBefore = healthAfter;
                    }

                    float actualDamage = Math.max(0, healthBefore - healthAfter);
                    float expectedDamage = getExpectedDamage(living);

                    float ratio = expectedDamage > 0 ? actualDamage / expectedDamage : 1.0F;

                    this.lastExpectedDamage = expectedDamage;
                    this.lastActualDamage = actualDamage;
                    this.lastAttackedEntityId = entityId;

                    if (expectedDamage > 1.0F && ratio < this.threshold.currentValue) {
                        this.mitigating = true;
                        this.mitigationRatio = ratio;
                        this.mitigationWarnings++;
                        this.lastMitigationTime = now;
                    }

                    entityHealthMap.put(entityId, healthAfter);
                }
            }
        }
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (!this.isEnabled()) return;

        if (System.currentTimeMillis() - this.lastMitigationTime > 3000) {
            this.mitigating = false;
        }

        Iterator<Map.Entry<Integer, Long>> it = lastAttackMap.entrySet().iterator();
        while (it.hasNext()) {
            if (System.currentTimeMillis() - it.next().getValue() > 10000) {
                it.remove();
            }
        }
    }

    @EventTarget
    @LowerPriority
    public void onRender2D(EventRender2DOffset event) {
        if (!this.isEnabled() || mc.player == null) return;

        int y = event.getYOffset() + 30;

        if (this.mitigating) {
            GL11.glPushMatrix();

            String text = "! MITIGATION !";
            float textWidth = ResourceRegistry.JelloLightFont20.getWidth(text);
            float x = (mc.getMainWindow().getWidth() - textWidth) / 2.0F;

            RenderUtil.drawString(
                    ResourceRegistry.JelloLightFont20,
                    x + 1, y + 1,
                    text,
                    RenderUtil2.applyAlpha(0xFF000000, 0.6F)
            );

            RenderUtil.drawString(
                    ResourceRegistry.JelloLightFont20,
                    x, y,
                    text,
                    RenderUtil2.applyAlpha(0xFFFF4444, 1.0F)
            );

            String detail = String.format("Ratio: %.0f%%  Expected: %.1f  Actual: %.1f",
                    this.mitigationRatio * 100, this.lastExpectedDamage, this.lastActualDamage);
            float detailWidth = ResourceRegistry.JelloLightFont14.getWidth(detail);
            float detailX = (mc.getMainWindow().getWidth() - detailWidth) / 2.0F;

            RenderUtil.drawString(
                    ResourceRegistry.JelloLightFont14,
                    detailX + 1, y + 22 + 1,
                    detail,
                    RenderUtil2.applyAlpha(0xFF000000, 0.5F)
            );

            RenderUtil.drawString(
                    ResourceRegistry.JelloLightFont14,
                    detailX, y + 22,
                    detail,
                    RenderUtil2.applyAlpha(0xFFFF8888, 1.0F)
            );

            GL11.glPopMatrix();
        }
    }

    public void recordAttack(int entityId) {
        net.minecraft.entity.Entity entity = mc.world.getEntityByID(entityId);
        if (entity instanceof LivingEntity living) {
            entityHealthMap.put(entityId, living.getHealth());
        }
        lastAttackMap.put(entityId, System.currentTimeMillis());
    }
}
