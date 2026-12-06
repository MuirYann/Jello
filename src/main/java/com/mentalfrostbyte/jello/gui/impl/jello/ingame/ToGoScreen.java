package com.mentalfrostbyte.jello.gui.impl.jello.ingame;

import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.Waypoint2;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.MapPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.ToGoPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.WaypointPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.WaypointPropertiesPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.Waypoint;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.util.client.render.ui.UiScreenLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.vector.Vector3i;
import org.newdawn.slick.opengl.Texture;

import java.util.Date;

public class ToGoScreen extends Screen {
    private static final Minecraft field21033 = Minecraft.getInstance();
    private Texture field21034;
    public Date field21035;
    private final Animation openingAnimation = new Animation(200, 0);
    public MapPanel field21036;
    public ToGoPanel toGoPanel;
    public boolean field21037 = false;
    public boolean field21038;
    public int field21039;
    public boolean field21040;
    public WaypointPanel field21041;
    private WaypointPropertiesPanel field21044;
    private boolean field21042;
    private boolean field21043;

    public ToGoScreen() {
        super("ToGo");
        this.field21035 = new Date();
        int width = Math.max(520, Math.min(1320, GuiManager.getScreenWidth() - 40));
        int height = Math.max(460, Math.min(700, GuiManager.getScreenHeight() - 60));
        int sidebarWidth = 300;
        int gap = 12;
        int mapWidth = width - sidebarWidth - gap;
        int panelX = (this.widthA - width) / 2;
        int panelY = (this.heightA - height) / 2;

        this.addToList(this.field21036 = new MapPanel(this, "mapView", panelX, panelY, mapWidth, height, "ToGo"));
        this.field21036.field20614.method13080((frame, mouseX, mouseY, position) ->
                this.openAddWaypoint(mouseX, mouseY, position));
        this.field21036.field20614.method13082(var1 -> this.method13390());

        this.addToList(this.toGoPanel = new ToGoPanel(
                this,
                "toGoPanel",
                panelX + mapWidth + gap,
                panelY,
                sidebarWidth,
                height,
                this.field21036
        ));
        this.field21036.waypointList.selectionHandler = this.toGoPanel::setWaypoint;
        this.field21036.waypointList.rightClickHandler = this::openWaypointProperties;
        this.toGoPanel.setWaypointEditHandler(this::openWaypointProperties);
    }

    private void openAddWaypoint(int mouseX, int mouseY, Vector3i position) {
        if (this.field21041 != null) {
            this.removeChildren(this.field21041);
            this.field21041 = null;
        }

        this.addToList(this.field21041 = new WaypointPanel(
                this, "popover", mouseX, mouseY, position));
        this.method13389(this.field21041);
    }

    private void method13389(WaypointPanel var1) {
        var1.method13131((var1x, var2, var3, var4) -> {
            this.field21036.waypointList.addWaypoint(var2, var3, var4);
            Client.getInstance().waypointsManager.method29990(
                    new Waypoint2(var2, var3.getX(), var3.getY(), var3.getZ(), var4));
            this.method13390();
        });
    }

    private void method13390() {
        for (CustomGuiScreen child : this.getChildren()) {
            if (child instanceof WaypointPanel) {
                this.runThisOnDimensionUpdate(new Runnable() {
                    @Override
                    public void run() {
                        ToGoScreen.this.removeChildren(child);
                        ToGoScreen.this.field21041 = null;
                    }
                });
            }
        }
    }

    private void openWaypointProperties(Waypoint2 original) {
        if (this.field21044 != null) {
            this.removeChildren(this.field21044);
        }

        int centerX = this.widthA / 2;
        int centerY = Math.max(250, this.heightA / 2 - 110);
        this.field21044 = new WaypointPropertiesPanel(
                this, "waypointProperties", centerX, centerY, original,
                updated -> this.applyWaypointProperties(null, original, updated),
                () -> this.deleteWaypoint(null, original),
                () -> {
                    if (this.field21044 != null) {
                        this.removeChildren(this.field21044);
                        this.field21044 = null;
                    }
                });
        this.addToList(this.field21044);
    }

    private void openWaypointProperties(Waypoint waypoint) {
        if (this.field21044 != null) {
            this.removeChildren(this.field21044);
        }

        int centerX = this.widthA / 2;
        int centerY = Math.max(250, this.heightA / 2 - 110);
        Waypoint2 original = new Waypoint2(
                waypoint.field21291,
                waypoint.field21292.getX(),
                waypoint.field21292.getZ(),
                waypoint.field21293);
        original.field35893 = waypoint.field21292.getY();

        this.field21044 = new WaypointPropertiesPanel(
                this, "waypointProperties", centerX, centerY, original,
                updated -> this.applyWaypointProperties(waypoint, original, updated),
                () -> this.deleteWaypoint(waypoint, original),
                () -> {
                    if (this.field21044 != null) {
                        this.removeChildren(this.field21044);
                        this.field21044 = null;
                    }
                });
        this.addToList(this.field21044);
    }

    private void applyWaypointProperties(Waypoint waypoint, Waypoint2 original, Waypoint2 updated) {
        if (waypoint != null) {
            waypoint.field21291 = updated.name;
            waypoint.field21293 = updated.color;
            waypoint.field21292 = new net.minecraft.util.math.vector.Vector3i(
                    updated.x, Math.round(updated.field35893), updated.z);
        }

        for (Waypoint2 candidate : Client.getInstance().waypointsManager.getWaypoints()) {
            if (candidate.x == original.x && candidate.z == original.z) {
                candidate.name = updated.name;
                candidate.x = updated.x;
                candidate.z = updated.z;
                candidate.color = updated.color;
                candidate.field35893 = updated.field35893;
                break;
            }
        }
        Client.getInstance().waypointsManager.method29991();
        this.field21036.waypointList.updateWaypoint(original, updated);
        this.field21036.field20614.method13077(updated.x, updated.z);
        this.field21036.field20614.method13084(updated);
        this.toGoPanel.setWaypoint(updated);
    }

    private void deleteWaypoint(Waypoint waypoint, Waypoint2 original) {
        Client.getInstance().waypointsManager.getWaypoints().removeIf(
                candidate -> candidate.x == original.x && candidate.z == original.z);
        Client.getInstance().waypointsManager.method29991();
        if (waypoint != null) {
            this.field21036.waypointList.removeWaypoint(waypoint);
        } else {
            this.field21036.waypointList.removeWaypointAt(original.x, original.z);
        }
        if (this.field21044 != null) {
            this.removeChildren(this.field21044);
            this.field21044 = null;
        }
    }

    @Override
    public void updatePanelDimensions(int newHeight, int newWidth) {
        super.updatePanelDimensions(newHeight, newWidth);
        this.setListening(false);
    }

    @Override
    public int getFPS() {
        return 60;
    }

    @Override
    public void keyPressed(int keyCode) {
        super.keyPressed(keyCode);
        if (keyCode == 256) {
            field21033.displayGuiScreen(null);
        }
    }

    @Override
    protected boolean usesGuiBlur() {
        return true;
    }

    @Override
    public void onShown() {
        this.field21035 = new Date();
        this.openingAnimation.changeDirection(Animation.Direction.FORWARDS);
        this.openingAnimation.updateStartTime(0.0F);
        super.onShown();
    }

    protected float openingProgress() {
        return this.openingAnimation.calcPercent();
    }

    @Override
    protected UiTransform getContentTransform() {
        return UiScreenLayout.openingTransform(this.widthA, this.heightA, this.openingProgress());
    }

    @Override
    public void draw(float partialTicks) {
        partialTicks = this.openingProgress();
        RenderUtil.drawRoundedRect(
                (float) this.xA,
                (float) this.yA,
                (float) (this.xA + this.widthA),
                (float) (this.yA + this.heightA),
                RenderUtil2.applyAlpha(0xFF010101, 0.25F * partialTicks)
        );
        // The opening zoom belongs to the content; the dim layer stays full screen.
        super.draw(partialTicks);
    }

    public static void method13394(ToGoScreen screen, WaypointPanel panel) {
        screen.method13389(panel);
    }
}
