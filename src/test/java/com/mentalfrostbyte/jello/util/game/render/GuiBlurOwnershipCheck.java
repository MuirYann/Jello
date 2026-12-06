package com.mentalfrostbyte.jello.util.game.render;

import java.util.ArrayList;
import java.util.List;

/** CPU-only regressions for stale GUI cleanup and failed GL release ownership. */
public final class GuiBlurOwnershipCheck {
    private static int assertions;

    public static void main(String[] args) {
        Object firstScreen = new Object();
        Object secondScreen = new Object();
        Object firstBlur = new Object();
        Object secondBlur = new Object();
        GuiBlurOwnership<Object> state = new GuiBlurOwnership<>();
        List<Object> deleted = new ArrayList<>();

        state.claim(firstScreen, firstBlur);
        check(state.activeResource(firstScreen, firstBlur) == firstBlur, "active owner can update its blur");
        check(state.activeResource(secondScreen, firstBlur) == null, "different screen cannot update blur");
        check(!state.release(secondScreen, firstBlur, deleted::add), "stale screen cannot release active blur");
        check(deleted.isEmpty() && state.isOwnedBy(firstScreen), "rejected release keeps active effect");

        try {
            state.release(firstScreen, firstBlur, ignored -> { throw new IllegalStateException("wrong GL thread"); });
            throw new AssertionError("expected injected GL release failure");
        } catch (IllegalStateException expected) {
            check(state.activeResource(firstScreen, firstBlur) == firstBlur,
                    "failed release retains the reference for the real screen-removal retry");
        }
        check(state.release(firstScreen, firstBlur, deleted::add), "render-thread removal can retry");
        check(deleted.size() == 1 && deleted.get(0) == firstBlur, "owned group deleted exactly once");
        check(!state.release(firstScreen, firstBlur, deleted::add), "removal is idempotent");

        state.claim(secondScreen, secondBlur);
        check(!state.release(firstScreen, secondBlur, deleted::add), "old screen cannot delete new screen's blur");
        check(state.activeResource(secondScreen, secondBlur) == secondBlur, "new owner survives old callbacks");
        Object foreignEffect = new Object();
        check(state.activeResource(secondScreen, foreignEffect) == null, "replaced effect is never updated");
        state.release(secondScreen, foreignEffect, deleted::add);
        check(deleted.size() == 1, "foreign effect is never deleted");
        check(state.owner() == null, "stale local ownership is forgotten after external replacement");

        List<String> order = new ArrayList<>();
        state.claim(firstScreen, firstBlur);
        state.release(firstScreen, firstBlur, ignored -> order.add("old removed"));
        state.claim(secondScreen, secondBlur);
        order.add("new shown");
        check(order.equals(List.of("old removed", "new shown")), "switch/resize releases old effect before acquiring new one");
        check(state.activeResource(secondScreen, secondBlur) == secondBlur, "replacement session remains active");
        state.release(secondScreen, secondBlur, ignored -> { });
        check(state.owner() == null, "closing the last GUI leaves no blur owner");
        System.out.println("PASSED: " + assertions + " GUI blur ownership assertions");
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
