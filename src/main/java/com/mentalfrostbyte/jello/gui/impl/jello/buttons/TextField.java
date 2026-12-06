package com.mentalfrostbyte.jello.gui.impl.jello.buttons;

import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.combined.AnimatedIconPanel;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.FontSizeAdjust;
import com.mentalfrostbyte.jello.util.client.render.text.TextDisplay;
import com.mentalfrostbyte.jello.util.client.render.text.TextLayout;
import com.mentalfrostbyte.jello.util.system.math.counter.TimerUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import org.newdawn.slick.TrueTypeFont;
import net.minecraft.client.Minecraft;
import net.minecraft.client.util.InputMappings;
import org.lwjgl.glfw.GLFW;

import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Single-line field. Carets, selection, mouse hits and drawing share one complete layout. */
public class TextField extends AnimatedIconPanel {
   public static final ColorHelper field20741 = new ColorHelper(
      -892679478, -892679478, -892679478, ClientColors.DEEP_TEAL.getColor(), FontSizeAdjust.field14488, FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2
   );
   public static final ColorHelper field20742 = new ColorHelper(-1, -1, -1, ClientColors.LIGHT_GREYISH_BLUE.getColor(), FontSizeAdjust.field14488, FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2);
   private String placeholder = "";
   private float field20744;
   private float field20746;
   private float field20747;
   private int maxLen;
   private int startSelect;
   private int endSelect;
   private boolean field20752;
   private boolean censorText;
   private String censorChar = "\u00b7";
   private final TimerUtil timer = new TimerUtil();
   private final List<ChangeListener> changeListeners = new ArrayList<>();
   private boolean roundedThingy = true;
   private char pendingHighSurrogate;
   private String displaySource;
   private String displayMask;
   private boolean displayMasked;
   private TextDisplay cachedDisplay;

   public TextField(CustomGuiScreen parent, String id, int x, int y, int width, int height) {
      this(parent, id, x, y, width, height, field20741, "");
   }

   public TextField(CustomGuiScreen parent, String id, int x, int y, int width, int height, ColorHelper color) {
      this(parent, id, x, y, width, height, color, "");
   }

   public TextField(CustomGuiScreen parent, String id, int x, int y, int width, int height, ColorHelper color, String text) {
      this(parent, id, x, y, width, height, color, text, "");
   }

   public TextField(CustomGuiScreen parent, String id, int x, int y, int width, int height, ColorHelper color, String text, String placeholder) {
      this(parent, id, x, y, width, height, color, text, placeholder, ResourceRegistry.JelloLightFont25);
   }

   public TextField(CustomGuiScreen parent, String id, int x, int y, int width, int height, ColorHelper color, String text, String placeholder, TrueTypeFont font) {
      super(parent, id, x, y, width, height, color, text == null ? "" : text, font, false);
      this.placeholder = placeholder == null ? "" : placeholder;
      this.timer.start();
   }

   private TextDisplay display() {
      String value = this.text == null ? "" : this.text;
      if (cachedDisplay == null || !value.equals(displaySource) || censorText != displayMasked
              || !Objects.equals(censorChar, displayMask)) {
         cachedDisplay = TextDisplay.of(value, censorText, censorChar);
         displaySource = value;
         displayMask = censorChar;
         displayMasked = censorText;
      }
      return cachedDisplay;
   }

   private int caretAtMouse(int mouseX, int mouseY) {
      TextDisplay display = display();
      TextLayout layout = this.font.getTextLayout(display.text());
      float x = (float) this.screenToLocal(mouseX, mouseY).x() - 4.0F - this.field20746;
      return display.sourceOffset(layout.hitTest(x));
   }

   @Override
   public void updatePanelDimensions(int mouseX, int mouseY) {
      super.updatePanelDimensions(mouseX, mouseY);
      syncSelectionToCursor(false);
      this.field20744 += ((this.focused ? 1.0F : 0.0F) - this.field20744) / 2.0F;
      if (this.focused && this.field20752) {
         this.maxLen = caretAtMouse(mouseX, mouseY);
         this.endSelect = this.maxLen;
      } else if (!this.focused) {
         this.field20747 = 0;
         this.field20752 = false;
      }
   }

   public void method13146() { this.field20746 = this.field20747 = 0; }
   public void method13147(String mask) { this.censorChar = mask == null || mask.isEmpty() ? "\u00b7" : mask; }

   @Override
   public boolean onClick(int mouseX, int mouseY, int mouseButton) {
      if (super.onClick(mouseX, mouseY, mouseButton)) return true;
      this.field20752 = mouseButton == GLFW.GLFW_MOUSE_BUTTON_LEFT;
      this.maxLen = caretAtMouse(mouseX, mouseY);
      this.endSelect = this.maxLen;
      if (!shiftPressed()) this.startSelect = this.maxLen;
      this.timer.reset();
      return false;
   }

   public void method13148() {
      this.method13242();
      this.maxLen = value().length();
      this.startSelect = 0;
      this.endSelect = this.maxLen;
   }

   @Override
   public void onClick2(int mouseX, int mouseY, int mouseButton) {
      super.onClick2(mouseX, mouseY, mouseButton);
      this.field20752 = false;
   }

   private String value() {
      if (this.text == null) this.text = "";
      return this.text;
   }

   private boolean shiftPressed() {
      long handle = Minecraft.getInstance().getMainWindow().getHandle();
      return InputMappings.isKeyDown(handle, GLFW.GLFW_KEY_LEFT_SHIFT)
              || InputMappings.isKeyDown(handle, GLFW.GLFW_KEY_RIGHT_SHIFT);
   }

   private void replaceSelection(String replacement) {
      syncSelectionToCursor(false);
      int from = Math.min(this.startSelect, this.endSelect);
      int to = Math.max(this.startSelect, this.endSelect);
      this.text = value().substring(0, from) + replacement + this.text.substring(to);
      this.maxLen = from + replacement.length();
      syncSelectionToCursor(true);
      this.timer.reset();
      this.callChangeListeners();
   }

   private int wordBoundary(boolean forward) {
      String value = value();
      int at = this.maxLen;
      if (forward) {
         while (at < value.length() && !Character.isWhitespace(value.codePointAt(at)))
            at = TextLayout.nextCodePointBoundary(value, at);
         while (at < value.length() && Character.isWhitespace(value.codePointAt(at)))
            at = TextLayout.nextCodePointBoundary(value, at);
      } else {
         while (at > 0 && Character.isWhitespace(value.codePointBefore(at)))
            at = TextLayout.previousCodePointBoundary(value, at);
         while (at > 0 && !Character.isWhitespace(value.codePointBefore(at)))
            at = TextLayout.previousCodePointBoundary(value, at);
      }
      return at;
   }

   private void moveCaret(int offset, boolean extend) {
      this.maxLen = TextLayout.clampCodePointBoundary(value(), offset);
      this.endSelect = this.maxLen;
      if (!extend) this.startSelect = this.maxLen;
      this.timer.reset();
   }

   @Override
   public void keyPressed(int keyCode) {
      super.keyPressed(keyCode);
      if (!this.focused) return;
      syncSelectionToCursor(false);
      boolean modifier = isModifierKeyPressed();
      boolean shift = shiftPressed();
      boolean selected = this.startSelect != this.endSelect;
      switch (keyCode) {
         case GLFW.GLFW_KEY_A:
            if (modifier) method13148();
            break;
         case GLFW.GLFW_KEY_C:
         case GLFW.GLFW_KEY_X:
            if (modifier && selected) {
               GLFW.glfwSetClipboardString(Minecraft.getInstance().getMainWindow().getHandle(),
                       value().substring(Math.min(startSelect, endSelect), Math.max(startSelect, endSelect)));
               if (keyCode == GLFW.GLFW_KEY_X) replaceSelection("");
            }
            break;
         case GLFW.GLFW_KEY_V:
            if (modifier) {
               String clip = GLFW.glfwGetClipboardString(Minecraft.getInstance().getMainWindow().getHandle());
               if (clip != null) {
                  StringBuilder filtered = new StringBuilder();
                  clip.codePoints().filter(TextField::allowedCodePoint).forEach(filtered::appendCodePoint);
                  if (filtered.length() > 0) replaceSelection(filtered.toString());
               }
            }
            break;
         case GLFW.GLFW_KEY_ESCAPE:
            this.setFocused(false);
            break;
         case GLFW.GLFW_KEY_BACKSPACE:
         case GLFW.GLFW_KEY_DELETE:
            if (!selected) {
               boolean forward = keyCode == GLFW.GLFW_KEY_DELETE;
               this.startSelect = this.maxLen;
               this.endSelect = modifier ? wordBoundary(forward) : forward
                       ? TextLayout.nextCodePointBoundary(value(), this.maxLen)
                       : TextLayout.previousCodePointBoundary(value(), this.maxLen);
            }
            if (this.startSelect != this.endSelect) replaceSelection("");
            break;
         case GLFW.GLFW_KEY_RIGHT:
            moveCaret(!shift && selected ? Math.max(startSelect, endSelect) : modifier ? wordBoundary(true)
                    : TextLayout.nextCodePointBoundary(value(), maxLen), shift);
            break;
         case GLFW.GLFW_KEY_LEFT:
            moveCaret(!shift && selected ? Math.min(startSelect, endSelect) : modifier ? wordBoundary(false)
                    : TextLayout.previousCodePointBoundary(value(), maxLen), shift);
            break;
         case GLFW.GLFW_KEY_HOME:
            moveCaret(0, shift);
            break;
         case GLFW.GLFW_KEY_END:
            moveCaret(value().length(), shift);
            break;
         default:
            break;
      }
   }

   public boolean isModifierKeyPressed() {
      long handle = Minecraft.getInstance().getMainWindow().getHandle();
      return InputMappings.isKeyDown(handle, GLFW.GLFW_KEY_LEFT_CONTROL)
              || InputMappings.isKeyDown(handle, GLFW.GLFW_KEY_RIGHT_CONTROL)
              || InputMappings.isKeyDown(handle, GLFW.GLFW_KEY_LEFT_SUPER)
              || InputMappings.isKeyDown(handle, GLFW.GLFW_KEY_RIGHT_SUPER);
   }

   private static boolean allowedCodePoint(int codePoint) {
      return Character.isValidCodePoint(codePoint) && codePoint >= 32 && codePoint != 127 && codePoint != 167
              && !(codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)
              && !Character.isISOControl(codePoint);
   }

   @Override
   public void charTypedCodePoint(int codePoint) {
      if (this.isFocused() && allowedCodePoint(codePoint)) {
         replaceSelection(new String(Character.toChars(codePoint)));
      }
   }

   @Override
   public void charTyped(char typed) {
      if (Character.isHighSurrogate(typed)) { pendingHighSurrogate = typed; return; }
      if (Character.isLowSurrogate(typed)) {
         if (pendingHighSurrogate != 0) charTypedCodePoint(Character.toCodePoint(pendingHighSurrogate, typed));
         pendingHighSurrogate = 0;
         return;
      }
      pendingHighSurrogate = 0;
      charTypedCodePoint(typed);
   }

   private void syncSelectionToCursor(boolean collapseSelection) {
      this.maxLen = TextLayout.clampCodePointBoundary(value(), this.maxLen);
      this.startSelect = collapseSelection ? maxLen : TextLayout.clampCodePointBoundary(text, this.startSelect);
      this.endSelect = collapseSelection ? maxLen : TextLayout.clampCodePointBoundary(text, this.endSelect);
   }

   private void drawSelection(TextLayout layout, int first, int last, float x, float top, int color) {
      if (first == last) return;
      PathIterator path = layout.selectionShape(first, last).getPathIterator(null);
      float[] coordinates = new float[6];
      float left = 0, right = 0, minY = 0, maxY = 0;
      while (!path.isDone()) {
         int segment = path.currentSegment(coordinates);
         if (segment == PathIterator.SEG_MOVETO) {
            left = right = coordinates[0];
            minY = maxY = coordinates[1];
         } else if (segment == PathIterator.SEG_LINETO) {
            left = Math.min(left, coordinates[0]); right = Math.max(right, coordinates[0]);
            minY = Math.min(minY, coordinates[1]); maxY = Math.max(maxY, coordinates[1]);
         } else if (segment == PathIterator.SEG_CLOSE) {
            RenderUtil.drawRect(x + left, top + minY, x + right, top + maxY, color);
         }
         path.next();
      }
   }

   @Override
   public void draw(float opacity) {
      this.method13225();
      syncSelectionToCursor(false);
      TextDisplay display = display();
      TextLayout layout = this.font.getTextLayout(display.text());
      float caret = layout.caretX(display.displayOffset(this.maxLen));
      float available = Math.max(0, this.widthA - 8);
      if (this.focused) {
         this.field20747 = Math.min(0, Math.max(this.field20747, -Math.max(0, layout.getAdvance() - available)));
         if (caret + this.field20747 < 0) this.field20747 = -caret;
         if (caret + this.field20747 > available) this.field20747 = available - caret;
      }
      this.field20746 += (this.field20747 - this.field20746) / 2.0F;
      float x = this.xA + 4.0F + this.field20746;
      float top = this.yA + (this.heightA - layout.getHeight()) / 2.0F;
      RenderUtil.startScissor(this.getXA(), this.getYA(), this.getXA() + this.widthA, this.getYA() + this.heightA, true);
      try {
         if (this.focused) {
            drawSelection(layout, display.displayOffset(startSelect), display.displayOffset(endSelect), x, top,
                    RenderUtil2.applyAlpha(-5516546, opacity));
            boolean blink = this.timer.getElapsedTime() % 1000L < 500L;
            RenderUtil.drawRect(x + caret, top + 2, x + caret + 1, top + layout.getHeight() - 1,
                    RenderUtil2.applyAlpha(this.textColor.getTextColor(), (blink ? 0.8F : 0.1F) * opacity));
         }
         TextLayout visible = display.text().isEmpty() ? this.font.getTextLayout(this.placeholder) : layout;
         float visibleTop = this.yA + (this.heightA - visible.getHeight()) / 2.0F;
         int color = RenderUtil2.applyAlpha(this.textColor.getTextColor(),
                 (this.field20744 / 2.0F + 0.4F) * opacity * (this.focused && !display.text().isEmpty() ? 1 : 0.5F));
         this.font.drawLayout(visible, x, visibleTop, color);
      } finally {
         RenderUtil.restoreScissor();
      }
      if (this.roundedThingy) {
         RenderUtil.drawRect(this.xA, this.yA + this.heightA - 2, this.xA + this.widthA, this.yA + this.heightA,
                 RenderUtil2.applyAlpha(this.textColor.getPrimaryColor(), (this.field20744 / 2.0F + 0.5F) * opacity));
      }
      super.draw(opacity);
   }

   public final void addChangeListener(ChangeListener listener) { this.changeListeners.add(listener); }
   public void callChangeListeners() { for (ChangeListener listener : changeListeners) listener.onUpdate(this); }
   public String getPlaceholder() { return this.placeholder; }
   public void setPlaceholder(String placeholder) { this.placeholder = placeholder == null ? "" : placeholder; }
   public void setCensorText(boolean censorText) { this.censorText = censorText; }
   public void setRoundedThingy(boolean roundedThingy) { this.roundedThingy = roundedThingy; }
   public interface ChangeListener { void onUpdate(TextField field); }
}
