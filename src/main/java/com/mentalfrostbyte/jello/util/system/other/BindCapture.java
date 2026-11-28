package com.mentalfrostbyte.jello.util.system.other;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;

public final class BindCapture {
    private static Module target;
    private static long started;

    private BindCapture() {
    }

    public static void begin(Module module) {
        target = module;
        started = System.currentTimeMillis();
    }

    public static boolean isCapturing(Module module) {
        return module != null && target == module;
    }

    public static boolean isActive() {
        return target != null;
    }

    public static void cancel() {
        target = null;
    }

    public static int mouseCode(int glfwButton) {
        return -100 - glfwButton;
    }

    public static boolean accept(int key) {
        if (target == null) {
            return false;
        }

        if (System.currentTimeMillis() - started < 180L) {
            return true;
        }

        if (key == 256) {
            target = null;
            return true;
        }

        Client.getInstance().moduleManager.getKeyManager().method13725(key, target);
        Client.getInstance().saveClientData();
        target = null;
        return true;
    }
}
