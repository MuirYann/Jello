package com.mentalfrostbyte.jello.module.impl.gui.jello.targethud;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Deterministic production motion checks; no Minecraft, window or OpenGL required. */
public final class TargetHudMotionCheck {
    private static final long STEP = 16_000_000L;
    private static int assertions;

    public static void main(String[] args) {
        for (TargetHudStyle style : TargetHudStyle.values()) {
            checkSideInAndOut(style);
            checkRetirementAndReappearance(style);
            checkStableSlotsAndLayoutChanges(style);
            checkKeepLastAndSingleMode(style);
            checkModeSwitchOpacity(style);
            checkFrameSplittingAndBounds(style);
        }
        System.out.println("TargetHudMotionCheck: " + assertions + " assertions passed");
    }

    private static void checkSideInAndOut(TargetHudStyle style) {
        Fixture f = new Fixture(style);
        List<TargetHudModel.Target<String>> targets = targets(0, 6, true);
        f.tick(targets, true, false, 0);
        TargetHudMotion.Entry<String> left = f.entry(0);
        TargetHudMotion.Entry<String> right = f.entry(1);
        check(left.x() < f.layout.x(0, 0), "left column slides from the left");
        check(right.x() > f.layout.x(1, 0), "right column slides from the right");
        check(left.presence() > 0 && left.presence() < 1, "side in fades in");
        float firstX = left.x();
        f.tick(targets, true, false, STEP);
        check(left.x() > firstX, "entry advances towards its slot");
        f.settle(targets, true, false);
        for (int i = 0; i < 6; i++) {
            eq(f.layout.x(i, 0), f.entry(i).x(), 0.001F, "entry reaches its exact slot");
            eq(1, f.entry(i).presence(), 0, "entry reaches full opacity");
        }
        List<TargetHudModel.Target<String>> lost = targets(0, 6, false);
        f.tick(lost, true, false, f.now + STEP);
        check(left.x() < 0 && right.x() > f.layout.x(1, 0), "lost targets slide back towards their own side");
        check(left.presence() < 1 && left.presence() > 0, "side out fades out");
        for (int i = 0; i < 15; i++) f.tick(lost, true, false, f.now + STEP);
        eq(0, left.presence(), 0, "exit ends fully transparent");
    }

    private static void checkRetirementAndReappearance(TargetHudStyle style) {
        Fixture f = new Fixture(style);
        List<TargetHudModel.Target<String>> target = targets(20, 1, true);
        f.settle(target, true, false);
        TargetHudMotion.Entry<String> original = f.entry(20);
        TargetHudModel.Card<String> oldCard = original.card();
        f.tick(List.of(), true, false, f.now + STEP);
        check(f.model.cards().isEmpty(), "unloaded targets are immediately removed from the live model");
        check(original.retiring(), "unloaded card keeps a bounded visual exit");
        check(f.motion.entry(oldCard) == original, "particles can still follow the exiting card");
        f.tick(List.of(), true, false, f.now + STEP);
        float x = original.x();
        float alpha = original.presence();
        f.tick(target, true, false, f.now); // Reappearance with no elapsed time must not jump.
        check(f.entry(20) == original && !original.retiring(), "same UUID reuses its motion on reappearance");
        eq(x, original.x(), 0.0001F, "reappearance preserves the current position");
        eq(alpha, original.presence(), 0.0001F, "reappearance preserves the current opacity");
        check(f.motion.entry(oldCard) == null, "a rebuilt identity does not inherit old particles");
        f.tick(target, true, false, f.now + STEP);
        check(original.x() > x && original.presence() > alpha, "interrupted exit reverses smoothly");
        f.tick(List.of(), true, false, f.now + STEP);
        for (int i = 0; i < 15; i++) f.tick(List.of(), true, false, f.now + STEP);
        check(f.motion.entries().isEmpty(), "finished visual exits release entity references");
    }

    private static void checkStableSlotsAndLayoutChanges(TargetHudStyle style) {
        Fixture f = new Fixture(style);
        List<TargetHudModel.Target<String>> targets = targets(40, 6, true);
        f.settle(targets, true, false);
        TargetHudMotion.Entry<String> second = f.entry(41);
        float oldX = second.x();
        List<TargetHudModel.Target<String>> reverse = new ArrayList<>(targets);
        Collections.reverse(reverse);
        f.tick(reverse, true, false, f.now + STEP);
        eq(oldX, second.x(), 0, "source reordering does not restart or move a stable UUID");
        eq(1, second.presence(), 0, "source reordering does not replay side in");
        f.layout = TargetHudLayout.calculate(240, 700, 1, true, 5, 0, style);
        f.tick(targets, true, false, f.now + STEP);
        check(second.x() > 0 && second.x() < oldX, "two columns to one column moves horizontally");
        check(second.y() > 0 && second.y() < f.layout.y(1, 0), "layout change moves vertically");
        f.settle(targets, true, false);
        eq(f.layout.x(1, 0), second.x(), 0.01F, "responsive x settles");
        eq(f.layout.y(1, 0), second.y(), 0.01F, "responsive y settles");
        float frozenX = second.x();
        float frozenY = second.y();
        for (int i = 0; i < 6; i++) {
            eq(frozenX, f.motion.entry(second.card()).x(), 0, "blur/card/particle queries share one x");
            eq(frozenY, f.motion.entry(second.card()).y(), 0, "blur/card/particle queries share one y");
        }
    }

    private static void checkKeepLastAndSingleMode(TargetHudStyle style) {
        Fixture f = new Fixture(style);
        List<TargetHudModel.Target<String>> active = targets(60, 1, true);
        List<TargetHudModel.Target<String>> lost = targets(60, 1, false);
        f.settle(active, true, true);
        long lastSeen = f.now;
        f.tick(lost, true, true, lastSeen + 1_499_000_000L);
        eq(1, f.entry(60).presence(), 0, "keep last waits before starting side out");
        f.tick(lost, true, true, lastSeen + 1_500_000_000L);
        check(f.entry(60).presence() < 1, "keep last expiry starts side out");
        float beforeSwitch = f.entry(60).presence();
        f.tick(active, false, true, f.now);
        eq(1, f.motion.entries().size(), "single mode has only the current card");
        eq(beforeSwitch, f.entry(60).presence(), 0.000001F, "switching to single mode preserves current opacity");
        eq(0, f.entry(60).x(), 0, "single mode does not gain a lateral intro");
        f.settle(active, false, true);
        eq(f.entry(60).card().presence(), f.entry(60).presence(), 0.001F,
                "single mode settles onto its existing presence curve");
        f.motion.clear();
        check(f.motion.entries().isEmpty(), "world/disable reset clears visual exits");
    }

    private static void checkModeSwitchOpacity(TargetHudStyle style) {
        Fixture f = new Fixture(style);
        List<TargetHudModel.Target<String>> active = targets(70, 1, true);
        List<TargetHudModel.Target<String>> lost = targets(70, 1, false);
        f.settle(active, false, false);
        for (int i = 0; i < 12; i++) f.tick(lost, false, false, f.now + STEP);
        float faded = f.entry(70).presence();
        check(faded > 0.1F && faded < 0.5F, "single target has already substantially faded");
        f.tick(lost, true, false, f.now);
        eq(faded, f.entry(70).presence(), 0.000001F, "single-to-multi with zero delta cannot brighten a fading target");
        f.tick(lost, true, false, f.now + STEP);
        check(f.entry(70).presence() <= faded, "lost target keeps fading after enabling multi show");
        float multiAlpha = f.entry(70).presence();
        f.tick(lost, false, false, f.now);
        eq(multiAlpha, f.entry(70).presence(), 0.000001F, "switching back to single does not jump opacity");
        f.tick(lost, false, false, f.now + STEP);
        check(f.entry(70).presence() <= multiAlpha, "switching back does not reverse a fade");

        Fixture entering = new Fixture(style);
        entering.tick(active, false, false, 0);
        float introAlpha = entering.entry(70).presence();
        entering.tick(active, true, false, 0);
        eq(introAlpha, entering.entry(70).presence(), 0.000001F, "single-to-multi preserves an unfinished entry");
        entering.tick(active, true, false, STEP);
        check(entering.entry(70).presence() > introAlpha, "an active entry continues fading in after mode change");
        entering.settle(active, true, false);
        eq(1, entering.entry(70).presence(), 0.001F, "mode-change blending eventually reaches full opacity");
    }

    private static void checkFrameSplittingAndBounds(TargetHudStyle style) {
        Fixture one = new Fixture(style);
        Fixture split = new Fixture(style);
        List<TargetHudModel.Target<String>> targets = targets(80, 6, true);
        one.tick(targets, true, false, 0);
        split.tick(targets, true, false, 0);
        one.tick(targets, true, false, 100_000_000L);
        for (int i = 1; i <= 10; i++) split.tick(targets, true, false, i * 10_000_000L);
        eq(one.entry(81).x(), split.entry(81).x(), 0.0001F, "entry position is independent of frame splitting");
        eq(one.entry(81).presence(), split.entry(81).presence(), 0.0001F, "entry opacity is independent of frame splitting");
        float oldX = one.entry(81).x();
        one.tick(targets, true, false, one.now);
        eq(oldX, one.entry(81).x(), 0, "stalled clock does not advance motion");
        one.settle(targets, true, false);
        // Evict and unload whole rosters faster than the exit duration.
        for (int round = 0; round < 40; round++) {
            one.tick(targets(100 + round * 6, 6, true), true, false, one.now + STEP);
            check(one.motion.entries().size() <= TargetHudModel.MAX_TARGETS * 2, "visual roster stays bounded during rapid replacements");
            int live = 0;
            for (TargetHudMotion.Entry<String> entry : one.motion.entries()) {
                if (!entry.retiring()) live++;
                check(Float.isFinite(entry.x()) && Float.isFinite(entry.y()) && Float.isFinite(entry.presence()), "motion remains finite");
            }
            eq(6, live, "new active roster is admitted immediately");
        }
        one.motion.update(one.model.cards(), one.layout, style, true, Float.NaN);
        for (TargetHudMotion.Entry<String> entry : one.motion.entries()) {
            check(Float.isFinite(entry.x()) && Float.isFinite(entry.presence()), "invalid frame time is sanitized");
        }
    }

    private static List<TargetHudModel.Target<String>> targets(int first, int count, boolean active) {
        List<TargetHudModel.Target<String>> targets = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int id = first + i;
            targets.add(new TargetHudModel.Target<>(new UUID(0, id), ("entity-" + id).intern(),
                    20, 20, 0, active, true, false));
        }
        return targets;
    }

    private static final class Fixture {
        final TargetHudModel<String> model = new TargetHudModel<>();
        final TargetHudMotion<String> motion = new TargetHudMotion<>();
        final TargetHudStyle style;
        TargetHudLayout layout;
        long now;

        Fixture(TargetHudStyle style) {
            this.style = style;
            this.layout = TargetHudLayout.calculate(1920, 1080, 1, true, 5, 0, style);
        }

        void tick(List<TargetHudModel.Target<String>> targets, boolean multi, boolean keepLast, long now) {
            this.now = now;
            float delta = this.model.update(targets, multi, keepLast, now);
            this.motion.update(this.model.cards(), this.layout, this.style, multi, delta);
        }

        void settle(List<TargetHudModel.Target<String>> targets, boolean multi, boolean keepLast) {
            for (int i = 0; i < 120; i++) this.tick(targets, multi, keepLast, this.now + STEP);
        }

        TargetHudMotion.Entry<String> entry(int id) {
            return this.motion.entries().stream().filter(entry -> entry.card().id().getLeastSignificantBits() == id)
                    .findFirst().orElseThrow(() -> new AssertionError("missing target " + id));
        }
    }

    private static void eq(int expected, int actual, String message) {
        check(expected == actual, message + ": expected " + expected + ", got " + actual);
    }

    private static void eq(float expected, float actual, float tolerance, String message) {
        check(Float.isFinite(actual) && Math.abs(expected - actual) <= tolerance,
                message + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
