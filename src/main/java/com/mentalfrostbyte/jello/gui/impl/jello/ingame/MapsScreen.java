package com.mentalfrostbyte.jello.gui.impl.jello.ingame;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.Waypoint2;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.util.client.render.ui.UiScreenLayout;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.MapPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.WaypointPropertiesPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.Waypoint;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.others.Class774;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.WaypointPanel;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.gui.jello.ToGo;
import com.mentalfrostbyte.jello.module.impl.player.AutoWalk;
import com.mentalfrostbyte.jello.module.impl.render.Breadcrumbs;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoPath;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoPathfinder;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import net.minecraft.util.math.BlockPos;
import org.newdawn.slick.opengl.Texture;
import net.minecraft.client.Minecraft;

import java.util.Date;

public class MapsScreen extends Screen {
   private static final Minecraft field21033 = Minecraft.getInstance();
   private Texture field21034;
   public Date field21035;
   private final Animation openingAnimation = new Animation(200, 0);
   public MapPanel field21036;
   public boolean field21037 = false;
   public boolean field21038;
   public int field21039;
   public boolean field21040;
   public WaypointPanel field21041;
   private WaypointPropertiesPanel field21044;
   private boolean field21042;
   private boolean field21043;

   public MapsScreen() {
      super("KeybindManager");
      this.field21035 = new Date();
      UiScreenLayout.Window window = UiScreenLayout.jelloWindow(this.widthA, this.heightA);
      int panelWidth = Math.max(300, window.width());
      int panelHeight = Math.max(200, window.height());
      this.addToList(this.field21036 = new MapPanel(this, "mapView", (this.widthA - panelWidth) / 2,
              (this.heightA - panelHeight) / 2, panelWidth, panelHeight));
      this.field21036.field20614.method13080((var2, mouseX, mouseY, position) -> {
         UiTransform.Point local = this.getChildrenScreenTransform().inverse(mouseX, mouseY);
         if (Double.isFinite(local.x()) && Double.isFinite(local.y())) {
            new Class774(this, this, (int) Math.round(local.x()), (int) Math.round(local.y()), position).run();
         }
      });
      this.field21036.field20614.method13082(var1 -> this.method13390());
      this.field21036.waypointList.selectionHandler = waypoint -> {
         this.field21036.field20614.method13077(waypoint.x, waypoint.z);
         this.field21036.field20614.method13084(waypoint);
      };
      this.field21036.waypointList.rightClickHandler = this::openWaypointProperties;
   }

   private void method13389(WaypointPanel var1) {
      var1.method13131((var1x, var2, var3, var4) -> {
         this.field21036.waypointList.addWaypoint(var2, var3, var4);
         Client.getInstance().waypointsManager.method29990(new Waypoint2(var2, var3.getX(), var3.getZ(), var4));
         this.method13390();
      });
   }

   private void method13390() {
      MapsScreen var3 = this;

      for (CustomGuiScreen var5 : this.getChildren()) {
         if (var5 instanceof WaypointPanel var6) {
			 this.runThisOnDimensionUpdate(new com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.others.Waypoint(this, var3, var5));
         }
      }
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
      waypoint.field21291 = updated.name;
      waypoint.field21293 = updated.color;
      waypoint.field21292 = new net.minecraft.util.math.vector.Vector3i(
              updated.x, waypoint.field21292.getY(), updated.z);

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
      this.field21036.field20614.method13077(updated.x, updated.z);
      this.field21036.field20614.method13084(updated);
   }

   private void deleteWaypoint(Waypoint waypoint, Waypoint2 original) {
      Client.getInstance().waypointsManager.getWaypoints().removeIf(
              candidate -> candidate.x == original.x && candidate.z == original.z);
      Client.getInstance().waypointsManager.method29991();
      this.field21036.waypointList.removeWaypoint(waypoint);
      if (this.field21044 != null) {
         this.removeChildren(this.field21044);
         this.field21044 = null;
      }
   }

   private void quickTravel(int x, int z) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || mc.world == null) {
         return;
      }

      int y = (int) Math.floor(mc.player.getPosY());
      Module module = Client.getInstance().moduleManager.getModuleByClass(ToGo.class);
      boolean elytra = module instanceof ToGo
              && ((ToGo) module).getTravelMode() == AutoWalk.Mode.ELYTRA;
      ToGoPath path = ToGoPathfinder.plan(mc.player.getPosition(), new BlockPos(x, y, z), elytra);
      if (path.isEmpty()) {
         path = ToGoPathfinder.plan(mc.player.getPosition(), new BlockPos(x, 64, z), elytra);
      }
      if (path.isEmpty()) {
         return;
      }

      if (module instanceof ToGo) {
         AutoWalk.setAutoMine(((ToGo) module).isAutoMineEnabled());
         AutoWalk.setCancelKey(((ToGo) module).getCancelKeyCode());
         AutoWalk.setElytraMode(((ToGo) module).isLegitElytra(), ((ToGo) module).isElytraSilent());
      }
      AutoWalk.startRoute(path, elytra ? AutoWalk.Mode.ELYTRA : AutoWalk.Mode.WALK);
      Module breadcrumbs = Client.getInstance().moduleManager.getModuleByClass(Breadcrumbs.class);
      if (breadcrumbs instanceof Breadcrumbs) {
         ((Breadcrumbs) breadcrumbs).setToGoRoute(path);
         breadcrumbs.setEnabled(true);
      }
      mc.displayGuiScreen(null);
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

   @Override
   protected UiTransform getContentTransform() {
      return UiScreenLayout.openingTransform(this.widthA, this.heightA, this.openingAnimation.calcPercent());
   }

   @Override
   public void draw(float partialTicks) {
      partialTicks = this.openingAnimation.calcPercent();
      float var5 = 0.25F * partialTicks;
      RenderUtil.drawRoundedRect(
         (float)this.xA,
         (float)this.yA,
         (float)(this.xA + this.widthA),
         (float)(this.yA + this.heightA),
              RenderUtil2.applyAlpha(0xFF010101, var5)
      );
      super.draw(partialTicks);
   }


   public static void method13394(MapsScreen var0, WaypointPanel var1) {
      var0.method13389(var1);
   }
}
