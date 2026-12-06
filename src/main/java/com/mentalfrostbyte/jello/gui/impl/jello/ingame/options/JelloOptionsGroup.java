package com.mentalfrostbyte.jello.gui.impl.jello.ingame.options;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.elements.impl.Checkbox;
import com.mentalfrostbyte.jello.gui.base.elements.impl.Dropdown;
import com.mentalfrostbyte.jello.gui.base.elements.impl.Text;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.ScrollableContentPanel;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.gui.base.elements.impl.button.types.TextButton;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClickGuiHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.CreditsHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.KeyboardHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.MapsHolder;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.DpiScale;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import net.minecraft.util.text.StringTextComponent;

import java.util.Arrays;

public class JelloOptionsGroup extends CustomGuiScreen {
   private final boolean compact;
   private final boolean dpiOnly;
   private final int compactLabelHeight;
   public JelloOptionsGroup(CustomGuiScreen var1, String var2, int var3, int var4, int var5, int var6) {
      super(var1, var2, var3, var4, var5, var6);
      this.compact = var5 < 600 || var6 < 480;
      this.compactLabelHeight = var6 >= 32 ? 24 : 0;
      this.setListening(false);
      ColorHelper var9 = ColorHelper.field27961.clone();
      var9.setPrimaryColor(ClientColors.LIGHT_GREYISH_BLUE.getColor());
      TextButton var10;
      this.addToList(var10 = new TextButton(this, "openKeybinds", var5 / 2 - 300, var6 - 80, 300, 38, var9, "Open Keybind Manager", ResourceRegistry.JelloLightFont24));
      TextButton var11;
      this.addToList(var11 = new TextButton(this, "openGui", var5 / 2, var6 - 80, 300, 38, var9, "Open Jello's Click GUI", ResourceRegistry.JelloLightFont24));
      TextButton var12;
      this.addToList(var12 = new TextButton(this, "credits", var5 / 2 - 100, var6 - 280, 200, 38, var9, "Credits", ResourceRegistry.JelloLightFont18));
      TextButton var15;
      this.addToList(var15 = new TextButton(this, "openMaps", var5 / 2 - 100, var6 - 320, 200, 38, var9, "Open Jello Maps", ResourceRegistry.JelloLightFont18));
      var10.onClick((var0, var1x) -> JelloOptions.showGUI(new KeyboardHolder(new StringTextComponent("Keybind Manager"))));
      var11.onClick((var0, var1x) -> JelloOptions.showGUI(new ClickGuiHolder(new StringTextComponent("Click GUI"))));
      var12.onClick((var0, var1x) -> JelloOptions.showGUI(new CreditsHolder(new StringTextComponent("GuiCredits"))));
      var15.onClick((var0, var1x) -> JelloOptions.showGUI(new MapsHolder(new StringTextComponent("Jello Maps"))));
      Checkbox var13;
      this.addToList(var13 = new Checkbox(this, "guiBlurCheckBox", var5 / 2 - 70, var6 - 220, 25, 25));
      var13.method13705(Client.getInstance().guiManager.getGuiBlur(), false);
      var13.onPress(var1x -> Client.getInstance().guiManager.setGuiBlur(var13.method13703()));
      Checkbox var14;
      this.addToList(var14 = new Checkbox(this, "guiBlurIngameCheckBox", var5 / 2 + 130, var6 - 220, 25, 25));
      var14.method13705(Client.getInstance().guiManager.isHqIngameBlurConfigured(), false);
      var14.onPress(var1x -> Client.getInstance().guiManager.setHqIngameBlur(var14.method13703()));
      GuiManager guiManager = Client.getInstance().guiManager;
      int[] scales = {100, 150, 175, 200};
      int selected = 0;
      for (int index = 0; index < scales.length; index++) {
         if (scales[index] == guiManager.getDpiScale()) {
            selected = index;
         }
      }
      int dpiWidth = this.compact ? Math.min(160, var5) : 160;
      int dpiHeight = this.compact ? DpiScale.dropdownRowHeight(var6, this.compactLabelHeight, scales.length, 32) : 32;
      this.dpiOnly = this.compact && (var5 < 100 || var6 - this.compactLabelHeight - dpiHeight - 8 < 28);
      int dpiX = this.compact ? (var5 - dpiWidth) / 2 : var5 / 2 - 20;
      int dpiY = this.compact ? this.compactLabelHeight : var6 - 370;
      Dropdown dpiSelector = new Dropdown(this, "dpiScale", dpiX, dpiY, dpiWidth, dpiHeight,
              Arrays.asList("100%", "150%", "175%", "200%"), selected,
              new ColorHelper(-1, -1).setTertiary(-1).setTextColor(-1)).setPlateColor(0x0B0E12);
      dpiSelector.setListening(false);
      dpiSelector.onPress(element -> guiManager.setDpiScale(scales[dpiSelector.getIndex()]));
      this.addToList(dpiSelector);
      if (this.compact) {
         CustomGuiScreen[] controls = {var10, var11, var15, var12, var13, var14};
         if (this.dpiOnly) {
            for (CustomGuiScreen control : controls) {
               control.setSelfVisible(false);
            }
         } else {
            this.packCompactOptions(dpiSelector, dpiHeight, var9, controls);
         }
         if (var6 < scales.length + 2) {
            // If even one pixel per row cannot fit, clicking the header restores 100%.
            dpiSelector.getChildren().get(0).onClick((element, button) -> guiManager.setDpiScale(100));
         }
         if (dpiHeight < 24) {
            dpiSelector.setFont(ResourceRegistry.JelloLightFont14);
            for (CustomGuiScreen child : dpiSelector.getChildren()) {
               child.setFont(ResourceRegistry.JelloLightFont14);
            }
         }
      }
   }

   private void packCompactOptions(Dropdown dpiSelector, int dpiHeight, ColorHelper colors, CustomGuiScreen[] controls) {
      int top = this.compactLabelHeight + dpiHeight + 8;
      ScrollableContentPanel options = new ScrollableContentPanel(this, "compactOptions", 0, top,
              this.getWidthA(), this.getHeightA() - top);
      options.setListening(false);
      int columns = this.getWidthA() >= 440 ? 2 : 1;
      int cellWidth = Math.max(1, (this.getWidthA() - 24 - (columns - 1) * 8) / columns);
      String[] labels = {"Keybind Manager", "Click GUI", "Jello Maps", "Credits"};
      for (int index = 0; index < controls.length; index++) {
         CustomGuiScreen control = controls[index];
         this.removeChildren(control);
         int x = 4 + index % columns * (cellWidth + 8);
         int y = index / columns * 36;
         control.setXA(x);
         control.setYA(y);
         if (index < labels.length) {
            control.setWidthA(cellWidth);
            control.setHeightA(32);
            control.setText(labels[index]);
            control.setFont(cellWidth >= 200 ? ResourceRegistry.JelloLightFont18 : ResourceRegistry.JelloLightFont14);
         } else {
            control.setWidthA(20);
            control.setHeightA(20);
            String label = index == 4 ? "GUI Blur" : "GPU Blur";
            ColorHelper labelColors = colors.clone().setTextColor(ClientColors.LIGHT_GREYISH_BLUE.getColor());
            Text text = new Text(options.getButtonList(), control.getName() + "Label", x + 26, y + 1,
                    Math.max(1, cellWidth - 26), 20, labelColors, label, ResourceRegistry.JelloLightFont14);
            options.addToList(text);
         }
         options.addToList(control);
      }
      this.addToList(options);
      // Draw and hit-test the expanded DPI menu above the scrolling content.
      this.removeChildren(dpiSelector);
      this.addToList(dpiSelector);
   }

   @Override
   public void draw(float partialTicks) {
      if (this.compact) {
         if (this.compactLabelHeight > 0) {
            String label = this.dpiOnly ? (this.getWidthA() >= 120 ? "100% to restore" : "100%") : "DPI Scale";
            RenderUtil.drawString(ResourceRegistry.JelloLightFont18,
                    (float)(this.getXA() + (this.getWidthA() - ResourceRegistry.JelloLightFont18.getWidth(label)) / 2),
                    (float)(this.getYA() + 2), label,
                    RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.6F * partialTicks));
         }
         super.draw(partialTicks);
         return;
      }
      this.method13463(this.xA + (this.getWidthA() - 202) / 2, this.yA + 10, partialTicks);
      StringBuilder var10000 = new StringBuilder().append("You're currently using Sigma ");
      Client.getInstance();
      String var4 = var10000.append(Client.FULL_VERSION).toString();
      RenderUtil.drawString(
         ResourceRegistry.JelloLightFont20,
         (float)(this.xA + (this.getWidthA() - ResourceRegistry.JelloLightFont20.getWidth(var4)) / 2),
         (float)(this.yA + 70),
         var4,
         RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.4F * partialTicks)
      );
      String var5 = "Click GUI is currently bound to: "
         + RenderUtil.getKeyName(Client.getInstance().moduleManager.getKeyManager().getKeybindFor(ClickGuiHolder.class))
         + " Key";
      RenderUtil.drawString(
         ResourceRegistry.JelloLightFont20,
         (float)(this.getXA() + (this.getWidthA() - ResourceRegistry.JelloLightFont20.getWidth(var5)) / 2),
         (float)(this.getYA() + this.getHeightA() - 180),
         var5,
              RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.6F * partialTicks)
      );
      String var6 = "Configure all your keybinds in the keybind manager!";
      RenderUtil.drawString(
         ResourceRegistry.JelloLightFont14,
         (float)(this.getXA() + (this.getWidthA() - ResourceRegistry.JelloLightFont14.getWidth(var6)) / 2),
         (float)(this.getYA() + this.getHeightA() - 150),
         var6,
              RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.4F * partialTicks)
      );
      String var7 = "GUI Blur: ";
      RenderUtil.drawString(
         ResourceRegistry.JelloLightFont20,
         (float)(this.getXA() + (this.getWidthA() - ResourceRegistry.JelloLightFont20.getWidth(var7)) / 2 - 114),
         (float)(this.getYA() + this.getHeightA() - 221),
         var7,
         RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.5F * partialTicks)
      );
      String var8 = "GPU Accelerated: ";
      RenderUtil.drawString(
         ResourceRegistry.JelloLightFont20,
         (float)(this.getXA() + (this.getWidthA() - ResourceRegistry.JelloLightFont20.getWidth(var8)) / 2 + 52),
         (float)(this.getYA() + this.getHeightA() - 221),
         var8,
              RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.5F * partialTicks)
      );
      RenderUtil.drawString(
          ResourceRegistry.JelloLightFont20,
          (float)(this.getXA() + this.getWidthA() / 2 - 132),
          (float)(this.getYA() + this.getHeightA() - 365),
          "DPI Scale:",
          RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.6F * partialTicks)
      );
      super.draw(partialTicks);
   }

   private void method13463(int var1, int var2, float var3) {
      RenderUtil.drawString(ResourceRegistry.JelloMediumFont40, (float)var1, (float)(var2 + 1), "Jello", RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), var3));
      RenderUtil.drawString(
         ResourceRegistry.JelloLightFont25, (float)(var1 + 95), (float)(var2 + 14), "for Sigma", RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.86F * var3)
      );
   }
}
