package com.mentalfrostbyte.jello.gui.impl.jello.ingame;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.elements.impl.Keyboard;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.util.client.render.ui.UiScreenLayout;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.buttons.keybind.*;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.ModsPanel;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import org.newdawn.slick.opengl.Texture;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.Date;
import java.util.Map.Entry;

public class KeyboardScreen extends Screen {
   private static final Minecraft mc = Minecraft.getInstance();
   private Texture texture;
   public Date date;
   private final Animation openingAnimation = new Animation(200, 0);
   public PopOver popOver;
   public Keyboard keyboard;
   public boolean field20958 = false;
   public boolean field20959;
   public ModsPanel modsPanel;
   public int keyCode;
   public boolean field20962;
   private boolean field20963;
   private boolean field20964;

   public KeyboardScreen() {
      super("KeybindManager");
      this.date = new Date();
      this.addToList(this.keyboard = new Keyboard(this, "keyboard", 0, 0));
      UiScreenLayout.Fit fit = UiScreenLayout.fit(this.widthA, this.heightA,
         Keyboard.WIDTH, Keyboard.HEIGHT, 20, 80, 20, 25, 20);
      this.keyboard.setXA(fit.x());
      this.keyboard.setYA(fit.y());
      this.keyboard.method13279(fit.scale(), fit.scale());
      CustomGuiScreen title = new CustomGuiScreen(this.keyboard, "title", 0, -70, Keyboard.WIDTH, 50) {
         @Override
         public void draw(float opacity) {
            RenderUtil.drawString(ResourceRegistry.JelloMediumFont40, this.xA, this.yA,
               "Keybind Manager", ClientColors.LIGHT_GREYISH_BLUE.getColor());
         }
      };
      title.setListening(false);
      this.keyboard.addToList(title);
      this.keyboard
         .onPress(
            var2 -> {
               boolean var5 = false;

               for (CustomGuiScreen var7 : this.getChildren()) {
				   if (var7 instanceof PopOver) {
					   var5 = true;
					   break;
				   }
               }

               if (this.keyboard.keyCode == this.keyCode && var5) {
                  this.method13333();
               } else {
                  int[] var8 = this.keyboard.method13105(this.keyboard.keyCode);
                  UiTransform keyboardTransform = this.keyboard.getScreenTransform();
                  UiTransform.Point anchor = this.getChildrenScreenTransform().inverse(
                     keyboardTransform.x(var8[0], var8[1]), keyboardTransform.y(var8[0], var8[1])
                  );
                  if (!Double.isFinite(anchor.x()) || !Double.isFinite(anchor.y())) return;
                  String var9 = RenderUtil.getKeyName(this.keyboard.keyCode);
                  this.popOver = new PopOver(
                     this, "popover", (int) Math.round(anchor.x()), (int) Math.round(anchor.y()), this.keyboard.keyCode, var9
                  );
                  this.popOver.onPress(var1x -> this.method13329(this.keyboard));
                  this.popOver.method13713(var1x -> {
                     var1x.setReAddChildren(false);
                     this.method13331();
                  });
                  this.keyCode = this.keyboard.keyCode;
               }
            }
         );
   }

   public static ArrayList<Class6984> method13328() {
      ArrayList var2 = new ArrayList();

      for (Module var4 : Client.getInstance().moduleManager.getModuleMap().values()) {
         if (!var4.isHiddenFromClickGui()) {
            var2.add(new Class6984(var4));
         }
      }

      for (Entry var6 : GuiManager.screenToScreenName.entrySet()) {
         var2.add(new Class6984((Class<? extends net.minecraft.client.gui.screen.Screen>)var6.getKey()));
      }

      return var2;
   }

   private void method13329(Keyboard var1) {
      this.runThisOnDimensionUpdate(new Class635(this, var1));
   }

   private void method13330() {
      this.runThisOnDimensionUpdate(new Class544(this, this));
   }

   private void method13331() {
      this.runThisOnDimensionUpdate(new Class1533(this, this));
   }

   private void method13332() {
      this.runThisOnDimensionUpdate(new Class543(this, this));
   }

   private void method13333() {
      this.runThisOnDimensionUpdate(new Class1376(this, this));
   }

   @Override
   public void updatePanelDimensions(int newHeight, int newWidth) {
      if (this.method13212()) {
         this.keyboard.method13242();
         this.clearChildren();
         this.keyCode = 0;
         this.popOver = null;
      }

      if (this.popOver != null) {
         this.keyboard.method13242();
         this.clearChildren();
         this.addToList(this.popOver);
         this.popOver = null;
      }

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
         mc.displayGuiScreen(null);
      }
   }

   @Override
   protected boolean usesGuiBlur() {
      return true;
   }

   @Override
   public void onShown() {
      this.date = new Date();
      this.openingAnimation.changeDirection(Animation.Direction.FORWARDS);
      this.openingAnimation.updateStartTime(0.0F);
      super.onShown();
   }

   @Override
   protected UiTransform getContentTransform() {
      return UiScreenLayout.openingTransform(this.widthA, this.heightA, this.openingAnimation.calcPercent());
   }

   /** Dismissing an overlay must keep the keyboard and its fitted title mounted. */
   @Override
   public void clearChildren() {
      for (CustomGuiScreen child : new ArrayList<>(this.getChildren())) {
         if (child != this.keyboard) this.method13234(child);
      }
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
              RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), var5)
      );
      super.draw(partialTicks);
   }


   public static int method13337(KeyboardScreen var0) {
      return var0.widthA;
   }


   public static int method13338(KeyboardScreen var0) {
      return var0.heightA;
   }


   public static void method13339(KeyboardScreen var0) {
      var0.method13332();
   }
}
