package com.mentalfrostbyte.jello.module.impl.render.rain;

import com.mentalfrostbyte.jello.module.impl.render.RainEffects;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Scheduling checks for the zero-latency block-edit bridge; no window, GL or world instance. */
public final class RainBlockWatcherCheck {
    private static int assertions;

    private RainBlockWatcherCheck() {
    }

    public static void main(String[] args) throws Exception {
        RainBlockWatcher.setTracking(true);
        checkNeighbourhood();
        checkDrainSemantics();
        checkModuleConsumption();
        System.out.println("RainBlockWatcherCheck: " + assertions + " assertions passed");
    }

    private static void checkNeighbourhood() {
        RainBlockWatcher.clear();
        RainBlockWatcher.blockChanged(10, 64, -3);
        long[] changed = RainBlockWatcher.drain();
        check(changed.length == 9, "one block edit invalidates its 3x3 column neighbourhood");
        Set<Long> keys = new HashSet<>();
        for (long key : changed) keys.add(key);
        check(keys.contains(RainBlockWatcher.key(10, -3)), "the edited column is invalidated");
        check(keys.contains(RainBlockWatcher.key(9, -4)) && keys.contains(RainBlockWatcher.key(11, -2)),
                "diagonal neighbours are invalidated for the exposure fringe");
        check(RainBlockWatcher.drain().length == 0, "a drained edit is not delivered twice");
    }

    private static void checkDrainSemantics() {
        RainBlockWatcher.clear();
        int before = RainBlockWatcher.revision();
        check(RainBlockWatcher.drain().length == 0, "an empty bridge drains nothing");
        RainBlockWatcher.blockChanged(0, 0, 0);
        check(RainBlockWatcher.revision() > before, "accepted edits advance the revision");
        RainBlockWatcher.blockChanged(0, 0, 0);
        check(RainBlockWatcher.drain().length == 9, "repeated edits of one column collapse into one neighbourhood");
        RainBlockWatcher.clear();
        check(RainBlockWatcher.drain().length == 0, "clear discards queued edits");
    }

    private static void checkModuleConsumption() throws Exception {
        RainBlockWatcher.clear();
        RainEffects effects = new RainEffects();
        RainBlockWatcher.blockChanged(4, 70, 9);
        invoke(effects, "drainBlockChanges");
        Set<?> pending = (Set<?>) get(RainEffects.class, effects, "pendingColumns");
        check(pending.size() == 9, "the module consumes the whole neighbourhood on its next pass");
        check(pending.contains(RainBlockWatcher.key(4, 9)), "the edited column reaches the scan set");
        check(pending.contains(RainBlockWatcher.key(5, 10)), "fringe neighbours reach the scan set");
        RainBlockWatcher.blockChanged(4, 70, 9);
        invoke(effects, "drainBlockChanges");
        check(pending.size() == 9, "a repeat edit of the same column does not grow the set");
        check(((Map<?, ?>) get(RainEffects.class, effects, "groundHeights")).isEmpty(),
                "derived heights stay invalidated for the next scan");
        RainBlockWatcher.clear();
    }

    private static Object get(Class<?> type, Object object, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static void invoke(Object object, String name) throws Exception {
        Method method = object.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(object);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
