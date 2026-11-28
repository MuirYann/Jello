package com.mentalfrostbyte.jello.module.impl.render.jello;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.Waypoint2;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.movement.ClickTP;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.world.PositionUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.play.server.SDestroyEntitiesPacket;
import net.minecraft.network.play.server.SSpawnMobPacket;
import net.minecraft.network.play.server.SSpawnObjectPacket;
import net.minecraft.network.play.server.SSpawnPlayerPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.gen.Heightmap;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.TrueTypeFont;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

public class Waypoints extends Module {
    public HashMap<UUID, Waypoint2> field23572 = new HashMap<>();
    private final List<ScreenMarker> screenMarkers = new ArrayList<>();

    public Waypoints() {
        super(ModuleCategory.RENDER, "Waypoints", "Renders waypoints you added in Jello maps");
        this.registerSetting(new BooleanSetting("Unspawn Positions", "Adds a waypoint when a player unspawns", false));
        this.registerSetting(new BooleanSetting("Screen Markers", "Draw a 2D point marker at the projected waypoint", true));
        this.registerSetting(new BooleanSetting("MiniMap Markers", "Draw waypoints on the MiniMap", true));
        this.registerSetting(new BooleanSetting("Compass Markers", "Draw colored names on the Compass", true));
        this.setAvailableOnClassic(false);
    }

    private static Waypoints active() {
        Module module = Client.getInstance().moduleManager.getModuleByClass(Waypoints.class);
        return module instanceof Waypoints && module.isEnabled() ? (Waypoints) module : null;
    }

    public static List<Waypoint2> getMiniMapWaypoints() {
        Waypoints module = active();
        if (module == null || !module.getBooleanValueFromSettingName("MiniMap Markers")) {
            return new ArrayList<>();
        }
        return module.method16276(Client.getInstance().waypointsManager.getWaypoints());
    }

    public static List<Waypoint2> getCompassWaypoints() {
        Waypoints module = active();
        if (module == null || !module.getBooleanValueFromSettingName("Compass Markers")) {
            return new ArrayList<>();
        }
        return module.method16276(Client.getInstance().waypointsManager.getWaypoints());
    }

    @EventTarget
    public void method16274(EventLoadWorld var1) {
        this.field23572.clear();
    }

    @EventTarget
    public void method16275(EventReceivePacket var1) {
        if (mc.world != null) {
            if (!(var1.packet instanceof SDestroyEntitiesPacket sDestroyEntitiesPacket)) {
                if (!(var1.packet instanceof SSpawnObjectPacket var11)) {
                    if (!(var1.packet instanceof SSpawnMobPacket var10)) {
                        if (var1.packet instanceof SSpawnPlayerPacket var4) {
                            this.field23572.remove(var4.getUniqueId());
                        }
                    } else {
                        this.field23572.remove(var10.getUniqueId());
                    }
                } else {
                    this.field23572.remove(var11.getUniqueId());
                }
            } else {

				for (int var8 : sDestroyEntitiesPacket.getEntityIDs()) {
                    Entity var9 = mc.world.getEntityByID(var8);
                    if (var9 != null && var9 instanceof PlayerEntity) {
                        this.field23572.remove(var9.getUniqueID());

                        this.field23572
                                .put(
                                        var9.getUniqueID(),
                                        new Waypoint2(
                                                var9.getName().getUnformattedComponentText() + " Unspawn",
                                                (int) var9.getPosX(),
                                                (int) var9.getPosY(),
                                                (int) var9.getPosZ(),
                                                ClientColors.DARK_OLIVE.getColor()));
                    }
                }
            }
        }
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        this.field23572.clear();
    }

    public List<Waypoint2> method16276(List<Waypoint2> var1) {
        List<Waypoint2> var4 = new ArrayList<>(var1);
        if (this.getBooleanValueFromSettingName("Unspawn Positions")) {
            var4.addAll(this.field23572.values());
        }

        var4.sort(
                (var0, var1x) -> !(mc.player.getDistanceSq(var0.x, var0.field35893,
                        var0.z) < mc.player.getDistanceSq(var1x.x,
                        var1x.field35893, var1x.z))
                        ? -1
                        : 1);
        return var4;
    }

    @EventTarget
    public void method16277(EventRender3D var1) {
        this.screenMarkers.clear();
        if (this.isEnabled() && mc.player != null && mc.world != null) {
            for (Waypoint2 var5 : this.method16276(Client.getInstance().waypointsManager.getWaypoints())) {
                BlockPos var6 = new BlockPos(
                        var5.x - (var5.x <= 0 ? 1 : 0), var5.field35893,
                        var5.z - (var5.z <= 0 ? 1 : 0));
                double var7 = Math.sqrt(PositionUtil.calculateDistanceSquared(var6));
                if (!(var7 > 300.0)) {
                    if (mc.world.getChunk(var6) != null && var5.config) {
                        int var9 = var6.getX() % 16;
                        int var10 = var6.getZ() % 16;
                        if (var10 < 0) {
                            var10 += 16;
                        }

                        if (var9 < 0) {
                            var9 += 16;
                        }

                        int var11 = mc.world.getChunk(var6).getHeightmap(Heightmap.Type.WORLD_SURFACE).getHeight(var9,
                                var10);
                        if (var11 == 0) {
                            var11 = 64;
                        }

                        if ((float) var11 != var5.field35893) {
                            var5.field35893 = var5.field35893 + ((float) var11 - var5.field35893) * 0.1F;
                        }
                    }

                    float var13 = (float) ((double) var5.field35893
                            - Minecraft.getInstance().gameRenderer.getActiveRenderInfo().getPos().getY());
                    float var14 = (float) ((double) var5.x
                            - Minecraft.getInstance().gameRenderer.getActiveRenderInfo().getPos().getX());
                    float var15 = (float) ((double) var5.z
                            - Minecraft.getInstance().gameRenderer.getActiveRenderInfo().getPos().getZ());
                    if (var5.x < 0) {
                        var14--;
                    }

                    if (var5.z < 0) {
                        var15--;
                    }

                    float var12 = 1.0F;
                    var12 = (float) Math.max(1.0, Math.sqrt(PositionUtil.calculateDistanceSquared(var6) / 30.0));
                    this.method16283(var14, var13, var15, var5.name, var5.color, var12);
                    this.projectScreenMarker(var5);
                }
            }

            RenderSystem.glMultiTexCoord2f(33986, 240.0F, 240.0F);
        }
    }

    private void projectScreenMarker(Waypoint2 waypoint) {
        if (!this.getBooleanValueFromSettingName("Screen Markers")) {
            return;
        }

        double[] screen = RenderUtil.worldToScreen(
                (double) waypoint.x + 0.5D - mc.gameRenderer.getActiveRenderInfo().getPos().getX(),
                (double) waypoint.field35893 + 1.2D - mc.gameRenderer.getActiveRenderInfo().getPos().getY(),
                (double) waypoint.z + 0.5D - mc.gameRenderer.getActiveRenderInfo().getPos().getZ()
        );
        if (screen == null || screen[2] < 0.0D || screen[2] > 1.0D) {
            return;
        }

        int width = mc.getMainWindow().getWidth();
        int height = mc.getMainWindow().getHeight();
        if (screen[0] < -12.0D || screen[0] > (double) (width + 12)
                || screen[1] < -12.0D || screen[1] > (double) (height + 12)) {
            return;
        }

        ScreenMarker marker = new ScreenMarker();
        marker.x = (int) screen[0];
        marker.y = (int) screen[1];
        marker.name = waypoint.name;
        marker.color = 0xFF000000 | (waypoint.color & 0xFFFFFF);
        marker.distance = Math.sqrt(
                (waypoint.x - mc.player.getPosX()) * (waypoint.x - mc.player.getPosX())
                        + (waypoint.z - mc.player.getPosZ()) * (waypoint.z - mc.player.getPosZ())
        );
        this.screenMarkers.add(marker);
    }

    @EventTarget
    public void onRender2D(EventRender2DOffset event) {
        if (!this.isEnabled() || !this.getBooleanValueFromSettingName("Screen Markers")
                || mc.player == null || Minecraft.getInstance().gameSettings.hideGUI) {
            return;
        }

        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        boolean textureEnabled = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        for (ScreenMarker marker : this.screenMarkers) {
            int color = RenderUtil2.applyAlpha(marker.color, 0.92F);
            int glow = RenderUtil2.applyAlpha(marker.color, 0.30F);
            RenderUtil.drawRect2((float) marker.x - 1.0F, (float) marker.y + 4.0F, 2.0F, 7.0F, glow);
            RenderUtil.drawRect2((float) marker.x - 6.0F, (float) marker.y - 6.0F, 12.0F, 12.0F, glow);
            RenderUtil.drawRect2((float) marker.x - 4.0F, (float) marker.y - 4.0F, 8.0F, 8.0F, color);
            RenderUtil.drawRect2((float) marker.x - 1.5F, (float) marker.y - 1.5F, 3.0F, 3.0F, 0xFFFFFFFF);
        }

                                                                                             
                                                                                            
                                                                            
        this.drawScreenLabels();

        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
        if (textureEnabled) {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
        } else {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
        }
    }

    private void drawScreenLabels() {
        if (this.screenMarkers.isEmpty()) {
            return;
        }

        TrueTypeFont font = ResourceRegistry.JelloLightFont20;
        int screenW = mc.getMainWindow().getWidth();
        int screenH = mc.getMainWindow().getHeight();
        List<ScreenMarker> sorted = new ArrayList<>(this.screenMarkers);
        sorted.sort((a, b) -> Double.compare(a.distance, b.distance));
        List<int[]> occupied = new ArrayList<>();

        for (ScreenMarker marker : sorted) {
            if (marker.name == null || marker.name.isEmpty()) {
                continue;
            }

            String name = marker.name;
            int maxTextWidth = Math.min(190, screenW - 16);
            while (font.getWidth(name) > maxTextWidth - 16 && name.length() > 1) {
                name = name.substring(0, name.length() - 1);
            }
            if (name.length() < marker.name.length()) {
                name = name.substring(0, Math.max(0, name.length() - 1)) + "…";
            }

            int[] size = NameTags.waypointLabelSize(name);
            int labelW = size[0];
            int labelH = size[1];
            int x = Math.max(2, Math.min(screenW - labelW - 2, marker.x - labelW / 2));
            int y = this.findLabelY(x, labelW, labelH, marker, occupied, screenH);

            NameTags.drawWaypointLabel(name, x, y, marker.color);
            occupied.add(new int[]{x, y, x + labelW, y + labelH});
        }
    }

    private int findLabelY(int x, int width, int height, ScreenMarker marker,
                           List<int[]> occupied, int screenH) {
        int step = height + 3;
        int above = marker.y - height - 10;
        for (int i = 0; i < 12; i++) {
            int y = above - i * step;
            if (y < 2) {
                break;
            }
            if (this.labelFits(x, y, width, height, occupied)) {
                return y;
            }
        }

        int below = marker.y + 10;
        for (int i = 0; i < 12; i++) {
            int y = below + i * step;
            if (y + height > screenH - 2) {
                break;
            }
            if (this.labelFits(x, y, width, height, occupied)) {
                return y;
            }
        }

        return Math.max(2, Math.min(screenH - height - 2, above));
    }

    private boolean labelFits(int x, int y, int width, int height, List<int[]> occupied) {
        for (int[] box : occupied) {
            if (x < box[2] && x + width > box[0] && y < box[3] && y + height > box[1]) {
                return false;
            }
        }

        for (ScreenMarker other : this.screenMarkers) {
                                                                                        
            if (x < other.x + 8 && x + width > other.x - 8
                    && y < other.y + 8 && y + height > other.y - 8) {
                return false;
            }
        }
        return true;
    }

    private void drawSmallString(TrueTypeFont font, String text, float x, float y, int color, float scale) {
        GL11.glPushMatrix();
        GL11.glTranslatef(x, y, 0.0F);
        GL11.glScalef(scale, scale, 1.0F);
        RenderUtil.drawString(font, 0.0F, 0.0F, text, color);
        GL11.glPopMatrix();
    }

    private static class ScreenMarker {
        String name;
        int x;
        int y;
        int color;
        double distance;
    }

    private void method16278(int var1) {
        for (int var4 = 0; var4 <= 270; var4 += 90) {
            GL11.glPushMatrix();
            GL11.glRotatef(var4, 0.0F, 1.0F, 0.0F);
            GL11.glRotatef(180.0F, 1.0F, 0.0F, 0.0F);
            this.method16279(
                    RenderUtil.method17690(ClientColors.DEEP_TEAL.getColor(), var1, 0.04F * (float) var4 / 90.0F));
            GL11.glPopMatrix();
        }

        for (int var5 = 0; var5 <= 270; var5 += 90) {
            GL11.glPushMatrix();
            GL11.glRotatef(var5, 0.0F, 1.0F, 0.0F);
            this.method16279(
                    RenderUtil.method17690(ClientColors.DEEP_TEAL.getColor(), var1, 0.04F * (float) var5 / 90.0F));
            GL11.glPopMatrix();
        }
    }

    private void method16279(int var1) {
        GL11.glColor4fv(RenderUtil.method17709(var1));
		ClickTP.rotationThingy();
	}

    private void method16280(float var1, float var2, float var3, float var4) {
        GL11.glColor4f(var1 / 255.0F, var2 / 255.0F, var3 / 255.0F, var4);
        GL11.glTranslatef(0.0F, 0.0F, 0.3F);
        GL11.glNormal3f(0.0F, 0.0F, 1.0F);
        GL11.glRotated(-37.0, 1.0, 0.0, 0.0);
        GL11.glBegin(6);
        GL11.glVertex2f(0.0F, 0.0F);
        GL11.glVertex2f(0.0F, 0.5F);
        GL11.glVertex2f(0.5F, 0.5F);
        GL11.glVertex2f(0.5F, 0.0F);
        GL11.glEnd();
    }

    private void method16281(float var1) {
        GL11.glBegin(2);

        for (int var4 = 0; var4 < 360; var4++) {
            double var5 = (double) var4 * Math.PI / 180.0;
            GL11.glVertex2d(Math.cos(var5) * (double) var1, Math.sin(var5) * (double) var1);
        }

        GL11.glEnd();
    }

    private void method16282(float var1) {
        GL11.glBegin(6);

        for (int var4 = 0; var4 < 360; var4++) {
            double var5 = (double) var4 * Math.PI / 180.0;
            GL11.glVertex2d(Math.cos(var5) * (double) var1, Math.sin(var5) * (double) var1);
        }

        GL11.glEnd();
    }

    public void method16283(float var1, float var2, float var3, String var4, int var5, float var6) {
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_LINE_BIT | GL11.GL_TEXTURE_BIT);
        GL11.glBlendFunc(770, 771);
        GL11.glEnable(3042);
        GL11.glEnable(2848);
        GL11.glDisable(3553);
        GL11.glDisable(2929);
        GL11.glDisable(2896);
        GL11.glDepthMask(false);
        GL11.glPushMatrix();
        GL11.glAlphaFunc(519, 0.0F);
        GL11.glColor4f(0.0F, 0.0F, 0.0F, 0.114F);
        GL11.glTranslated((double) var1 + 0.5, var2, (double) var3 + 0.5);
        GL11.glRotatef(90.0F, -1.0F, 0.0F, 0.0F);
        this.method16282(0.5F);
        GL11.glPopMatrix();
        GL11.glPushMatrix();
        GL11.glColor4fv(RenderUtil.method17709(var5));
        GL11.glTranslated((double) var1 + 0.5, var2 + 0.7F, (double) var3 + 0.5);
        GL11.glRotatef((float) (mc.player.ticksExisted % 90 * 4), 0.0F, -1.0F, 0.0F);
        GL11.glLineWidth(1.4F + 1.0F / var6 * 1.4F);
        this.method16281(0.6F);
        GL11.glPopMatrix();
        GL11.glPushMatrix();
        GL11.glTranslated((double) var1 + 0.5, var2 + 0.7F, (double) var3 + 0.5);
        GL11.glRotatef((float) (mc.player.ticksExisted % 90 * 4), 0.0F, 1.0F, 0.0F);
        this.method16278(var5);
        GL11.glPopMatrix();
        GL11.glPopAttrib();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
    }
}

