package com.mentalfrostbyte.jello.util.client.chat;

import com.mentalfrostbyte.jello.managers.util.chat.ChatChannel;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import net.minecraft.client.gui.AbstractGui;
import net.minecraft.client.gui.FontRenderer;

import java.util.ArrayList;
import java.util.List;

/** HUD renderer/hit tester for the five chat category chips. */
public final class ChatFilterBar {
    private static final int CHIP_HEIGHT = 14;
    private static final int GAP = 3;
    private static final int TOP_GAP = 4;
    private static final ChatChannel[] CHANNELS = {
            ChatChannel.VANILLA, ChatChannel.WORLD, ChatChannel.PARTY, ChatChannel.FRIENDS, ChatChannel.CLIENT
    };

    private ChatFilterBar() {
    }

    public static List<Bounds> layout(FontRenderer font, int x, int inputTop, float scale) {
        List<Bounds> bounds = new ArrayList<>(CHANNELS.length);
        int top = inputTop - TOP_GAP - CHIP_HEIGHT;
        int currentX = x;
        for (ChatChannel channel : CHANNELS) {
            String label = ("[x] " + channel.displayName());
            int width = Math.max(48, font.getStringWidth(label) + 12);
            bounds.add(new Bounds(channel, currentX, top, width, CHIP_HEIGHT));
            currentX += width + GAP;
        }
        return bounds;
    }

    public static boolean handleClick(ChatFilterState state, double mouseX, double mouseY, int button,
                                      FontRenderer font, int x, int inputTop, float scale) {
        if (button != 0 && button != 1) {
            return false;
        }
        for (Bounds bounds : layout(font, x, inputTop, scale)) {
            if (bounds.contains(mouseX, mouseY)) {
                if (button == 0) {
                    state.select(bounds.channel());
                } else {
                    state.toggleShown(bounds.channel());
                }
                return true;
            }
        }
        return false;
    }

    public static void render(MatrixStack matrix, FontRenderer font, ChatFilterState state, int mouseX, int mouseY,
                              int x, int inputTop, boolean blurEnabled) {
        for (Bounds bounds : layout(font, x, inputTop, 1.0F)) {
            boolean selected = state.selected() == bounds.channel();
            boolean shown = state.isShown(bounds.channel());
            boolean hovered = bounds.contains(mouseX, mouseY);
            AbstractGui.fill(matrix, bounds.x(), bounds.y(), bounds.x() + bounds.width(), bounds.y() + bounds.height(),
                    0xAA15191F);
            if (blurEnabled) {
                RenderUtil.drawSampledBlur(matrix, bounds.x(), bounds.y(), bounds.width(), bounds.height());
            }
            AbstractGui.fill(matrix, bounds.x(), bounds.y(), bounds.x() + bounds.width(), bounds.y() + bounds.height(),
                    selected ? 0x993E86C5 : (hovered ? 0x88303944 : 0x66000000));
            String marker = shown ? "[x] " : "[ ] ";
            String label = marker + bounds.channel().displayName();
            int color = shown ? (selected ? 0xFFFFFF : 0xD8E4F0) : 0xFF777777;
            font.drawStringWithShadow(matrix, label, bounds.x() + 6, bounds.y() + 3, color);
        }
    }

    public static ChatChannel hoveredChannel(FontRenderer font, int mouseX, int mouseY, int x, int inputTop) {
        for (Bounds bounds : layout(font, x, inputTop, 1.0F)) {
            if (bounds.contains(mouseX, mouseY)) {
                return bounds.channel();
            }
        }
        return null;
    }

    public static String tooltip(ChatFilterState state, ChatChannel channel) {
        String label = channel == ChatChannel.VANILLA ? "Vanilla (原版内容)" : channel.displayName();
        return "左键：查看 " + label + " | 右键："
                + (state.isShown(channel) ? "隐藏分类" : "显示分类");
    }

    public static final class Bounds {
        private final ChatChannel channel;
        private final int x;
        private final int y;
        private final int width;
        private final int height;

        public Bounds(ChatChannel channel, int x, int y, int width, int height) {
            this.channel = channel;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        public ChatChannel channel() { return channel; }
        public int x() { return x; }
        public int y() { return y; }
        public int width() { return width; }
        public int height() { return height; }
        public boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }
}
