package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client;

import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import java.util.HashMap;
import java.util.Map;

/** Short reversible paint transitions; callers keep layout, clipping and hit boxes fixed. */
public final class ClientUiMotion {
    private final Map<String, Animation> transitions = new HashMap<>();

    public float value(String key, boolean active) {
        Animation animation = this.transitions.get(key);
        if (animation == null) {
            animation = new Animation(150, 150, active ? Animation.Direction.FORWARDS : Animation.Direction.BACKWARDS);
            animation.updateStartTime(active ? 1 : 0);
            this.transitions.put(key, animation);
        }
        animation.changeDirection(active ? Animation.Direction.FORWARDS : Animation.Direction.BACKWARDS);
        float p = animation.calcPercent();
        return p * p * (3 - 2 * p);
    }

    public static int color(int from, int to, float progress) {
        float p = Float.isFinite(progress) ? Math.max(0, Math.min(1, progress)) : 0;
        int result = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int a = from >>> shift & 255, b = to >>> shift & 255;
            result |= Math.round(a + (b - a) * p) << shift;
        }
        return result;
    }
}
