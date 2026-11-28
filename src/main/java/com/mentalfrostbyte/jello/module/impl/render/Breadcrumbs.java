package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMove;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoPath;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.List;

public class Breadcrumbs extends Module {
    private final List<Vector3d> breadcrumbsPath = new ArrayList<>();
    private final List<BlockPos> toGoRoute = new ArrayList<>();

    public Breadcrumbs() {
        super(ModuleCategory.RENDER, "Breadcrumbs", "Shows your taken path");
        this.registerSetting(new BooleanSetting("Fade Out", "Makes distant breadcrumbs fade out", true));
        this.registerSetting(new ColorSetting("Color", "The crumbs color", ClientColors.LIGHT_GREYISH_BLUE.getColor()));
        this.registerSetting(new ColorSetting("ToGo Color", "The ToGo route color", 0xFF55D6FF));
    }

    public void setToGoRoute(ToGoPath path) {
        this.toGoRoute.clear();
        if (path != null) {
            this.toGoRoute.addAll(path.getPoints());
        }
    }

    public void clearToGoRoute() {
        this.toGoRoute.clear();
    }

    @EventTarget
    public void onMove(EventMove event) {
        if (event.getX() != 0.0 || event.getY() != 0.0 || event.getZ() != 0.0) {
            this.breadcrumbsPath.add(new Vector3d(mc.player.getPosX(), mc.player.getPosY(), mc.player.getPosZ()));
        }
    }

    @EventTarget
    public void onWorldLoad(EventLoadWorld event) {
        this.breadcrumbsPath.clear();
        this.toGoRoute.clear();
    }

    @Override
    public void onDisable() {
        this.breadcrumbsPath.clear();
        this.toGoRoute.clear();
    }

    public Vector3d adjustForRendering(Vector3d position) {
        return position.add(
                new Vector3d(
                        -Minecraft.getInstance().gameRenderer.getActiveRenderInfo().getPos().getX(),
                        -Minecraft.getInstance().gameRenderer.getActiveRenderInfo().getPos().getY(),
                        -Minecraft.getInstance().gameRenderer.getActiveRenderInfo().getPos().getZ()));
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        Vector3d interpolatedPlayerPosition = new Vector3d(
                mc.player.lastTickPosX
                        - (mc.player.lastTickPosX - mc.player.getPosX()) * mc.getRenderPartialTicks(),
                mc.player.lastTickPosY
                        - (mc.player.lastTickPosY - mc.player.getPosY()) * mc.getRenderPartialTicks(),
                mc.player.lastTickPosZ
                        - (mc.player.lastTickPosZ - mc.player.getPosZ()) * mc.getRenderPartialTicks());

        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(2.0F);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glColor4fv(RenderUtil
                .method17709(RenderUtil.applyAlpha(this.parseSettingValueToIntBySettingName("Color"), 0.5F)));
        GL11.glBegin(GL11.GL_LINE_STRIP);

        for (Vector3d breadcrumb : this.breadcrumbsPath) {
            Vector3d adjustedBreadcrumb = this.adjustForRendering(breadcrumb);
            double distance = breadcrumb.distanceTo(interpolatedPlayerPosition);
            double fadeFactor = !this.getBooleanValueFromSettingName("Fade Out") ? 0.6F
                    : 1.0 - Math.min(1.0, distance / 14.0);
            if (!(distance > 24.0)) {
                GL11.glColor4fv(RenderUtil.method17709(RenderUtil
                        .applyAlpha(this.parseSettingValueToIntBySettingName("Color"), (float) fadeFactor)));
                GL11.glVertex3d(adjustedBreadcrumb.x, adjustedBreadcrumb.y, adjustedBreadcrumb.z);
            }
        }

        Vector3d adjustedPlayerPosition = this.adjustForRendering(interpolatedPlayerPosition);
        GL11.glVertex3d(adjustedPlayerPosition.x, adjustedPlayerPosition.y, adjustedPlayerPosition.z);
        GL11.glEnd();

        if (!this.toGoRoute.isEmpty()) {
            GL11.glLineWidth(3.0F);
            GL11.glColor4fv(RenderUtil.method17709(RenderUtil.applyAlpha(
                    this.parseSettingValueToIntBySettingName("ToGo Color"), 0.9F)));
            GL11.glBegin(GL11.GL_LINE_STRIP);
            for (BlockPos point : this.toGoRoute) {
                Vector3d adjusted = this.adjustForRendering(
                        new Vector3d(point.getX() + 0.5D, point.getY() + 0.08D, point.getZ() + 0.5D));
                GL11.glVertex3d(adjusted.x, adjusted.y, adjusted.z);
            }
            GL11.glEnd();
        }

        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glColor4d(1.0, 1.0, 1.0, 1.0);
    }
}