package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure state model for the Jello target HUD.  It deliberately has no game or
 * renderer dependencies; a renderer can turn the read-only cards into pixels.
 */
public final class TargetHudModel<T> {
    public static final int CARD_WIDTH = 180;
    public static final int CARD_HEIGHT = 47;
    public static final int PROGRESS_HEIGHT = 26;
    public static final int MAX_TARGETS = 6;

    private static final long KEEP_LAST_NANOS = 1_500_000_000L;
    private static final float PRESENCE_RATE = 6.0F;
    private static final float HEALTH_RATE = 14.0F;
    private static final float INTRO_RATE = 6.5F;
    private static final float SWITCH_INTRO_RATE = 2.8F;
    private static final float SHAKE_AMOUNT = 5.0F;
    private static final float SHAKE_DECAY_RATE = 6.0F;

    /** A renderer-facing snapshot of one candidate target. */
    public record Target<T>(UUID id, T entity, float health, float maxHealth, int extra,
                            boolean active, boolean retainable, boolean preview) {
    }

    private final LinkedHashMap<UUID, Card<T>> cards = new LinkedHashMap<>();
    private boolean hasClock;
    private long rawClock;
    private long clock;
    private UUID primaryId;

    /** Returns the elapsed frame time, with the first frame at 16 ms. */
    public float update(List<Target<T>> snapshots, boolean multi, boolean keepLast, long nowNanos) {
        float delta = this.advanceClock(nowNanos);
        List<Sample<T>> ordered = this.dedupe(snapshots);
        Set<UUID> presentIds = new LinkedHashSet<>();
        for (Sample<T> sample : ordered) {
            presentIds.add(sample.id);
        }

        if (!multi) {
            this.updateSingle(ordered, keepLast, delta, presentIds);
        } else {
            this.updateMulti(ordered, keepLast, delta, presentIds);
        }
        this.orderCards(ordered);
        return delta;
    }

    /** A read-only view; cards themselves expose only read-only getters. */
    public Collection<Card<T>> cards() {
        return Collections.unmodifiableCollection(new ArrayList<>(this.cards.values()));
    }

    public boolean contains(Card<T> card) {
        return this.cards.containsValue(card);
    }

    /** Drops all cards and resets the monotonic clock. */
    public void clear() {
        this.cards.clear();
        this.hasClock = false;
        this.rawClock = 0L;
        this.clock = 0L;
        this.primaryId = null;
    }

    private void updateSingle(List<Sample<T>> ordered, boolean keepLast, float delta,
                              Set<UUID> presentIds) {
        Sample<T> active = null;
        for (Sample<T> sample : ordered) {
            if (sample.active) {
                active = sample;
                break;
            }
        }

        Card<T> primary = this.primary();
        if (active != null) {
            this.primaryId = active.id;
            Card<T> existing = this.cards.get(active.id);
            if (primary != null && !primary.id.equals(active.id)) {
                // A single-target switch is a text/identity change, not an alpha blink.
                // Carry only the old primary's presence; all health/damage/intro state is new.
                float inheritedPresence = primary.presence;
                this.cards.clear();
                Card<T> replacement = this.newCard(active, 0, true);
                replacement.presence = inheritedPresence;
                this.cards.put(active.id, replacement);
            } else if (existing != null) {
                this.removeAllExcept(existing);
                existing.slot = 0;
                this.apply(existing, active, true);
            } else if (primary != null) {
                float inheritedPresence = primary.presence;
                this.cards.clear();
                Card<T> replacement = this.newCard(active, 0, true);
                replacement.presence = inheritedPresence;
                this.cards.put(active.id, replacement);
            } else {
                this.removeAllExcept(null);
                Card<T> created = this.newCard(active, 0, true);
                this.cards.put(active.id, created);
            }
        } else if (primary != null && presentIds.contains(primary.id)) {
            // No active target: only the latest primary may be kept, and only when the
            // caller explicitly supplied its inactive snapshot.
            this.removeAllExcept(primary);
            Sample<T> retained = this.find(ordered, primary.id);
            this.apply(primary, retained, false);
        } else {
            // Missing from the snapshot means unloaded/world-invalid, not keep-last.
            this.cards.clear();
        }

        this.animateAndExpire(keepLast, delta);
    }

    private void updateMulti(List<Sample<T>> ordered, boolean keepLast, float delta,
                             Set<UUID> presentIds) {
        // A missing snapshot is an invalid/unloaded entity and is deleted immediately.
        this.cards.entrySet().removeIf(entry -> !presentIds.contains(entry.getKey()));
        Set<UUID> activeIds = new LinkedHashSet<>();
        for (Sample<T> sample : ordered) {
            if (sample.active) {
                activeIds.add(sample.id);
            }
        }
        if (!activeIds.isEmpty()) {
            this.primaryId = ordered.stream().filter(sample -> sample.active)
                    .findFirst().map(sample -> sample.id).orElse(this.primaryId);
        }
        // Protect existing active cards while allocating new active cards.  Only cards
        // absent from this frame's active UUID set become eviction candidates.
        for (Card<T> card : this.cards.values()) {
            if (!activeIds.contains(card.id)) {
                card.active = false;
                card.damaged = false;
            }
        }

        // Active samples are first (dedupe() guarantees this order).  New active targets
        // may evict only an old inactive card; active cards are never displaced.
        for (Sample<T> sample : ordered) {
            if (!sample.active) {
                continue;
            }
            Card<T> card = this.cards.get(sample.id);
            if (card == null) {
                if (this.cards.size() >= MAX_TARGETS) {
                    Card<T> evicted = this.oldestInactive();
                    if (evicted == null) {
                        continue;
                    }
                    this.cards.remove(evicted.id);
                }
                card = this.newCard(sample, this.freeSlot(), true);
                this.cards.put(sample.id, card);
            } else {
                this.apply(card, sample, true);
            }
            card.active = true;
            card.lastSeen = this.clock;
        }

        // Inactive snapshots update an existing card but never create a new one.
        for (Sample<T> sample : ordered) {
            if (sample.active) {
                continue;
            }
            Card<T> card = this.cards.get(sample.id);
            if (card != null) {
                this.apply(card, sample, false);
            }
        }
        this.animateAndExpire(keepLast, delta);
    }

    private void animateAndExpire(boolean keepLast, float delta) {
        Iterator<Map.Entry<UUID, Card<T>>> iterator = this.cards.entrySet().iterator();
        while (iterator.hasNext()) {
            Card<T> card = iterator.next().getValue();
            boolean visible = card.active || (card.retainable && keepLast
                    && this.age(card.lastSeen) < KEEP_LAST_NANOS);
            card.visible = visible;
            card.presence = approach(card.presence, visible ? 1.0F : 0.0F, delta * PRESENCE_RATE);
            card.smoothRatio = approach(card.smoothRatio, ratio(card.health, card.maxHealth),
                    delta * HEALTH_RATE);
            card.intro = Math.min(1.0F, card.intro + delta * INTRO_RATE);
            card.switchIntro = Math.min(1.0F, card.switchIntro + delta * SWITCH_INTRO_RATE);
            card.shake *= Math.max(0.0F, 1.0F - delta * SHAKE_DECAY_RATE);
            if (!visible && card.presence <= 0.02F) {
                iterator.remove();
            }
        }
    }

    private Card<T> primary() {
        if (this.primaryId != null) {
            Card<T> remembered = this.cards.get(this.primaryId);
            if (remembered != null) {
                return remembered;
            }
        }
        Card<T> slotZero = null;
        for (Card<T> card : this.cards.values()) {
            if (card.slot == 0) {
                slotZero = card;
                break;
            }
        }
        return slotZero != null ? slotZero : this.cards.values().stream().findFirst().orElse(null);
    }

    private void removeAllExcept(Card<T> keep) {
        Iterator<Map.Entry<UUID, Card<T>>> iterator = this.cards.entrySet().iterator();
        while (iterator.hasNext()) {
            Card<T> card = iterator.next().getValue();
            if (card != keep) {
                iterator.remove();
            }
        }
    }

    private void orderCards(List<Sample<T>> ordered) {
        List<Card<T>> result = new ArrayList<>(this.cards.size());
        Set<UUID> added = new LinkedHashSet<>();
        for (Sample<T> sample : ordered) {
            Card<T> card = this.cards.get(sample.id);
            if (sample.active && card != null && card.active && added.add(card.id)) {
                result.add(card);
            }
        }
        for (Card<T> card : this.cards.values()) {
            if (added.add(card.id)) {
                result.add(card);
            }
        }
        this.cards.clear();
        for (Card<T> card : result) {
            this.cards.put(card.id, card);
        }
    }

    private Sample<T> find(List<Sample<T>> samples, UUID id) {
        for (Sample<T> sample : samples) {
            if (sample.id.equals(id)) {
                return sample;
            }
        }
        return null;
    }

    private void apply(Card<T> card, Sample<T> sample, boolean active) {
        if (sample == null) {
            return;
        }
        boolean replaced = card.entity != sample.entity;
        float previousHealth = card.health;
        if (replaced) {
            card.entity = sample.entity;
            card.health = sample.health;
            card.maxHealth = sample.maxHealth;
            card.smoothRatio = ratio(sample.health, sample.maxHealth);
            card.damaged = false;
            card.intro = 0.0F;
            card.switchIntro = 0.0F;
            card.shake = 0.0F;
        } else {
            card.damaged = active && !sample.preview && sample.health < previousHealth - 0.1F;
            if (card.damaged) {
                card.shake = SHAKE_AMOUNT;
            }
            card.health = sample.health;
            card.maxHealth = sample.maxHealth;
        }
        card.id = sample.id;
        card.extra = sample.extra;
        card.active = active;
        card.retainable = sample.retainable;
        if (active) {
            card.lastSeen = this.clock;
        }
    }

    private Card<T> newCard(Sample<T> sample, int slot, boolean active) {
        Card<T> card = new Card<>();
        card.id = sample.id;
        card.entity = sample.entity;
        card.slot = slot;
        card.health = sample.health;
        card.maxHealth = sample.maxHealth;
        card.extra = sample.extra;
        card.active = active;
        card.retainable = sample.retainable;
        card.smoothRatio = ratio(sample.health, sample.maxHealth);
        card.lastSeen = this.clock;
        return card;
    }

    private Card<T> oldestInactive() {
        Card<T> result = null;
        for (Card<T> card : this.cards.values()) {
            if (!card.active && (result == null || card.lastSeen < result.lastSeen)) {
                result = card;
            }
        }
        return result;
    }

    private int freeSlot() {
        for (int slot = 0; slot < MAX_TARGETS; slot++) {
            boolean used = false;
            for (Card<T> card : this.cards.values()) {
                if (card.slot == slot) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                return slot;
            }
        }
        return MAX_TARGETS - 1;
    }

    private List<Sample<T>> dedupe(List<Target<T>> snapshots) {
        LinkedHashMap<UUID, Sample<T>> active = new LinkedHashMap<>();
        LinkedHashMap<UUID, Sample<T>> inactive = new LinkedHashMap<>();
        if (snapshots != null) {
            for (Target<T> target : snapshots) {
                if (target == null || target.id() == null) {
                    continue;
                }
                Sample<T> sample = sanitize(target);
                if (sample.active) {
                    active.putIfAbsent(sample.id, sample);
                    inactive.remove(sample.id);
                } else if (!active.containsKey(sample.id)) {
                    inactive.putIfAbsent(sample.id, sample);
                }
            }
        }
        List<Sample<T>> result = new ArrayList<>(active.size() + inactive.size());
        result.addAll(active.values());
        result.addAll(inactive.values());
        return result;
    }

    private Sample<T> sanitize(Target<T> target) {
        float max = finitePositive(target.maxHealth()) ? target.maxHealth() : 1.0F;
        float health = Float.isFinite(target.health()) ? target.health() : 0.0F;
        health = Math.max(0.0F, Math.min(max, health));
        int extra = Math.max(0, Math.min(PROGRESS_HEIGHT, target.extra()));
        return new Sample<>(target.id(), target.entity(), health, max, extra,
                target.active(), target.retainable(), target.preview());
    }

    private float advanceClock(long nowNanos) {
        if (!this.hasClock) {
            this.hasClock = true;
            this.rawClock = nowNanos;
            this.clock = 0L;
            return 0.016F;
        }
        long difference = nowNanos - this.rawClock;
        this.rawClock = nowNanos;
        if (difference <= 0L) {
            return 0.0F;
        }
        if (Long.MAX_VALUE - this.clock < difference) {
            this.clock = Long.MAX_VALUE;
        } else {
            this.clock += difference;
        }
        return difference >= 100_000_000L ? 0.1F : (float) (difference / 1_000_000_000.0D);
    }

    private long age(long then) {
        return this.clock >= then ? this.clock - then : 0L;
    }

    private static boolean finitePositive(float value) {
        return Float.isFinite(value) && value > 0.0F;
    }

    private static float ratio(float health, float maxHealth) {
        if (!Float.isFinite(health) || !Float.isFinite(maxHealth) || maxHealth <= 0.0F) {
            return 0.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, health / maxHealth));
    }

    private static float approach(float current, float target, float amount) {
        if (!Float.isFinite(current)) {
            current = target;
        }
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return Math.max(0.0F, Math.min(1.0F, current));
        }
        float factor = 1.0F - (float) Math.exp(-amount);
        return current + (target - current) * Math.min(1.0F, factor);
    }

    private static final class Sample<T> {
        private final UUID id;
        private final T entity;
        private final float health;
        private final float maxHealth;
        private final int extra;
        private final boolean active;
        private final boolean retainable;
        private final boolean preview;

        private Sample(UUID id, T entity, float health, float maxHealth, int extra,
                       boolean active, boolean retainable, boolean preview) {
            this.id = id;
            this.entity = entity;
            this.health = health;
            this.maxHealth = maxHealth;
            this.extra = extra;
            this.active = active;
            this.retainable = retainable;
            this.preview = preview;
        }
    }

    public static final class Card<T> {
        private UUID id;
        private T entity;
        private int slot;
        private float health;
        private float maxHealth;
        private int extra;
        private float presence;
        private float smoothRatio;
        private float intro;
        private float switchIntro;
        private float shake;
        private boolean damaged;
        private boolean active;
        private boolean retainable;
        private boolean visible;
        private long lastSeen;

        private Card() {
        }

        public UUID id() {
            return this.id;
        }

        public T entity() {
            return this.entity;
        }

        public int slot() {
            return this.slot;
        }

        public float health() {
            return this.health;
        }

        public float maxHealth() {
            return this.maxHealth;
        }

        public int extra() {
            return this.extra;
        }

        public float presence() {
            return this.presence;
        }

        public float smoothRatio() {
            return this.smoothRatio;
        }

        public float intro() {
            return this.intro;
        }

        public float switchIntro() {
            return this.switchIntro;
        }

        public float shake() {
            return this.shake;
        }

        public boolean visible() {
            return this.visible;
        }

        public boolean damaged() {
            return this.damaged;
        }
    }
}
