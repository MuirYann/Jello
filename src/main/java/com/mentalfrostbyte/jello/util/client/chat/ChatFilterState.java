package com.mentalfrostbyte.jello.util.client.chat;

import com.mentalfrostbyte.jello.managers.util.chat.ChatChannel;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

/** Pure state for the in-game chat category bar. Does not depend on Minecraft or OpenGL. */
public final class ChatFilterState {
    private final Map<ChatChannel, Boolean> shown = new EnumMap<>(ChatChannel.class);
    private ChatChannel selected = ChatChannel.VANILLA;
    private boolean guiEnabled;

    public ChatFilterState() {
        for (ChatChannel channel : ChatChannel.values()) {
            shown.put(channel, Boolean.TRUE);
        }
    }

    public ChatChannel selected() {
        return selected;
    }

    public void select(ChatChannel channel) {
        if (channel == null) {
            return;
        }
        selected = channel;
        shown.put(channel, Boolean.TRUE);
    }

    public void toggleShown(ChatChannel channel) {
        if (channel == null || channel == ChatChannel.VANILLA && !guiEnabled) {
            return;
        }
        shown.put(channel, !isShown(channel));
    }

    public boolean isShown(ChatChannel channel) {
        return channel != null && Boolean.TRUE.equals(shown.get(channel));
    }

    /** Whether a line belongs in the current single-category view. */
    public boolean displays(ChatChannel channel) {
        if (channel == null) {
            return false;
        }
        if (!guiEnabled) {
            return channel == ChatChannel.VANILLA;
        }
        return channel == selected && isShown(channel);
    }

    public boolean isGuiEnabled() {
        return guiEnabled;
    }

    public void setGuiEnabled(boolean enabled) {
        guiEnabled = enabled;
        if (!enabled) {
            selected = ChatChannel.VANILLA;
        }
    }

    public EnumSet<ChatChannel> shownChannels() {
        EnumSet<ChatChannel> result = EnumSet.noneOf(ChatChannel.class);
        for (ChatChannel channel : ChatChannel.values()) {
            if (isShown(channel)) {
                result.add(channel);
            }
        }
        return result;
    }
}
