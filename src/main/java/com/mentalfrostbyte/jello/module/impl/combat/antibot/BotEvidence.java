package com.mentalfrostbyte.jello.module.impl.combat.antibot;

/** LB CustomAntiBotMode.InvalidGround: positive evidence with recovery, never an age whitelist. */
public final class BotEvidence {
    private int invalidGround;

    public void movement(boolean onGround, boolean changedY) {
        if (onGround && changedY) {
            invalidGround = Math.min(100, invalidGround + 1);
        } else if (!onGround) {
            invalidGround /= 2;
        }
    }

    public boolean hasInvalidGround(int threshold) {
        return invalidGround >= Math.max(1, threshold);
    }

    public int violations() {
        return invalidGround;
    }
}
