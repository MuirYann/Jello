package com.mentalfrostbyte.jello.util.game.combat;

import net.minecraft.entity.LivingEntity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Client-side mirror of the vanilla damage-tick ledger.
 *
 * <p>1.16.5 ({@code LivingEntity#attackEntityFrom}) only applies the <em>increase</em> of damage while
 * {@code hurtResistantTime > 10}, and resets the window to 20 ticks otherwise. The client cannot read
 * {@code lastDamage}, so every explosion the cheat itself triggers is recorded here, which lets a crystal aura
 * decide whether a second crystal inside the same window would actually land.</p>
 */
public final class DamageLedger {

    /** 10 ticks of the 20 tick window, in milliseconds. */
    private static final long WINDOW = 500L;
    /** Entries older than the full 20 tick window are irrelevant. */
    private static final long EXPIRE = 1000L;

    private static final Map<Integer, Entry> ENTRIES = new HashMap<Integer, Entry>();

    private DamageLedger() {
    }

    private static final class Entry {
        private float damage;
        private long time;
    }

    /** Call when an explosion actually damages {@code entity} (i.e. right after breaking a crystal). */
    public static void record(LivingEntity entity, float damage) {
        if (entity == null) {
            return;
        }
        Entry entry = new Entry();
        entry.damage = damage;
        entry.time = System.currentTimeMillis();
        ENTRIES.put(entity.getEntityId(), entry);
    }

    /**
     * Amount the server would really subtract from the health bar if a hit of {@code damage} arrives now.
     * Returns 0 when the window swallows it, otherwise the increase over the recorded hit.
     */
    public static float effectiveIncoming(LivingEntity entity, float damage) {
        if (entity == null) {
            return damage;
        }
        Entry entry = ENTRIES.get(entity.getEntityId());
        if (entry == null) {
            return damage;
        }
        long elapsed = System.currentTimeMillis() - entry.time;
        if (elapsed > WINDOW) {
            return damage;
        }
        if (damage <= entry.damage) {
            return 0.0F;
        }
        return damage - entry.damage;
    }

    public static boolean isWindowed(LivingEntity entity) {
        Entry entry = ENTRIES.get(entity.getEntityId());
        return entry != null && System.currentTimeMillis() - entry.time <= WINDOW;
    }

    public static float lastDamage(LivingEntity entity) {
        Entry entry = ENTRIES.get(entity.getEntityId());
        return entry == null ? 0.0F : entry.damage;
    }

    /** Drops stale entries; call it once per tick from any always-on module. */
    public static void tick() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<Integer, Entry>> iterator = ENTRIES.entrySet().iterator();
        while (iterator.hasNext()) {
            if (now - iterator.next().getValue().time > EXPIRE) {
                iterator.remove();
            }
        }
    }

    public static void clear() {
        ENTRIES.clear();
    }
}
