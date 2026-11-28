package com.mentalfrostbyte.jello.util.system.other;

public final class ImeGuard {
    private static final long ENTER_WINDOW_MS = 260L;
    private static volatile long lastCjkCommit;

    private ImeGuard() {
    }

    public static void onChar(int codePoint) {
        if (isCjk(codePoint)) {
            lastCjkCommit = System.currentTimeMillis();
        }
    }

    public static boolean isCjk(int codePoint) {
        return codePoint >= 0x2E80 && codePoint <= 0x9FFF
                || codePoint >= 0xF900 && codePoint <= 0xFAFF
                || codePoint >= 0xFF00 && codePoint <= 0xFFEF
                || codePoint >= 0x20000 && codePoint <= 0x2FA1F;
    }

    public static boolean isEnter(int key) {
        return key == 257 || key == 335;
    }

    public static boolean shouldSwallowEnter(int key) {
        if (!isEnter(key)) {
            return false;
        }

        if (System.currentTimeMillis() - lastCjkCommit < ENTER_WINDOW_MS) {
            lastCjkCommit = 0L;
            return true;
        }

        return false;
    }
}
