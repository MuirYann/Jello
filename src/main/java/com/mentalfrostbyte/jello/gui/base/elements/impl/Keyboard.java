package com.mentalfrostbyte.jello.gui.base.elements.impl;

import com.mentalfrostbyte.jello.gui.base.elements.Element;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.buttons.keybind.Keys;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;

public class Keyboard extends Element {
   public static final int WIDTH = 1060;
   public static final int HEIGHT = 467;
   private static final int MOUSE_SECTION_TOP = 372;
   public int keyCode;

   public Keyboard(CustomGuiScreen var1, String var2, int var3, int var4) {
      super(var1, var2, var3, var4, WIDTH, HEIGHT, false);

      for (Keys key : Keys.values()) {
         Child var11;
         this.addToList(
            var11 = new Child(
               this,
               "KEY_" + key.row + this.getChildren().size(),
               key.getX(),
               key.method9026(),
               key.getY(),
               key.method9029(),
               key.name,
               key.row
            )
         );
         var11.onClick((var2x, var3x) -> {
            this.keyCode = var11.field20690;
            this.callUIHandlers();
         });
      }

      this.addMouseKey("M3", 0, MOUSE_SECTION_TOP + 26, 120, 50, -102);
      this.addMouseKey("M4", 130, MOUSE_SECTION_TOP + 26, 120, 50, -103);
      this.addMouseKey("M5", 260, MOUSE_SECTION_TOP + 26, 120, 50, -104);

      this.setListening(false);
   }

   private void addMouseKey(String label, int x, int y, int width, int height, int code) {
      Child child;
      this.addToList(child = new Child(this, "KEY_MOUSE_" + label, x, y, width, height, label, code));
      child.onClick((var2x, var3x) -> {
         this.keyCode = code;
         this.callUIHandlers();
      });
   }

   @Override
   public boolean onClick(int mouseX, int mouseY, int mouseButton) {
      if (mouseButton <= 1) {
         return super.onClick(mouseX, mouseY, mouseButton);
      } else {
         this.keyCode = com.mentalfrostbyte.jello.util.system.other.BindCapture.mouseCode(mouseButton);
         this.callUIHandlers();
         return false;
      }
   }

   @Override
   public void keyPressed(int keyCode) {
      for (Keys var7 : Keys.values()) {
         if (var7.row == keyCode) {
            super.keyPressed(keyCode);
            return;
         }
      }

      this.keyCode = keyCode;
      this.callUIHandlers();
      super.keyPressed(keyCode);
   }

   public void method13104() {
      for (CustomGuiScreen var4 : this.getChildren()) {
         if (var4 instanceof Child var5) {
			 var5.method13102();
         }
      }
   }

   public int[] method13105(int keycode) {
      for (Keys var7 : Keys.values()) {
         if (var7.row == keycode) {
            return new int[]{var7.getX() + var7.getY() / 2, var7.method9026() + var7.method9029()};
         }
      }

      switch (keycode) {
         case -102:
            return new int[]{60, MOUSE_SECTION_TOP + 26};
         case -103:
            return new int[]{190, MOUSE_SECTION_TOP + 26};
         case -104:
            return new int[]{320, MOUSE_SECTION_TOP + 26};
         default:
            return new int[]{this.getWidthA() / 2, 20};
      }
   }

   @Override
   public void updatePanelDimensions(int newHeight, int newWidth) {
      super.updatePanelDimensions(newHeight, newWidth);
   }

   @Override
   public void draw(float partialTicks) {
      int var6 = this.xA - 20;
      int var7 = this.yA - 20;
      int var8 = this.widthA + 20 * 2;
      int var9 = this.heightA + 5 + 20 * 2;
      RenderUtil.drawRoundedRect((float)(var6 + 14 / 2), (float)(var7 + 14 / 2), (float)(var8 - 14), (float)(var9 - 14), 20.0F, partialTicks * 0.5F);
      RenderUtil.drawRoundedButton((float)var6, (float)var7, (float)var8, (float)var9, 14.0F, ClientColors.LIGHT_GREYISH_BLUE.getColor());
      RenderUtil.drawRect((float)(this.xA + 6), (float)(this.yA + MOUSE_SECTION_TOP - 6),
              (float)(this.xA + this.widthA - 6), (float)(this.yA + MOUSE_SECTION_TOP - 4),
              RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.12F));
      RenderUtil.drawString(ResourceRegistry.JelloLightFont14, (float)(this.xA + 6),
              (float)(this.yA + MOUSE_SECTION_TOP + 2), "Mouse Buttons", ClientColors.DEEP_TEAL.getColor());
      super.draw(partialTicks);
   }
}
