package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Standalone regression checks; run with {@code java ...TargetHudModelCheck}. */
public final class TargetHudModelCheck {
    private static final long STEP = 16_000_000L;

    private TargetHudModelCheck() {
    }

    public static void main(String[] args) {
        checkModelIdentityHealthAndDamage();
        checkDamageShakeAndPreview();
        checkDedupeAndSlots();
        checkProtectedActiveEviction();
        checkKeepLastAndInvalidation();
        checkSingleSwitchAndModeTransitions();
        checkReplacementAndSmoothing();
        checkClockAndSanitization();
        checkLayouts();
        System.out.println("TargetHudModelCheck: all checks passed");
    }

    private static void checkModelIdentityHealthAndDamage() {
        TargetHudModel<String> model = new TargetHudModel<>();
        List<TargetHudModel.Target<String>> six = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            six.add(target(i, ("entity-" + i).intern(), 20.0F - i, 20.0F, 0, true, true, false));
        }
        eq(0.016F, model.update(six, true, true, 0L), 0.000001F, "first delta");
        eq(6, model.cards().size(), "six independent cards");
        for (int i = 0; i < 120; i++) {
            model.update(six, true, true, (i + 1L) * STEP);
        }
        List<TargetHudModel.Target<String>> changed = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            float health = i == 2 ? 10.0F : 20.0F - i;
            changed.add(target(i, ("entity-" + i).intern(), health, 20.0F, i == 2 ? 26 : i,
                    i != 5, i != 5, false));
        }
        model.update(changed, true, true, 121L * STEP);
        for (TargetHudModel.Card<String> card : model.cards()) {
            int id = id(card.id());
            eq(id == 2 ? 10.0F : 20.0F - id, card.health(), 0.0001F, "independent health");
            eq(id == 2, card.damaged(), "damage belongs only to changed active card");
        }
        check(find(model.cards(), 5).presence() < find(model.cards(), 0).presence(),
                "inactive retained card has independent presence");
        eq(26, find(model.cards(), 2).extra(), "extra is independently sanitized per card");
        check(model.contains(find(model.cards(), 2)), "contains current card");
        TargetHudModel.Card<String> removed = find(model.cards(), 5);
        model.update(List.of(), true, true, 122L * STEP);
        check(!model.contains(removed), "missing UUID is immediately unloaded");
        eq(0, model.cards().size(), "missing snapshots clear all cards");
    }

    private static void checkDamageShakeAndPreview() {
        TargetHudModel<String> model = new TargetHudModel<>();
        TargetHudModel.Target<String> healthy = target(7, "damage", 20.0F, 20.0F, 0, true, true, false);
        model.update(List.of(healthy), false, true, 0L);
        for (int i = 1; i <= 100; i++) {
            model.update(List.of(healthy), false, true, i * STEP);
        }

        TargetHudModel.Card<String> card = find(model.cards(), 7);
        model.update(List.of(target(7, "damage", 12.0F, 20.0F, 0, true, true, false)),
                false, true, 101L * STEP);
        check(card.damaged(), "active health loss is reported as damage");
        check(card.shake() > 4.0F && card.shake() <= 5.0F,
                "damage starts the legacy five-pixel shake");
        float impactShake = card.shake();
        model.update(List.of(target(7, "damage", 12.0F, 20.0F, 0, true, true, false)),
                false, true, 102L * STEP);
        check(!card.damaged(), "damage flag lasts for the health-change frame");
        check(card.shake() > 0.0F && card.shake() < impactShake,
                "damage shake decays on subsequent frames");

        TargetHudModel<String> previewModel = new TargetHudModel<>();
        previewModel.update(List.of(target(8, "preview", 20.0F, 20.0F, 0, true, true, true)),
                false, true, 0L);
        previewModel.update(List.of(target(8, "preview", 10.0F, 20.0F, 0, true, true, true)),
                false, true, STEP);
        TargetHudModel.Card<String> preview = find(previewModel.cards(), 8);
        check(!preview.damaged(), "preview health changes do not synthesize damage");
        eq(0.0F, preview.shake(), 0.0F, "preview has no damage shake");
    }

    private static void checkDedupeAndSlots() {
        TargetHudModel<String> model = new TargetHudModel<>();
        TargetHudModel.Target<String> duplicateInactive = target(10, "inactive", 2, 20, 0, false, true, false);
        TargetHudModel.Target<String> duplicateActive = target(10, "active", 12, 20, 0, true, true, false);
        model.update(List.of(duplicateInactive, duplicateActive), true, true, 0L);
        eq(1, model.cards().size(), "UUID dedupe");
        check("active".equals(find(model.cards(), 10).entity()), "active duplicate wins");
        eq(12.0F, find(model.cards(), 10).health(), 0.0F, "active duplicate values win");

        List<TargetHudModel.Target<String>> targets = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            targets.add(target(20 + i, "stable-" + i, 18, 20, 0, true, true, false));
        }
        model.update(targets, true, true, STEP);
        int[] originalSlots = new int[6];
        for (int i = 0; i < 6; i++) {
            originalSlots[i] = find(model.cards(), 20 + i).slot();
        }
        List<TargetHudModel.Target<String>> reversed = new ArrayList<>(targets);
        java.util.Collections.reverse(reversed);
        model.update(reversed, true, true, 2L * STEP);
        Set<Integer> used = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            int slot = find(model.cards(), 20 + i).slot();
            eq(originalSlots[i], slot, "reorder does not move UUID slot");
            check(used.add(slot), "slots are unique");
        }
    }

    private static void checkProtectedActiveEviction() {
        TargetHudModel<String> model = new TargetHudModel<>();
        List<TargetHudModel.Target<String>> initial = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            initial.add(target(40 + i, "full-" + i, 15, 20, 0, true, true, false));
        }
        model.update(initial, true, true, 0L);
        long now = 0L;
        for (int frame = 0; frame < 180; frame++) {
            now += STEP;
            model.update(initial, true, true, now);
        }
        TargetHudModel.Card<String>[] before = cardsById(model.cards(), 40, 6);
        float[] presence = new float[5];
        float[] health = new float[5];
        int[] slots = new int[5];
        for (int i = 0; i < 5; i++) {
            presence[i] = before[i].presence();
            health[i] = before[i].health();
            slots[i] = before[i].slot();
        }

        List<TargetHudModel.Target<String>> next = new ArrayList<>();
        next.add(target(99, "new-first", 7, 20, 0, true, true, false));
        for (int i = 0; i < 5; i++) {
            next.add(target(40 + i, "full-" + i, 15, 20, 0, true, true, false));
        }
        next.add(target(45, "full-5", 15, 20, 0, false, true, false));
        model.update(next, true, true, now + STEP);
        eq(99, id(model.cards().iterator().next().id()), "cards preserve active-first snapshot order");
        check(model.contains(find(model.cards(), 99)), "new target at first position is admitted");
        check(find(model.cards(), 99).presence() > 0.0F, "new active target starts showing immediately");
        for (int i = 0; i < 5; i++) {
            TargetHudModel.Card<String> after = find(model.cards(), 40 + i);
            check(after == before[i], "existing active card object is protected");
            eq(slots[i], after.slot(), "protected card slot");
            eq(health[i], after.health(), 0.0F, "protected card health");
            eq(presence[i], after.presence(), 0.000001F, "settled active presence is stable");
        }
        check(!model.contains(before[5]), "inactive oldest card is evicted for new active card");
    }

    private static void checkKeepLastAndInvalidation() {
        TargetHudModel<String> model = new TargetHudModel<>();
        TargetHudModel.Target<String> active = target(60, "keep", 10, 20, 0, true, true, false);
        model.update(List.of(active), false, true, 0L);
        long base = 0L;
        for (int i = 1; i <= 100; i++) {
            base = i * STEP;
            model.update(List.of(active), false, true, base);
        }
        TargetHudModel.Card<String> retained = find(model.cards(), 60);
        model.update(List.of(target(60, "keep", 10, 20, 0, false, true, false)), false, true,
                base + 1_499_000_000L);
        float beforeBoundary = retained.presence();
        check(beforeBoundary > 0.99F, "keep last visible before 1500ms");
        model.update(List.of(target(60, "keep", 10, 20, 0, false, true, false)), false, true,
                base + 1_500_000_000L);
        check(retained.presence() < beforeBoundary, "keep last expires at 1500ms boundary");

        model.update(List.of(target(60, "keep", 10, 20, 0, false, true, false)), false, false,
                base + 1_600_000_000L);
        check(retained.presence() < beforeBoundary, "keepLast=false fades an inactive snapshot");
        model.update(List.of(), false, true, base + 1_700_000_000L);
        check(!model.contains(retained), "world/unloaded omission removes immediately");

        model.update(List.of(active), false, true, base + 1_800_000_000L);
        TargetHudModel.Card<String> dead = find(model.cards(), 60);
        model.update(List.of(target(60, "keep", 0, 20, 0, false, false, false)), false, true,
                base + 1_900_000_000L);
        check(dead.presence() < 1.0F, "nonretainable death snapshot fades");
    }

    private static void checkSingleSwitchAndModeTransitions() {
        TargetHudModel<String> model = new TargetHudModel<>();
        model.update(List.of(target(70, "primary-A", 18, 20, 0, true, true, false)), false, true, 0L);
        for (int i = 1; i <= 100; i++) {
            model.update(List.of(target(70, "primary-A", 18, 20, 0, true, true, false)), false, true,
                    i * STEP);
        }
        TargetHudModel.Card<String> oldPrimary = find(model.cards(), 70);
        float inherited = oldPrimary.presence();
        TargetHudModel.Card<String> prior = oldPrimary;
        model.update(List.of(target(71, "primary-B", 8, 20, 0, true, true, false)), false, true,
                101L * STEP);
        TargetHudModel.Card<String> switched = find(model.cards(), 71);
        check(model.contains(switched), "single target switched in place visually");
        check(!model.contains(prior), "single switch replaces card identity for particle safety");
        eq(inherited, switched.presence(), 0.00001F, "single switch inherits only presence");
        eq(0.4F, switched.smoothRatio(), 0.0001F, "new primary health ratio starts independently");
        check(switched.intro() < 0.2F, "single target text intro resets on switch");
        check(switched.switchIntro() < 0.1F, "single target switch intro restarts near zero");
        float switchIntroStart = switched.switchIntro();
        model.update(List.of(target(71, "primary-B", 8, 20, 0, true, true, false)), false, true,
                102L * STEP);
        check(switched.switchIntro() > switchIntroStart,
                "single target switch intro advances after the switch frame");
        check(!switched.damaged(), "single switch does not synthesize damage");

        // The last active UUID is remembered through multi mode, even when no target is active.
        model.update(List.of(target(71, "primary-B", 8, 20, 0, true, true, false),
                target(72, "other", 17, 20, 0, true, true, false)), true, true, 103L * STEP);
        model.update(List.of(target(71, "primary-B", 8, 20, 0, false, true, false),
                target(72, "other", 17, 20, 0, false, true, false)), false, true, 104L * STEP);
        eq(1, model.cards().size(), "multi to single retains latest primary only");
        eq(71, id(find(model.cards(), 71).id()), "multi to single remembers active primary UUID");
    }

    private static void checkReplacementAndSmoothing() {
        TargetHudModel<String> replacedModel = new TargetHudModel<>();
        String oldEntity = new String("same UUID");
        replacedModel.update(List.of(target(80, oldEntity, 18, 20, 0, true, true, false)), false, true, 0L);
        TargetHudModel.Card<String> old = find(replacedModel.cards(), 80);
        for (int i = 1; i <= 100; i++) {
            replacedModel.update(List.of(target(80, oldEntity, 18, 20, 0, true, true, false)), false, true,
                    i * STEP);
        }
        String newEntity = new String("same UUID");
        replacedModel.update(List.of(target(80, newEntity, 5, 20, 0, true, true, false)), false, true,
                101L * STEP);
        TargetHudModel.Card<String> replaced = find(replacedModel.cards(), 80);
        check(replaced.entity() == newEntity, "entity object replacement is applied");
        check(!replaced.damaged(), "object replacement does not trigger damage");
        eq(0.25F, replaced.smoothRatio(), 0.0001F, "object replacement resets health ratio");
        check(replaced.intro() < 0.2F, "object replacement resets intro");

        TargetHudModel<String> oneStep = new TargetHudModel<>();
        TargetHudModel<String> split = new TargetHudModel<>();
        TargetHudModel.Target<String> start = target(81, "smooth", 0, 20, 0, true, true, false);
        TargetHudModel.Target<String> end = target(81, "smooth", 20, 20, 0, true, true, false);
        oneStep.update(List.of(start), false, true, 0L);
        split.update(List.of(start), false, true, 0L);
        oneStep.update(List.of(end), false, true, 100_000_000L);
        for (int i = 1; i <= 10; i++) {
            split.update(List.of(end), false, true, i * 10_000_000L);
        }
        eq(find(oneStep.cards(), 81).presence(), find(split.cards(), 81).presence(), 0.00001F,
                "presence exponential smoothing frame split");
        eq(find(oneStep.cards(), 81).smoothRatio(), find(split.cards(), 81).smoothRatio(), 0.00001F,
                "health exponential smoothing frame split");
    }

    private static void checkClockAndSanitization() {
        TargetHudModel<String> zeroClock = new TargetHudModel<>();
        eq(0.016F, zeroClock.update(List.of(), false, false, 0L), 0.0F,
                "zero is a valid initial timestamp");
        eq(0.0F, zeroClock.update(List.of(), false, false, 0L), 0.0F, "stalled clock");
        eq(0.0F, zeroClock.update(List.of(), false, false, -STEP), 0.0F, "backwards clock clamps");
        eq(0.016F, zeroClock.update(List.of(), false, false, -STEP + STEP), 0.0F,
                "clock resumes after backwards sample");
        zeroClock.clear();
        eq(0, zeroClock.cards().size(), "clear drops all cards");
        eq(0.016F, zeroClock.update(List.of(), false, false, 0L), 0.0F,
                "clear resets first-frame clock");

        TargetHudModel<String> wrap = new TargetHudModel<>();
        long beforeWrap = Long.MAX_VALUE - 50_000_000L;
        wrap.update(List.of(), false, false, beforeWrap);
        eq(0.1F, wrap.update(List.of(), false, false, Long.MIN_VALUE + 49_999_999L),
                0.000001F, "nanoTime signed wrap subtraction");
        eq(0.1F, wrap.update(List.of(), false, false, Long.MIN_VALUE + 500_000_000L),
                0.000001F, "delta clamps after long stall");

        TargetHudModel<String> invalid = new TargetHudModel<>();
        invalid.update(List.of(new TargetHudModel.Target<>(uuid(90), "invalid", Float.NaN,
                Float.POSITIVE_INFINITY, 999, true, true, false)), false, true, 0L);
        TargetHudModel.Card<String> card = find(invalid.cards(), 90);
        eq(0.0F, card.health(), 0.0F, "NaN health sanitizes to zero");
        eq(1.0F, card.maxHealth(), 0.0F, "non-finite max health sanitizes");
        eq(26, card.extra(), "extra height is clamped");
        check(Float.isFinite(card.smoothRatio()) && Float.isFinite(card.presence()), "sanitized animation values");
    }

    private static void checkLayouts() {
        float[] requestedScales = {0.75F, 1.0F, 1.6F, Float.NaN, Float.POSITIVE_INFINITY};
        int[][] viewports = {{1920, 1080}, {640, 480}, {300, 150}, {180, 80}, {1, 1}, {0, 0}};
        for (float requested : requestedScales) {
            for (int[] viewport : viewports) {
                int vw = viewport[0];
                int vh = viewport[1];
                TargetHudLayout layout = TargetHudLayout.calculate(vw, vh, requested, true, 5, 0);
                check(Float.isFinite(layout.scale()) && layout.scale() >= 0.0F,
                        "multi scale is finite and nonnegative");
                check(layout.columns() == 1 || layout.columns() == 2, "multi columns");
                int panelX = layout.clampX(Float.NaN);
                int panelY = layout.clampY(Float.POSITIVE_INFINITY);
                check(panelX >= 0 && panelX + layout.scaledWidth() <= Math.max(0, vw), "multi clamped horizontally");
                check(panelY >= 0 && panelY + layout.scaledHeight() <= Math.max(0, vh), "multi clamped vertically");
                List<Rect> rects = new ArrayList<>();
                for (int slot = 0; slot < 6; slot++) {
                    float x = layout.x(slot, panelX);
                    float y = layout.y(slot, panelY);
                    check(Float.isFinite(x) && Float.isFinite(y), "card position finite");
                    Rect rect = new Rect(x, y,
                            TargetHudModel.CARD_WIDTH * layout.scale(),
                            TargetHudModel.CARD_HEIGHT * layout.scale());
                    check(rect.x >= -0.001F && rect.y >= -0.001F, "card starts in viewport");
                    check(rect.x + rect.width <= vw + 0.001F, "card right edge inside viewport");
                    check(rect.y + rect.height <= vh + 0.001F, "card bottom edge inside viewport");
                    for (Rect previous : rects) {
                        check(!rect.overlaps(previous), "multi cards do not overlap");
                    }
                    rects.add(rect);
                }
                eq(366, TargetHudLayout.calculate(1920, 1080, 1.0F, true, 1, 0).width(),
                        "slot one occupies second column");
                eq(180, TargetHudLayout.calculate(1920, 1080, 1.0F, true, 0, 0).width(),
                        "slot zero permits right-edge dragging");
                TargetHudLayout oneRow = TargetHudLayout.calculate(500, 500, 1.0F, false, 5, 999);
                eq(1, oneRow.columns(), "single columns");
                eq(73, oneRow.height(), "single progress extra clamped");
                eq(20.0F, oneRow.y(5, 20), 0.0F, "single layout stays on one row");
            }
        }
        TargetHudLayout progress0 = TargetHudLayout.calculate(800, 600, 1.0F, true, 5, 0);
        TargetHudLayout progress26 = TargetHudLayout.calculate(800, 600, 1.0F, true, 5, 26);
        for (int slot = 0; slot < 6; slot++) {
            eq(progress0.y(slot, 0), progress26.y(slot, 0), 0.0F, "multi progress keeps fixed pitch");
        }
        TargetHudLayout singleNaN = TargetHudLayout.calculate(500, 500, Float.NaN, false, 0, 0);
        eq(1.0F, singleNaN.scale(), 0.0F, "NaN requested scale defaults to one");
        TargetHudLayout tiny = TargetHudLayout.calculate(0, 0, 1.0F, true, 5, 0);
        eq(0.0F, tiny.scale(), 0.0F, "zero viewport scale");
        eq(0, tiny.clampX(123), "zero viewport x clamp");
        eq(0, tiny.clampY(123), "zero viewport y clamp");
    }

    private static TargetHudModel.Target<String> target(int id, String entity, float health,
                                                        float max, int extra, boolean active,
                                                        boolean retainable, boolean preview) {
        return new TargetHudModel.Target<>(uuid(id), entity, health, max, extra, active, retainable, preview);
    }

    private static UUID uuid(int id) {
        return new UUID(0L, id);
    }

    private static int id(UUID id) {
        return (int) id.getLeastSignificantBits();
    }

    private static <T> TargetHudModel.Card<T> find(Collection<TargetHudModel.Card<T>> cards, int id) {
        for (TargetHudModel.Card<T> card : cards) {
            if (id(card.id()) == id) {
                return card;
            }
        }
        throw new AssertionError("missing UUID " + id);
    }

    @SuppressWarnings("unchecked")
    private static <T> TargetHudModel.Card<T>[] cardsById(Collection<TargetHudModel.Card<T>> cards,
                                                          int first, int count) {
        TargetHudModel.Card<T>[] result = (TargetHudModel.Card<T>[]) new TargetHudModel.Card<?>[count];
        for (int i = 0; i < count; i++) {
            result[i] = find(cards, first + i);
        }
        return result;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void eq(int expected, int actual, String message) {
        if (expected != actual) {
            throw new AssertionError(message + ": expected " + expected + ", got " + actual);
        }
    }

    private static void eq(float expected, float actual, float tolerance, String message) {
        if (!Float.isFinite(actual) || Math.abs(expected - actual) > tolerance) {
            throw new AssertionError(message + ": expected " + expected + ", got " + actual);
        }
    }

    private static void eq(boolean expected, boolean actual, String message) {
        if (expected != actual) {
            throw new AssertionError(message + ": expected " + expected + ", got " + actual);
        }
    }

    private record Rect(float x, float y, float width, float height) {
        private boolean overlaps(Rect other) {
            return this.x < other.x + other.width && this.x + this.width > other.x
                    && this.y < other.y + other.height && this.y + this.height > other.y;
        }
    }
}
