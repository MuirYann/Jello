package com.mentalfrostbyte.jello.gui.impl.jello.ingame.options;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.system.math.smoothing.EasingFunctions;
import com.mentalfrostbyte.jello.util.system.math.smoothing.QuadraticEasing;
import org.newdawn.slick.opengl.Texture;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;

public class JelloOptions extends Screen {
   private int field21109 = 0;
   private int field21110 = 0;
   private boolean field21111 = true;
   public static Animation field21112 = new Animation(300, 200);
   private Texture field21113;
   private final JelloOptionsGroup field21114;
   public static net.minecraft.client.gui.screen.Screen field21115 = null;

   public JelloOptions() {
      super("options");


      this.setListening(false);
      int var3 = Math.max((int)((float)this.heightA * 0.8F), 420);
      int var4 = (int)((float)this.widthA * 0.8F);
      int panelHeight = Math.min(Math.max(480, var3 - (this.heightA - var3)), Math.max(1, this.heightA - Math.min(24, this.heightA / 8)));
       int panelWidth = Math.min(Math.max(600, var4 - (this.widthA - var4)), Math.max(1, this.widthA - Math.min(24, this.widthA / 8)));
      this.addToList(
         this.field21114 = new JelloOptionsGroup(
            this, "centerBlock", (this.widthA - panelWidth) / 2, (this.heightA - panelHeight) / 2, panelWidth, panelHeight
         )
      );
      field21112 = new Animation(300, 100);
   }

   @Override
   public void updatePanelDimensions(int newHeight, int newWidth) {
      if (field21112.getDirection() == Animation.Direction.BACKWARDS && field21112.calcPercent() == 0.0F && field21115 != null) {
         Minecraft.getInstance().displayGuiScreen(field21115);
      }

      super.updatePanelDimensions(newHeight, newWidth);
   }

   @Override
   public void draw(float partialTicks) {
      float var4 = 1.3F - EasingFunctions.easeOutBack(field21112.calcPercent(), 0.0F, 1.0F, 1.0F) * 0.3F;
      // render() begins with the prior frame's scale; keep the backdrop in screen space.
      this.method13279(1.0F, 1.0F);
      this.method13224();

      float var5 = 1.0F;
      if (field21112.getDirection() == Animation.Direction.BACKWARDS) {
         var4 = 0.7F + QuadraticEasing.easeOutQuad(field21112.calcPercent(), 0.0F, 1.0F, 1.0F) * 0.3F;
         var5 = field21112.calcPercent();
      }

      int var6 = RenderUtil2.shiftTowardsOther(-1072689136, RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.1F), var5);
      int var7 = RenderUtil2.shiftTowardsOther(-804253680, RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.1F), var5);
      RenderUtil.method11431(0, 0, this.getWidthA(), this.getHeightA(), var6, var7);
      this.method13279(var4, var4);
      this.method13224();
      super.draw(field21112.calcPercent());
   }

   private void method13437(float var1) {
      int var4 = this.getHeightO() * -1;
      float var5 = (float)this.getWidthO() / (float)this.getWidthA() * -114.0F;
      if (this.field21111) {
         this.field21109 = (int)var5;
         this.field21110 = var4;
         this.field21111 = false;
      }

      float var6 = var5 - (float)this.field21109;
      float var7 = (float)(var4 - this.field21110);
      GL11.glPushMatrix();
      if (this.field21113 != null) {
         RenderUtil.drawTexture(
                 (float)this.field21110,
                 (float)this.field21109,
                 (float)(this.getWidthA() * 2),
                 (float)(this.getHeightA() + 114),
                 this.field21113,
                 RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), var1)
         );
      }

      GL11.glPopMatrix();
      float var8 = 0.5F;
      if (var5 != (float)this.field21109) {
         this.field21109 = (int)((float)this.field21109 + var6 * var8);
      }

      if (var4 != this.field21110) {
         this.field21110 = (int)((float)this.field21110 + var7 * var8);
      }
   }

   public static void showGUI(net.minecraft.client.gui.screen.Screen var0) {
      field21115 = var0;
      field21112.changeDirection(Animation.Direction.BACKWARDS);
   }

   @Override
   public void keyPressed(int keyCode) {
      super.keyPressed(keyCode);
      if (keyCode == 256) {
         Minecraft.getInstance().displayGuiScreen(null);
      }
   }
}
