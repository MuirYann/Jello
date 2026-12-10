package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Per-target screen motion, shared by the blur, card and particle passes. */
public final class TargetHudMotion<T> {
    private static final float ENTER_SECONDS = 0.28F;
    private static final float EXIT_SECONDS = 0.22F;
    private static final float POSITION_RATE = 14.0F;

    private final Map<UUID, Entry<T>> entries = new LinkedHashMap<>();
    private List<Entry<T>> frame = List.of();

    public void update(Collection<TargetHudModel.Card<T>> cards, TargetHudLayout layout,
                       TargetHudStyle style, boolean multi, float elapsedSeconds) {
        float delta = Float.isFinite(elapsedSeconds) ? Math.max(0.0F, Math.min(0.1F, elapsedSeconds)) : 0.0F;
        float positionFactor = 1.0F - (float) Math.exp(-POSITION_RATE * delta);
        Set<UUID> current = new HashSet<>();
        List<Entry<T>> live = new ArrayList<>(cards.size());
        for (TargetHudModel.Card<T> card : cards) {
            current.add(card.id());
            float targetX = layout.x(card.slot(), 0);
            float targetY = layout.y(card.slot(), 0);
            Entry<T> entry = this.entries.get(card.id());
            if (entry == null) {
                entry = new Entry<>(card, targetX, targetY,
                        layout.columns() == 2 && card.slot() % 2 != 0 ? 1.0F : -1.0F);
                this.entries.put(card.id(), entry);
            }
            entry.card = card;
            entry.retiring = false;
            entry.baseX += (targetX - entry.baseX) * positionFactor;
            entry.baseY += (targetY - entry.baseY) * positionFactor;
            if (Math.abs(targetX - entry.baseX) < 0.01F) entry.baseX = targetX;
            if (Math.abs(targetY - entry.baseY) < 0.01F) entry.baseY = targetY;
            entry.alphaLimit = card.presence();
            entry.advance(multi, card.visible(), delta, style, layout.scale());
            live.add(entry);
        }

        List<Entry<T>> outgoing = new ArrayList<>();
        Iterator<Entry<T>> iterator = this.entries.values().iterator();
        while (iterator.hasNext()) {
            Entry<T> entry = iterator.next();
            if (current.contains(entry.card.id())) continue;
            // World resets call clear(); ordinary unloads/evictions may finish their visual exit.
            if (!multi) {
                iterator.remove();
                continue;
            }
            entry.retiring = true;
            entry.advance(true, false, delta, style, layout.scale());
            if (entry.progress <= 0.0F) {
                iterator.remove();
            } else {
                outgoing.add(entry);
            }
        }
        // Rapid replacements must not accumulate unbounded entity references or draw calls.
        while (outgoing.size() > TargetHudModel.MAX_TARGETS) {
            Entry<T> oldest = outgoing.remove(0);
            this.entries.remove(oldest.card.id());
        }
        outgoing.addAll(live);
        this.frame = Collections.unmodifiableList(outgoing);
    }

    /** Outgoing cards draw first so they cannot cover a newly assigned live slot. */
    public List<Entry<T>> entries() {
        return this.frame;
    }

    public Entry<T> entry(TargetHudModel.Card<T> card) {
        Entry<T> entry = this.entries.get(card.id());
        return entry != null && entry.card == card ? entry : null;
    }

    public void clear() {
        this.entries.clear();
        this.frame = List.of();
    }

    public static final class Entry<T> {
        private TargetHudModel.Card<T> card;
        private float baseX;
        private float baseY;
        private float progress;
        private float direction;
        private float alphaLimit;
        private float x;
        private float alpha;
        private float opacityOffset;
        private boolean hasMode;
        private boolean wasMulti;
        private boolean retiring;

        private Entry(TargetHudModel.Card<T> card, float x, float y, float direction) {
            this.card = card;
            this.baseX = x;
            this.baseY = y;
            this.direction = direction;
        }

        private void advance(boolean multi, boolean visible, float delta,
                             TargetHudStyle style, float scale) {
            if (this.hasMode && multi != this.wasMulti) {
                float baseline = multi ? smoothstep(this.progress) : this.alphaLimit;
                this.opacityOffset = this.alpha - baseline;
            }
            this.hasMode = true;
            this.wasMulti = multi;
            // A fading card must never brighten merely because its animation mode changed.
            if (visible || this.opacityOffset > 0.0F) {
                this.opacityOffset *= (float) Math.exp(-POSITION_RATE * delta);
            }
            float baseline;
            if (!multi) {
                this.progress = 1.0F;
                this.x = this.baseX;
                baseline = this.alphaLimit;
            } else {
                this.progress = visible ? Math.min(1.0F, this.progress + delta / ENTER_SECONDS)
                        : Math.max(0.0F, this.progress - delta / EXIT_SECONDS);
                float remaining = 1.0F - this.progress;
                this.x = this.baseX + this.direction * (style.width() + 12.0F) * scale
                        * remaining * remaining * remaining;
                baseline = smoothstep(this.progress);
            }
            this.alpha = Math.max(0.0F, Math.min(1.0F, baseline + this.opacityOffset));
        }

        private static float smoothstep(float value) {
            return value * value * (3.0F - 2.0F * value);
        }

        public TargetHudModel.Card<T> card() { return this.card; }
        public float x() { return this.x; }
        public float y() { return this.baseY; }
        public float presence() { return this.alpha; }
        public boolean retiring() { return this.retiring; }
    }
}
