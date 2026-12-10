package com.mentalfrostbyte.jello.managers.util.chat;

/** Immutable message delivered by the IRC service or by a client notification. */
public record ChatMessage(
        long id,
        ChatChannel channel,
        String conversation,
        String sender,
        String text,
        long timestamp,
        boolean outgoing
) {
    public ChatMessage {
        if (id < 0) {
            throw new IllegalArgumentException("id must not be negative");
        }
        if (channel == null) {
            throw new NullPointerException("channel");
        }
        conversation = conversation == null ? "" : conversation;
        sender = sender == null ? "" : sender;
        text = text == null ? "" : text;
        if (timestamp < 0) {
            throw new IllegalArgumentException("timestamp must not be negative");
        }
    }
}
