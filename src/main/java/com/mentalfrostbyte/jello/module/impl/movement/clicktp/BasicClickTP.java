/*
 * Local teleport/reset-motion contract adapted from LiquidBounce GlobalSettingsTeleport,
 * Copyright (c) 2015-2026 CCBlueX. SPDX-License-Identifier: GPL-3.0-or-later
 * Path sampling and the retained Jello click/render frontend are local adaptation code.
 */
package com.mentalfrostbyte.jello.module.impl.movement.clicktp;

import com.mentalfrostbyte.jello.event.impl.game.action.EventClick;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.ClickTP;
import com.mentalfrostbyte.jello.util.system.math.counter.TimerUtil;
import com.mentalfrostbyte.jello.util.game.world.BoundingBox;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;

public class BasicClickTP extends Module {
    private final List<com.mentalfrostbyte.jello.util.system.math.vector.Vector3d> positions = new ArrayList<com.mentalfrostbyte.jello.util.system.math.vector.Vector3d>();
    private final TimerUtil timer = new TimerUtil();

    public BasicClickTP() {
        super(ModuleCategory.MOVEMENT, "Basic", "Basic click tp");
    }

    @Override
    public void onEnable() {
        this.positions.clear();
    }

    @Override
    public void onDisable() {
        this.positions.clear();
    }

    @EventTarget
    public void onClick(EventClick event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null || mc.getConnection() == null
                || mc.player.isPassenger() || event.getButton() != EventClick.Button.RIGHT
                || !mc.player.isSneaking() && this.getParent().getBooleanValueFromSettingName("Sneak")) {
            return;
        }
        var destination = ((ClickTP) this.getParent()).getTeleportDestination();
        if (destination == null) {
            return;
        }
        var start = new com.mentalfrostbyte.jello.module.impl.movement.compat.TeleportPath.Point(
                mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ());
        var end = new com.mentalfrostbyte.jello.module.impl.movement.compat.TeleportPath.Point(
                destination.x, destination.y, destination.z);
        // Validate the player's entire path at 1/4-block intervals before sending anything.
        for (var point : com.mentalfrostbyte.jello.module.impl.movement.compat.TeleportPath.steps(start, end, 0.25)) {
            if (!mc.world.hasNoCollisions(mc.player, mc.player.getBoundingBox().offset(
                    point.x() - start.x(), point.y() - start.y(), point.z() - start.z()))) {
                return;
            }
        }
        this.positions.clear();
        this.positions.add(new com.mentalfrostbyte.jello.util.system.math.vector.Vector3d(start.x(), start.y(), start.z()));
        var path = com.mentalfrostbyte.jello.module.impl.movement.compat.TeleportPath.steps(start, end, 8.0);
        for (int index = 0; index < path.size(); index++) {
            var point = path.get(index);
            boolean onGround = index == path.size() - 1;
            mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(point.x(), point.y(), point.z(), onGround));
            this.positions.add(new com.mentalfrostbyte.jello.util.system.math.vector.Vector3d(point.x(), point.y(), point.z()));
        }
        // Same local teleport/reset-motion contract as LB GlobalSettingsTeleport.teleportPlayer.
        mc.player.setPosition(destination.x, destination.y, destination.z);
        mc.player.setMotion(0.0, 0.0, 0.0);
        mc.player.fallDistance = 0.0F;
        event.cancelled = true;
        this.timer.reset();
        this.timer.start();
        if (this.getParent().getBooleanValueFromSettingName("Auto Disable")) {
            this.getParent().setEnabled(false);
        }
    }

    @EventTarget
    public void method16325(EventRender3D var1) {
        if (this.isEnabled() && this.positions != null && this.positions.size() != 0) {
            if (this.timer.getElapsedTime() > 4000L) {
                this.timer.stop();
                this.timer.reset();
                this.positions.clear();
            }

            GL11.glPushMatrix();
            GL11.glEnable(2848);
            GL11.glBlendFunc(770, 771);
            GL11.glEnable(3042);
            GL11.glDisable(3553);
            GL11.glDisable(2929);
            GL11.glEnable(32925);
            GL11.glLineWidth(1.4F);
            GL11.glColor4d(1.0, 1.0, 1.0, 1.0);
            GL11.glBegin(3);

            for (com.mentalfrostbyte.jello.util.system.math.vector.Vector3d var5 : this.positions) {
                GL11.glVertex3d(
                        var5.getX() - mc.gameRenderer.getActiveRenderInfo().getPos().getX(),
                        var5.getY() - mc.gameRenderer.getActiveRenderInfo().getPos().getY(),
                        var5.getZ() - mc.gameRenderer.getActiveRenderInfo().getPos().getZ());
            }

            GL11.glEnd();

            for (com.mentalfrostbyte.jello.util.system.math.vector.Vector3d var12 : this.positions) {
                double var6 = var12.getX() - mc.gameRenderer.getActiveRenderInfo().getPos().getX();
                double var8 = var12.getZ() - mc.gameRenderer.getActiveRenderInfo().getPos().getZ();
                BoundingBox var10 = new BoundingBox(
                        var6 - 0.3F,
                        var12.getY() - mc.gameRenderer.getActiveRenderInfo().getPos().getY(),
                        var8 - 0.3F,
                        var6 + 0.3F,
                        var12.getY() - mc.gameRenderer.getActiveRenderInfo().getPos().getY() + 1.6F,
                        var8 + 0.3F);
                RenderUtil.render3DColoredBox(var10,
                        RenderUtil.applyAlpha(ClientColors.PALE_ORANGE.getColor(), 0.2F));
            }

            GL11.glPushMatrix();
            GL11.glTranslated(
                    mc.gameRenderer.getActiveRenderInfo().getPos().getX(),
                    mc.gameRenderer.getActiveRenderInfo().getPos().getY(),
                    mc.gameRenderer.getActiveRenderInfo().getPos().getZ());
            GL11.glPopMatrix();
            GL11.glDisable(3042);
            GL11.glEnable(3553);
            GL11.glEnable(2929);
            GL11.glDisable(32925);
            GL11.glDisable(2848);
            GL11.glPopMatrix();
        }
    }
}