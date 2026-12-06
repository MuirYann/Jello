package com.mentalfrostbyte.jello.module.impl.misc;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import net.minecraft.network.play.client.CChatMessagePacket;
import team.sdhq.eventBus.annotations.EventTarget;

public class ChatFilter extends Module {
    private final BooleanSetting miniblox;
    public ChatFilter() {
        super(ModuleCategory.MISC, "ChatFilter", "Bypasses chat filters");
        registerSetting(
                this.miniblox = new BooleanSetting("Miniblox mode", "\\ bypass mode", false)
        );
    }

    @EventTarget
    public void onSendPacket(EventSendPacket event) {
        if (!this.isEnabled() || !(event.packet instanceof CChatMessagePacket chatPacket) || chatPacket.message == null) {
            return;
        }

        String[] words = chatPacket.message.split(" ", -1);
        int nonEmptyWords = 0;
        for (String word : words) {
            if (!word.isEmpty()) {
                nonEmptyWords++;
            }
        }
        if (chatPacket.message.length() + nonEmptyWords > 100) {
            return;
        }

        StringBuilder modifiedMessage = new StringBuilder(chatPacket.message.length() + nonEmptyWords);
        boolean isCommand = false;
        for (int i = 0; i < words.length; i++) {
            if (i > 0) {
                modifiedMessage.append(' ');
            }
            String word = words[i];
            if (word.isEmpty()) {
                continue;
            }
            if (!word.startsWith("/")) {
                modifiedMessage.append(word.charAt(0)).append(miniblox.currentValue ? "\\" : "\uf8ff");
                if (word.length() > 1) {
                    modifiedMessage.append(word, 1, word.length());
                }
            } else {
                modifiedMessage.append(word);
                isCommand |= !word.equals("/r") && !word.equals("/msg");
            }
        }

        if (!isCommand) {
            chatPacket.message = modifiedMessage.toString();
        }
    }
}
