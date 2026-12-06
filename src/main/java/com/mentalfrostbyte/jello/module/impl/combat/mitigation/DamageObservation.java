package com.mentalfrostbyte.jello.module.impl.combat.mitigation;

/** A bounded observation of a real health/absorption decrease; missing updates never mean zero damage. */
public final class DamageObservation {
    private final long startedAt;
    private final float before;
    private final float expected;
    private boolean consumed;

    public DamageObservation(long startedAt, float before, float expected) {
        this.startedAt = startedAt;
        this.before = before;
        this.expected = expected;
    }

    public Float observe(long now, float current) {
        if (isFinished(now) || !Float.isFinite(current) || expected <= 0.0F) return null;
        if (current > before + 0.001F) {
            // Healing makes the attack's individual contribution unknowable.
            consumed = true;
            return null;
        }
        float damage = before - current;
        if (damage <= 0.001F) return null;
        consumed = true;
        return damage;
    }

    public boolean isFinished(long now) {
        return consumed || now - startedAt < 0L || now - startedAt > 750_000_000L;
    }

    public float expected() { return expected; }
}
