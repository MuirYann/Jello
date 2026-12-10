package com.mentalfrostbyte.jello.managers.util.chat;

/** Classification shared by the window and the independently filtered game HUD. */
public enum ChatChannel {
    VANILLA("Vanilla"), WORLD("World"), PARTY("Party"), FRIENDS("Friends"), CLIENT("Client");

    private final String displayName;

    ChatChannel(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
