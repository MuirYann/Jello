/*
 * Semantic port of LiquidBounce ModuleReach adapted to the native 1.16 raycaster.
 * Copyright (c) 2015-2026 CCBlueX. GPL-3.0-or-later.
 * Source revision: 7be2a92c2c79b4ce33b9d1dc87e9049940bdf335.
 */
package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.event.impl.game.action.EventClick;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.EntityRayTraceResult;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;

import java.util.Optional;

/**
 * LB ModuleReach (7be2a92) reach semantics adapted to 1.16's click/raycast hook.
 * Both block and entity reach use real hit positions, selecting the nearest unobstructed hit.
 */
public class InteractRange extends Module {
    public InteractRange() {
        super(ModuleCategory.COMBAT, "InteractRange", "Extends block and entity interaction reach");
        registerSetting(new NumberSetting<>("Range", "Block and entity interaction range", 4.0F, 3.0F, 8.0F, 0.01F));
    }

    @EventTarget
    @HighestPriority
    public void onClick(EventClick event) {
        if (!isEnabled() || event.cancelled || event.getButton() == EventClick.Button.MID
                || mc.player == null || mc.world == null || mc.currentScreen != null
                || mc.playerController == null || !mc.player.isAlive()) return;
        double configured = getNumberValueBySettingName("Range");
        double range = Double.isFinite(configured) ? Math.max(3.0, Math.min(8.0, configured)) : 4.0;
        Vector3d eye = mc.player.getEyePosition(1.0F);
        Vector3d delta = mc.player.getLook(1.0F).scale(range);
        Vector3d end = eye.add(delta);
        BlockRayTraceResult block = mc.world.rayTraceBlocks(new RayTraceContext(eye, end,
                RayTraceContext.BlockMode.OUTLINE, RayTraceContext.FluidMode.NONE, mc.player));
        double nearest = block.getType() == RayTraceResult.Type.BLOCK
                ? eye.squareDistanceTo(block.getHitVec()) : range * range;
        RayTraceResult result = block;
        AxisAlignedBB search = mc.player.getBoundingBox().expand(delta).grow(1.0);
        for (Entity entity : mc.world.getEntitiesInAABBexcluding(mc.player, search,
                candidate -> !candidate.isSpectator() && candidate.canBeCollidedWith())) {
            if (entity.getLowestRidingEntity() == mc.player.getLowestRidingEntity()) continue;
            AxisAlignedBB bounds = entity.getBoundingBox().grow(entity.getCollisionBorderSize());
            Optional<Vector3d> intercept = bounds.rayTrace(eye, end);
            Vector3d hit = bounds.contains(eye) ? eye : intercept.orElse(null);
            if (hit == null) continue;
            double distance = eye.squareDistanceTo(hit);
            if (distance < nearest) {
                nearest = distance;
                result = new EntityRayTraceResult(entity, hit);
            }
        }
        mc.objectMouseOver = result;
    }
}
