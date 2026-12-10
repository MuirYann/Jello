package com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.configs.groups;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.configs.ConfigScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.configs.buttons.ConfigButton;
import com.mentalfrostbyte.jello.gui.combined.AnimatedIconPanel;
import com.mentalfrostbyte.jello.gui.base.elements.impl.button.types.EditButton;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.managers.util.profile.Profile;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.system.math.MathHelper;
import com.mentalfrostbyte.jello.util.system.math.SmoothInterpolator;
import com.mentalfrostbyte.jello.util.client.render.FontSizeAdjust;

import com.mentalfrostbyte.jello.managers.util.notifs.Notification;

import java.io.IOException;

public class ProfileGroup extends AnimatedIconPanel {
   public CustomGuiScreen buttonList;
   public Animation field21264;
   public Animation field21265;
   public Animation animation;
   public Profile currentConfig;
   public TextField profileName;
   public int field21269;
   public final int field21270;
   public final int field21271;
   public boolean field21272 = false;

   public ProfileGroup(CustomGuiScreen var1, String var2, int var3, int var4, int var5, int var6, Profile config, int var8) {
      super(var1, var2, var3, var4, var5, var6, false);
      this.field21270 = (int)((float)var5 * 0.8F);
      this.currentConfig = config;
      this.field21271 = var6;
















      ColorHelper var11 = ColorHelper.field27961.clone();
      var11.setPrimaryColor(-11371052);
      var11.setSecondaryColor(-12096331);
      var11.setTextColor(ClientColors.LIGHT_GREYISH_BLUE.getColor());
      ColorHelper var12 = ColorHelper.field27961.clone();
      var12.setPrimaryColor(-3254955);
      var12.setSecondaryColor(-4700859);
      var12.setTextColor(ClientColors.LIGHT_GREYISH_BLUE.getColor());
      this.addToList(this.buttonList = new EditButton(this, "edit", var5 - this.field21270, 0, this.field21270, var6));
      ConfigButton var13;
      this.buttonList.addToList(var13 = new ConfigButton(this.buttonList, "rename", 0, 0, this.field21270 / 2, var6, var11, "Rename"));
      ConfigButton deleteButton;
      this.buttonList.addToList(deleteButton = new ConfigButton(this.buttonList, "remove", this.field21270 / 2, 0, this.field21270 / 2, var6, var12, "Delete"));
      this.buttonList.setHovered(false);
      ColorHelper var15 = new ColorHelper(-892679478, -892679478, -892679478, ClientColors.DEEP_TEAL.getColor(), FontSizeAdjust.field14488, FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2);
      this.addToList(this.profileName = new TextField(this, "profileName", 16, 8, this.getWidthA() - 60, 50, var15, config.profileName));
      this.profileName.setRoundedThingy(false);
      this.profileName.setFont(ResourceRegistry.JelloLightFont24);
      this.profileName.setSelfVisible(false);
      this.profileName.addKeyPressListener((var2x, var3x) -> {
         if (this.profileName.isFocused() && var3x == 257) {
            this.finishRename();
         }
      });
      var13.setFont(ResourceRegistry.JelloLightFont18);
      deleteButton.setFont(ResourceRegistry.JelloLightFont18);
      var13.setSize((var0, var1x) -> var0.setWidthA(Math.round((float)var1x.getWidthA() / 2.0F)));
      deleteButton.setSize((var0, var1x) -> {
         var0.setXA(Math.round((float)var1x.getWidthA() / 2.0F));
         var0.setWidthA(Math.round((float)var1x.getWidthA() / 2.0F));
      });
      deleteButton.onClick((var1x, mouseButton) -> {
         if (mouseButton != 0 || this.field21272) {
            return;
         }
         try {
            if (Client.getInstance().moduleManager.getConfigurationManager().checkConfig(this.currentConfig)) {
               this.field21272 = true;
               this.animation.changeDirection(Animation.Direction.FORWARDS);
               if (Client.getInstance().notificationManager != null) {
                  Client.getInstance().notificationManager.notifyConfigDeleted(this.currentConfig.profileName);
               }
            } else {
               if (Client.getInstance().notificationManager != null) {
                  Client.getInstance().notificationManager.notifyConfigDeleteFailed(this.currentConfig.profileName,
                          "The last configuration and Classic cannot be deleted.");
               }
            }
         } catch (RuntimeException e) {
            Client.logger.warn("Unable to delete the configuration.", e);
            if (Client.getInstance().notificationManager != null) {
               Client.getInstance().notificationManager.notifyConfigDeleteFailed(this.currentConfig.profileName, e.getMessage());
            }
         }
      });
      var13.onClick((var1x, var2x) -> {
         this.field21265.changeDirection(Animation.Direction.BACKWARDS);
         this.profileName.setSelfVisible(true);
         this.profileName.method13148();
      });
      this.buttonList.setWidthA(0);
      this.buttonList.method13284(this.field21270);
      this.field21264 = new Animation(100, 100, Animation.Direction.BACKWARDS);
      this.field21265 = new Animation(290, 290, Animation.Direction.BACKWARDS);
      this.animation = new Animation(200, 100, Animation.Direction.BACKWARDS);
      this.onClick((var1x, var2x) -> {
         if (var2x != 1) {
            this.field21265.changeDirection(Animation.Direction.BACKWARDS);
            if (this.field21265.calcPercent() == 0.0F && !this.field21272) {
               try {
                  Client.getInstance().moduleManager.getConfigurationManager().loadConfig(this.currentConfig);
                  Client.getInstance().soundManager.play("switch");
                  ConfigScreen configScreen = (ConfigScreen)this.getParent().getParent().getParent();
                  configScreen.runThisOnDimensionUpdate(configScreen::method13615);
               } catch (RuntimeException e) {
                  this.reportConfigError("Unable to load the configuration.", e);
               }
            }
         } else {
            this.field21265.changeDirection(Animation.Direction.FORWARDS);
         }
      });
   }

   private void finishRename() {
      String requestedName = this.profileName.getText();
      this.profileName.setSelfVisible(false);
      this.profileName.setFocused(false);
      if (this.field21272 || this.currentConfig.profileName.equals(requestedName)) {
         return;
      }
      String oldName = this.currentConfig.profileName;
      try {
         Client.getInstance().moduleManager.getConfigurationManager().renameConfig(this.currentConfig, requestedName);
         if (Client.getInstance().notificationManager != null) {
            Client.getInstance().notificationManager.notifyConfigRenamed(oldName, this.currentConfig.profileName);
         }
      } catch (IOException | RuntimeException e) {
         this.profileName.setText(this.currentConfig.profileName);
         Client.logger.warn("Unable to rename the configuration.", e);
         if (Client.getInstance().notificationManager != null) {
            Client.getInstance().notificationManager.notifyConfigSaveFailed(oldName, "Rename failed: " + e.getMessage());
         }
      }
   }

   private void reportConfigError(String message, Exception error) {
      if (error != null) {
         Client.logger.warn(message, error);
      }
      if (Client.getInstance().notificationManager != null) {
         Client.getInstance().notificationManager.send(new Notification("Config", message));
      }
   }

   @Override
   public void updatePanelDimensions(int newHeight, int newWidth) {
      if (!this.profileName.isFocused() && this.profileName.isSelfVisible()) {
         this.finishRename();
      }

      this.field21264.changeDirection(this.method13114(newHeight, newWidth) ? Animation.Direction.FORWARDS : Animation.Direction.BACKWARDS);
      if (!this.method13114(newHeight, newWidth)) {
         this.field21265.changeDirection(Animation.Direction.BACKWARDS);
      }

      super.updatePanelDimensions(newHeight, newWidth);
   }

   @Override
   public void draw(float partialTicks) {
      if (this.animation.calcPercent() == 1.0F && this.field21272) {
         ConfigScreen configScreen = (ConfigScreen)this.getParent().getParent().getParent();
         configScreen.runThisOnDimensionUpdate(configScreen::method13615);
      }

      float var8 = SmoothInterpolator.interpolate(this.animation.calcPercent(), 0.1, 0.81, 0.14, 1.0);
      this.setHeightA(Math.round((1.0F - var8) * (float)this.field21271));
      partialTicks *= 1.0F - this.animation.calcPercent();
      float var5 = SmoothInterpolator.interpolate(this.field21265.calcPercent(), 0.28, 1.26, 0.33, 1.04);
      if (this.field21265.getDirection().equals(Animation.Direction.BACKWARDS)) {
         var5 = MathHelper.easeInCubic(this.field21265.calcPercent(), 0.0F, 1.0F, 1.0F);
      }

      this.buttonList.setHovered(this.field21265.calcPercent() == 1.0F);
      this.buttonList.setWidthA(Math.max(0, (int)((float)this.field21270 * var5)));
      this.buttonList.method13284((int)((float)this.field21270 * (1.0F - var5)));
      RenderUtil.scissorScreenArea(this);
      float var6 = this.method13212() && this.field21265.getDirection().equals(Animation.Direction.BACKWARDS) ? 0.03F : 0.0F;
      RenderUtil.drawRoundedRect2(
         (float)this.xA,
         (float)this.yA,
         (float)this.widthA,
         (float)this.heightA,
         RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.04F * this.field21264.calcPercent() + var6)
      );
      if (!this.profileName.isFocused()) {
         RenderUtil.drawString(
            ResourceRegistry.JelloLightFont24,
            (float)(this.xA + 20) - var5 * (float)this.widthA,
            (float)(this.yA + 18),
            this.currentConfig.profileName,
                 RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.9F * partialTicks)
         );
      }

      this.profileName.method13284(Math.round(-var5 * (float)this.widthA));
      if (Client.getInstance().moduleManager.getConfigurationManager().getCurrentConfig() == this.currentConfig) {
         RenderUtil.drawImage(
            (float)(this.getXA() + this.getWidthA() - 35) - var5 * (float)this.widthA,
            (float)(this.getYA() + 27),
            17.0F,
            13.0F,
            Resources.activePNG,
                 RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), (1.0F - this.field21265.calcPercent()) * partialTicks)
         );
      }

      super.draw(partialTicks);
      RenderUtil.restoreScissor();
   }
}
