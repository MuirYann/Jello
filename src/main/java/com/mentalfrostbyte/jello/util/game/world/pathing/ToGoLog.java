package com.mentalfrostbyte.jello.util.game.world.pathing;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.impl.others.ChatUtil;
import net.minecraft.client.Minecraft;





public final class ToGoLog {
    private static boolean enabled = true;

    private ToGoLog() {
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (value) {
            info("logging enabled");
        } else {
            Client.logger.info("[ToGo] logging disabled");
        }
    }

    public static void toggle() {
        setEnabled(!enabled);
    }

    public static void info(String message) {
        if (!enabled) {
            return;
        }
        Client.logger.info("[ToGo] " + message);
        if (Minecraft.getInstance().player != null) {
            ChatUtil.printMessage("\u00a7b[ToGo]\u00a7r " + message);
        }
    }

    public static void warn(String message) {
        if (!enabled) {
            return;
        }
        Client.logger.warn("[ToGo] " + message);
        if (Minecraft.getInstance().player != null) {
            ChatUtil.printMessage("\u00a7e[ToGo]\u00a7r " + message);
        }
    }
}
