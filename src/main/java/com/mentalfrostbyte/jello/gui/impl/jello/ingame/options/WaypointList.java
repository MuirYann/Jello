package com.mentalfrostbyte.jello.gui.impl.jello.ingame.options;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.animations.FrameClock;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.ScrollableContentPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.MapPanel;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.util.math.vector.Vector3i;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

public class WaypointList extends ScrollableContentPanel {
    private List<Waypoint> field21209 = new ArrayList<Waypoint>();
    public Consumer<Waypoint2> selectionHandler;
    public Consumer<Waypoint> rightClickHandler;
    public final int field21210 = 70;
    public Animation field21211 = new Animation(300, 300);
    private long lastReorderAnimationFrame = Long.MIN_VALUE;
    public boolean field21212;
    public Waypoint field21213;

    public WaypointList(CustomGuiScreen var1, String var2, int var3, int var4, int var5, int var6) {
        super(var1, var2, var3, var4, var5, var6);
        this.field21211.changeDirection(Animation.Direction.BACKWARDS);
        this.field20883 = true;
        this.setListening(false);
        this.method13511();
    }

    public void method13511() {
        boolean var3 = false;
    }

    public void removeWaypoint(Waypoint waypoint) {
        if (waypoint == null) {
            return;
        }
        this.buttonList.method13237(waypoint);
        this.field21209.remove(waypoint);
    }

    public void updateWaypoint(Waypoint2 original, Waypoint2 updated) {
        if (original == null || updated == null) {
            return;
        }
        for (Waypoint waypoint : this.field21209) {
            if (waypoint.field21292.getX() == original.x && waypoint.field21292.getZ() == original.z) {
                waypoint.field21291 = updated.name;
                waypoint.field21293 = updated.color;
                waypoint.field21292 = new Vector3i(updated.x, waypoint.field21292.getY(), updated.z);
            }
        }
    }

    public void removeWaypointAt(int x, int z) {
        for (int i = this.field21209.size() - 1; i >= 0; i--) {
            Waypoint waypoint = this.field21209.get(i);
            if (waypoint.field21292.getX() == x && waypoint.field21292.getZ() == z) {
                this.removeWaypoint(waypoint);
            }
        }
    }

    public void addWaypoint(String var1, Vector3i var2, int var3) {        String var6 = "waypoint x" + var2.getX() + " z" + var2.getZ();
        if (this.buttonList.method13221(var6) == null) {
            Waypoint var7 = new Waypoint(
                    this, var6, this.xA, this.getChildren().get(0).getChildren().size() * this.field21210, this.widthA, this.field21210, var1, var2, var3
            );
            var7.field21288 = var7.getYA();
            this.field21209.add(var7);
            this.addToList(var7);
            var7.onClick((var2x, var3x) -> {
                MapPanel var6x = (MapPanel) this.getParent();
                var6x.field20614.method13077(var7.field21292.getX(), var7.field21292.getZ());
                if (this.selectionHandler != null) {
                    this.selectionHandler.accept(new Waypoint2(
                            var7.field21291,
                            var7.field21292.getX(),
                            var7.field21292.getZ(),
                            var7.field21293));
                }
            });
            var7.rightClickHandler = waypoint -> {
                if (this.rightClickHandler != null) {
                    this.rightClickHandler.accept(waypoint);
                }
            };
            var7.onPress(
                    var3x -> {
                        Client.getInstance()
                                .waypointsManager
                                .method29993(new Waypoint2(var7.field21291, var7.field21292.getX(), var7.field21292.getZ(), var7.field21293));
                        Client.getInstance().waypointsManager.method29991();
                        this.buttonList.method13237(var7);
                        this.field21209.remove(var3x);
                    }
            );
        }
    }

    @Override
    public void updatePanelDimensions(int mouseX, int mouseY) {
        super.updatePanelDimensions(mouseX, mouseY);
        this.field21209.sort(java.util.Comparator.comparingInt(waypoint ->
                waypoint.method13216() ? waypoint.getYA() : waypoint.field21288));
        if (this.field21213 != null && !this.field21213.method13216()) {
            if (this.field21212) this.field21213.method13608();
            this.saveWaypointOrder();
            this.field21213 = null;
        }

        Waypoint dragged = null;
        int rowY = 5;
        for (Waypoint waypoint : this.field21209) {
            if (waypoint.method13216()) dragged = waypoint;
            if (!waypoint.method13216() && waypoint.field21290.getDirection() == Animation.Direction.BACKWARDS) {
                waypoint.field21288 = rowY;
            } else {
                waypoint.field21288 = waypoint.getYA();
            }
            rowY += waypoint.getHeightA();
        }
        this.field21213 = dragged;
        this.field21211.changeDirection(dragged == null ? Animation.Direction.BACKWARDS : Animation.Direction.FORWARDS);
        this.field21212 = dragged != null && this.isOverTrash(mouseX, mouseY);
    }

    private boolean isOverTrash(int mouseX, int mouseY) {
        var local = this.screenToLocal(mouseX, mouseY);
        return WaypointTrashTarget.contains(this.widthA, this.heightA, this.field21211.calcPercent(), local.x(), local.y())
                && this.isWithinAncestorClips(mouseX, mouseY);
    }

    @Override
    public void onClick2(int mouseX, int mouseY, int mouseButton) {
        // Capture the release location before the draggable row clears its drag flag.
        if (this.field21213 != null) this.field21212 = this.isOverTrash(mouseX, mouseY);
        super.onClick2(mouseX, mouseY, mouseButton);
    }

    private void saveWaypointOrder() {
        var saved = Client.getInstance().waypointsManager.getWaypoints();
        saved.clear();
        for (Waypoint waypoint : this.field21209) {
            saved.add(new Waypoint2(waypoint.field21291, waypoint.field21292.getX(), waypoint.field21292.getZ(), waypoint.field21293));
        }
        Collections.reverse(saved);
        Client.getInstance().waypointsManager.method29991();
    }

    @Override
    public void draw(float partialTicks) {
        long frameIndex = FrameClock.frameIndex();
        float var4 = Math.min(1.0F, 0.21F * (float) (60.0 * FrameClock.deltaSecondsSince(this.lastReorderAnimationFrame)));
        this.lastReorderAnimationFrame = frameIndex;

        for (Waypoint var6 : this.field21209) {
            if (!var6.method13216()) {
                float var7 = (float) (var6.getYA() - var6.field21288) * var4;
                if (Math.round(var7) == 0 && var7 > 0.0F) {
                    var7 = 1.0F;
                } else if (Math.round(var7) == 0 && var7 < 0.0F) {
                    var7 = -1.0F;
                }

                var6.setYA(Math.round((float) var6.getYA() - var7));
            }
        }

        super.draw(partialTicks);
        float progress = this.field21211.calcPercent();
        var icon = WaypointTrashTarget.icon(WaypointTrashTarget.bounds(this.widthA, this.heightA, progress));
        RenderUtil.scissorScreenArea(this);
        try {
            RenderUtil.drawImage(
                    (float) (this.xA + icon.x()), (float) (this.yA + icon.y()),
                    (float) icon.width(), (float) icon.height(), Resources.trashcanPNG,
                    RenderUtil2.applyAlpha(!this.field21212 ? ClientColors.DEEP_TEAL.getColor() : ClientColors.PALE_YELLOW.getColor(), progress * 0.5F),
                    0, 0, WaypointTrashTarget.IMAGE_WIDTH, WaypointTrashTarget.IMAGE_HEIGHT, false);
        } finally {
            RenderUtil.restoreScissor();
        }
    }
}