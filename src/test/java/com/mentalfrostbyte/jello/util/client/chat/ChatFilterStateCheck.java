package com.mentalfrostbyte.jello.util.client.chat;

import com.mentalfrostbyte.jello.managers.util.chat.ChatChannel;

/** Standalone category state checks; no Minecraft or OpenGL initialization. */
public final class ChatFilterStateCheck {
    private static int assertions;

    public static void main(String[] args) {
        ChatFilterState state = new ChatFilterState();
        check(state.selected() == ChatChannel.VANILLA, "Vanilla is initial selection");
        check(state.displays(ChatChannel.VANILLA), "disabled feature shows Vanilla");
        check(!state.displays(ChatChannel.WORLD), "disabled feature hides custom channels");
        state.toggleShown(ChatChannel.WORLD);
        check(!state.displays(ChatChannel.WORLD), "disabled feature still renders Vanilla only");

        state.setGuiEnabled(true);
        state.select(ChatChannel.WORLD);
        check(state.displays(ChatChannel.WORLD), "select opens its category");
        check(!state.displays(ChatChannel.PARTY), "selection is an independent category view");
        state.toggleShown(ChatChannel.WORLD);
        check(!state.displays(ChatChannel.WORLD), "hidden selected category shows no messages");
        state.select(ChatChannel.WORLD);
        check(state.displays(ChatChannel.WORLD), "selecting a hidden category makes it visible");

        state.select(ChatChannel.FRIENDS);
        state.toggleShown(ChatChannel.CLIENT);
        check(state.isShown(ChatChannel.FRIENDS), "toggling another category preserves current category");
        check(!state.isShown(ChatChannel.CLIENT), "right-click visibility is per category");

        state.setGuiEnabled(false);
        check(state.selected() == ChatChannel.VANILLA, "disabling resets selection to Vanilla");
        check(state.displays(ChatChannel.VANILLA), "disabling restores Vanilla history");
        check(!state.displays(ChatChannel.FRIENDS), "disabling is Vanilla-only");
        state.setGuiEnabled(true);
        check(state.selected() == ChatChannel.VANILLA, "re-enabling begins at Vanilla");
        check(!state.isShown(ChatChannel.CLIENT), "custom visibility preference is retained");
        check(state.displays(ChatChannel.VANILLA), "re-enabled Vanilla view is visible");
        System.out.println("PASSED: " + assertions + " chat filter state assertions");
    }

    private static void check(boolean condition, String message) {
        ++assertions;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
