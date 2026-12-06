package com.mentalfrostbyte.jello.module.impl.misc;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import net.minecraft.network.play.server.SChatPacket;
import java.util.Locale;
import team.sdhq.eventBus.annotations.EventTarget;

public class ChatCleaner extends Module {
    public ChatCleaner() {
        super(ModuleCategory.MISC, "ChatCleaner", "Cleans chat in atempt to avoid spam on anarchy servers");
    }

    @EventTarget
    public void onReceive(EventReceivePacket event) {
        if (isEnabled()) {
            if (event.packet instanceof SChatPacket packet) {
                if (isSpam(cleanChatMessage(packet.getChatComponent().getString()))) {
                    event.cancelled = true;
                }
            }
        }
    }

    public String cleanChatMessage(String message) {
        if (message == null) {
            return "";
        }
        String body = message.startsWith("<")
                ? message.replaceFirst("^<[^>]*>\\s*", "")
                : message.replaceFirst("^[^:]*:\\s*", "");
        return body.toLowerCase(Locale.ROOT);
    }

    public boolean isSpam(String input) {
        if (input == null || input.isEmpty()) {
            return false;
        }

        String normalized = input.toLowerCase(Locale.ROOT);
        String[] spamKeywords = {
                "> ", "http://", "https://", "discord.gg", "www.", "ʳᵘˢʰᵉʳʰᵃᶜᵏ", "♿", "/ignore", "#teamrusher",
                "default message", "wwe", "future", "iknowimez", "lol get gud"
        };

        String[] spamPhrases = {
                ": [", "] [", "!", "tps: ", "hey, ", "hello, ", "farewell, ", "howdy, ", "good evening, ",
                "good bye, ", "bye, ", "later, ", "see you next time, ", "see you later, ",
                "welcome to 2b2t.org, ", "greetings, ", "catch ya later, ", "good to see you, ",
                "hope you had a good time, ", "aww, it's you ", "well, it was nice to have you here, ",
                "bye, bye ", "i just "
        };

        for (String keyword : spamKeywords) {
            if (normalized.contains(keyword)) {
                return true;
            }
        }

        for (String phrase : spamPhrases) {
            if (normalized.startsWith(phrase) && normalized.endsWith(".")) {
                return true;
            }
        }

        return false;
    }
}
