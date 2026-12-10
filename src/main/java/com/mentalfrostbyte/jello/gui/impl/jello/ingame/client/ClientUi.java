package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client;

import com.mentalfrostbyte.jello.gui.base.elements.impl.button.Button;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import org.newdawn.slick.TrueTypeFont;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Small presentation helpers; input, clipping and scrolling remain in the existing components. */
public final class ClientUi {
    public static final int TEXT = ClientAppChrome.TEXT;
    public static final int MUTED = ClientAppChrome.MUTED;
    public static final int ACCENT = ClientAppChrome.ACCENT;
    public static final int ERROR = ClientAppChrome.DANGER;
    public static final int SURFACE = ClientAppChrome.SIDEBAR;

    private ClientUi() { }

    public static String ellipsize(TrueTypeFont font, String text, int width) {
        if (text == null || width <= 0) return "";
        if (font.getWidth(text) <= width) return text;
        String ellipsis = "\u2026";
        if (font.getWidth(ellipsis) > width) return "";
        int end = text.length();
        while (end > 0 && font.getWidth(text.substring(0, end) + ellipsis) > width) {
            end = text.offsetByCodePoints(end, -1);
        }
        return text.substring(0, end) + ellipsis;
    }

    private static List<String> wrap(TrueTypeFont font, String text, int width) {
        List<String> lines = new ArrayList<>();
        String remaining = text == null ? "" : text.replace('\r', ' ');
        while (!remaining.isEmpty()) {
            int end = 0;
            int lastSpace = -1;
            while (end < remaining.length() && remaining.charAt(end) != '\n') {
                int next = remaining.offsetByCodePoints(end, 1);
                if (font.getWidth(remaining.substring(0, next)) > Math.max(1, width)) break;
                if (remaining.charAt(end) == ' ') lastSpace = end;
                end = next;
            }
            if (end == remaining.length()) {
                lines.add(remaining);
                break;
            }
            if (end > 0 && remaining.charAt(end) == '\n') {
                lines.add(remaining.substring(0, end));
                remaining = remaining.substring(end + 1);
            } else if (end == 0 && remaining.charAt(0) == '\n') {
                lines.add("");
                remaining = remaining.substring(1);
            } else {
                if (end == 0) end = remaining.offsetByCodePoints(0, 1);
                else if (lastSpace > 0) end = lastSpace;
                lines.add(ellipsize(font, remaining.substring(0, end).stripTrailing(), width));
                remaining = remaining.substring(end).stripLeading();
            }
        }
        return lines.isEmpty() ? List.of("") : lines;
    }

    public static class Panel extends CustomGuiScreen {
        private final int color;
        private final int radius;

        public Panel(CustomGuiScreen parent, String id, int x, int y, int width, int height, int color, int radius) {
            super(parent, id, x, y, width, height);
            this.color = color;
            this.radius = radius;
            this.setListening(false);
        }

        @Override
        public void draw(float opacity) {
            if (this.parent instanceof com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen) {
                com.mentalfrostbyte.jello.util.client.render.ui.UiPrimitives.shadow(
                        this.xA, this.yA, this.widthA, this.heightA, this.radius, 18, 0, 0x350C2440);
            }
            RenderUtil.drawRoundedButton(this.xA, this.yA, this.widthA, this.heightA, this.radius,
                    RenderUtil2.applyAlpha(this.color, opacity));
            com.mentalfrostbyte.jello.util.client.render.ui.UiPrimitives.stroke(
                    this.xA + .5F, this.yA + .5F, this.widthA - 1, this.heightA - 1, this.radius, 1,
                    RenderUtil2.applyAlpha(ClientAppChrome.BORDER, opacity));
            super.draw(opacity);
        }
    }

    public static class Label extends CustomGuiScreen {
        private final Supplier<String> value;
        private final Supplier<Integer> color;
        private final boolean multiline;
        private String cachedText;
        private int cachedWidth = -1;
        private List<String> lines = List.of();

        public Label(CustomGuiScreen parent, String id, int x, int y, int width, int height,
                     TrueTypeFont font, Supplier<String> value, Supplier<Integer> color, boolean multiline) {
            super(parent, id, x, y, width, height);
            this.setFont(font);
            this.value = value;
            this.color = color;
            this.multiline = multiline;
            this.setListening(false);
            this.setHovered(false);
        }

        @Override
        public void draw(float opacity) {
            String text = this.value.get();
            if (text == null) text = "";
            if (!text.equals(this.cachedText) || this.cachedWidth != this.widthA) {
                this.cachedText = text;
                this.cachedWidth = this.widthA;
                this.lines = this.multiline ? wrap(this.font, text, this.widthA)
                        : List.of(ellipsize(this.font, text, this.widthA));
            }
            int lineHeight = this.font.getHeight() + 3;
            int count = Math.min(this.lines.size(), Math.max(1, this.heightA / lineHeight));
            for (int index = 0; index < count; index++) {
                String line = this.lines.get(index);
                if (index == count - 1 && count < this.lines.size()) {
                    line = ellipsize(this.font, line + "\u2026", this.widthA);
                }
                RenderUtil.drawString(this.font, this.xA, this.yA + index * lineHeight, line,
                        RenderUtil2.applyAlpha(this.color.get(), opacity));
            }
        }
    }

    public static int paragraph(CustomGuiScreen parent, String id, int x, int y, int width, String text, int color) {
        TrueTypeFont font = ResourceRegistry.JelloLightFont18;
        int height = wrap(font, text, width).size() * (font.getHeight() + 3);
        parent.addToList(new Label(parent, id, x, y, width, height, font, () -> text, () -> color, true));
        return height;
    }

    public static void label(CustomGuiScreen parent, String id, int x, int y, int width,
                             String text, TrueTypeFont font, int color) {
        parent.addToList(new Label(parent, id, x, y, width, font.getHeight() + 3,
                font, () -> text, () -> color, false));
    }

    public static class ActionButton extends Button {
        private final Supplier<String> title;
        private final BooleanSupplier enabled;

        public ActionButton(CustomGuiScreen parent, String id, int x, int y, int width, int height,
                            Supplier<String> title, boolean primary, BooleanSupplier enabled, Runnable action) {
            super(parent, id, x, y, width, height,
                    new ColorHelper(primary ? ACCENT : ClientAppChrome.FIELD,
                            primary ? ClientAppChrome.ACCENT_HOVER : ClientAppChrome.HOVER)
                            .setTextColor(primary ? 0xFFFFFFFF : TEXT),
                    "", ResourceRegistry.JelloLightFont18);
            this.title = title;
            this.enabled = enabled;
            this.field20586 = 7;
            this.setListening(false);
            this.onClick((button, mouseButton) -> {
                if (mouseButton == 0 && this.enabled.getAsBoolean()) action.run();
            });
        }

        @Override
        public void draw(float opacity) {
            boolean available = this.enabled.getAsBoolean();
            this.setText(ellipsize(this.font, this.title.get(), this.widthA - 12));
            super.draw(opacity * (available ? 1.0F : 0.4F));
        }
    }
}
