package com.mentalfrostbyte.jello.util.game.combat;

import net.minecraft.entity.LivingEntity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;









public final class DamageLedger {


    private static final long WINDOW = 500L;

    private static final long EXPIRE = 1000L;

    private static final Map<Integer, Entry> ENTRIES = new HashMap<Integer, Entry>();

    private DamageLedger() {
    }

    private static final class Entry {
        private float damage;
        private long time;
    }


    public static void record(LivingEntity entity, float damage) {
        if (entity == null) {
            return;
        }
        Entry entry = new Entry();
        entry.damage = damage;
        entry.time = System.currentTimeMillis();
        ENTRIES.put(entity.getEntityId(), entry);
    }

    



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
