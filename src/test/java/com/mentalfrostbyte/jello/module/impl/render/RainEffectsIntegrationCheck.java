package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.module.impl.render.rain.RainGeometry;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import sun.misc.Unsafe;
import team.sdhq.eventBus.EventBus;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Production rain scheduling/cache checks; no window, GL context, server, or settings writes. */
public final class RainEffectsIntegrationCheck {
    private static int assertions;

    private RainEffectsIntegrationCheck() { }

    public static void main(String[] args) throws Exception {
        net.minecraft.util.SharedConstants.useDatafixers = false;
        check(!net.minecraft.util.registry.Registry.BLOCK.keySet().isEmpty(),
                "block registry initializes before allocating world fixtures");
        checkEventOrder();
        checkQueueCoverage();
        checkRefreshPriority();
        checkWorldReplacement();
        checkPruningAndRows();
        System.out.println("RainEffectsIntegrationCheck: " + assertions + " assertions passed");
    }

    /** Inspect the actual event bus result, including registration in an unfavorable order. */
    private static void checkEventOrder() throws Exception {
        RainEffects rain = new RainEffects();
        Breadcrumbs breadcrumbs = new Breadcrumbs();
        EventBus.register(breadcrumbs);
        EventBus.register(rain);
        try {
            @SuppressWarnings("unchecked")
            Map<Class<?>, Map<Method, Object>> registered =
                    (Map<Class<?>, Map<Method, Object>>) get(EventBus.class, null, "REGISTERED_METHODS");
            List<Method> order = new ArrayList<>(registered.get(EventRender3D.class).keySet());
            Method ground = RainEffects.class.getDeclaredMethod("onRenderGround", EventRender3D.class);
            Method particles = RainEffects.class.getDeclaredMethod("onRenderClientRain", EventRender3D.class);
            Method trail = Breadcrumbs.class.getDeclaredMethod("onRender3D", EventRender3D.class);
            check(order.indexOf(ground) >= 0 && order.indexOf(particles) >= 0 && order.indexOf(trail) >= 0,
                    "production render listeners are registered");
            check(order.indexOf(ground) < order.indexOf(particles), "ground capture precedes client rain particles");
            check(order.indexOf(particles) < order.indexOf(trail), "client rain particles precede full-resolution Breadcrumbs");
            EventBus.unregister(rain);
            EventBus.register(rain);
            order = new ArrayList<>(registered.get(EventRender3D.class).keySet());
            check(order.indexOf(ground) < order.indexOf(particles) && order.indexOf(particles) < order.indexOf(trail),
                    "listener re-registration preserves the explicit order");
        } finally {
            EventBus.unregister(rain);
            EventBus.unregister(breadcrumbs);
        }
    }

    private static void checkQueueCoverage() throws Exception {
        RainEffects rain = new RainEffects();
        ClientWorld world = world();
        for (int range : new int[]{RainGeometry.MIN_DISTANCE, RainGeometry.DEFAULT_DISTANCE, RainGeometry.MAX_DISTANCE}) {
            BlockPos center = new BlockPos(-137, 68, 209);
            start(rain, world, center, range, 100);
            List<BlockPos> queue = new ArrayList<>(queue(rain));
            Set<Long> actual = new HashSet<>();
            int previousRing = -1;
            for (BlockPos pos : queue) {
                check(actual.add(key(pos.getX(), pos.getZ())), "each scan column appears once");
                int dx = pos.getX() - center.getX(), dz = pos.getZ() - center.getZ();
                int ring = Math.max(Math.abs(dx), Math.abs(dz));
                check(ring >= previousRing, "unseen columns are scheduled center-out");
                check(pos.getY() == center.getY(), "scan queue retains the current player level");
                previousRing = ring;
            }
            Set<Long> expected = new HashSet<>();
            int radius = range + 1;
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (dx * dx + dz * dz <= radius * radius) {
                        expected.add(key(center.getX() + dx, center.getZ() + dz));
                    }
                }
            }
            check(actual.equals(expected), "scan covers the full distance circle and one-column feather fringe at " + range);
            check(queue.get(0).equals(center), "first unseen column is directly below the player");
            check((int) get(RainEffects.class, rain, "scannedRange") == range, "configured range is retained");
            start(rain, world, center, range, 101);
            check(new HashSet<>(queue(rain)).size() == expected.size(), "restarting an unfinished scan loses no unseen columns");
        }
    }

    private static void checkRefreshPriority() throws Exception {
        RainEffects rain = new RainEffects();
        ClientWorld world = world();
        BlockPos center = new BlockPos(0, 64, 0);
        start(rain, world, center, RainGeometry.MIN_DISTANCE, 100);
        Map<Long, Integer> ticks = map(rain, "groundScanTicks");
        ticks.put(key(0, 0), 99);
        ticks.put(key(1, 0), 100 - RainGeometry.REFRESH_TICKS);
        ticks.put(key(2, 0), 101);
        start(rain, world, center, RainGeometry.MIN_DISTANCE, 100);
        List<BlockPos> queue = new ArrayList<>(queue(rain));
        check(!queue.contains(center), "recent columns are not redundantly queued");
        check(queue.contains(new BlockPos(1, 64, 0)), "stale columns are requeued at the exact refresh boundary");
        check(queue.contains(new BlockPos(2, 64, 0)), "a clock reset invalidates future scan timestamps");
        int staleStart = -1;
        for (int i = 0; i < queue.size(); i++) {
            BlockPos pos = queue.get(i);
            boolean stale = ticks.containsKey(key(pos.getX(), pos.getZ()));
            if (stale && staleStart < 0) staleStart = i;
            check(staleStart < 0 || stale, "all unseen columns precede cached refresh work");
        }
        check(staleStart == queue.size() - 2, "only the two expired/future columns occupy the refresh tail");
    }

    private static void checkWorldReplacement() throws Exception {
        RainEffects rain = new RainEffects();
        ClientWorld before = world(), after = world();
        BlockPos center = new BlockPos(0, 64, 0);
        start(rain, before, center, RainGeometry.MIN_DISTANCE, 100);
        Object surface = surface(0, 64.004, 0, 1, 1, 1);
        map(rain, "groundSurfaces").put(key(0, 0), List.of(surface));
        map(rain, "groundScanTicks").put(key(0, 0), 100);
        map(rain, "groundHeights").put(key(0, 0), 64);
        map(rain, "particleHeights").put(key(0, 0), 64);
        map(rain, "groundRows").put(0, List.of(surface));
        set(RainEffects.class, rain, "particleWorld", before);
        set(RainEffects.class, rain, "hasLastPlayerPosition", true);
        set(RainEffects.class, rain, "lastPlayerOnGround", true);
        set(RainEffects.class, rain, "lastPlayerRippleTick", 100);
        set(rain, "dirtyRows").add(0);
        list(rain, "ripples").add(null);
        BlockPos replacementCenter = new BlockPos(-30, 80, 16);
        start(rain, after, replacementCenter, RainGeometry.MIN_DISTANCE, 1);
        for (String name : new String[]{"groundSurfaces", "groundScanTicks", "groundHeights", "particleHeights", "groundRows"}) {
            check(map(rain, name).isEmpty(), "world replacement clears " + name);
        }
        check(set(rain, "dirtyRows").isEmpty(), "world replacement clears dirty row work");
        check(list(rain, "ripples").isEmpty(), "world replacement clears old ripples");
        check(get(RainEffects.class, rain, "particleWorld") == null, "world replacement invalidates particle height identity");
        check(!(boolean) get(RainEffects.class, rain, "hasLastPlayerPosition")
                && !(boolean) get(RainEffects.class, rain, "lastPlayerOnGround"), "world replacement clears movement-wave history");
        check(get(RainEffects.class, rain, "scannedWorld") == after, "replacement world owns the new scan");
        check(queue(rain).getFirst().equals(replacementCenter), "replacement scan starts at the new player center");
        check((int) get(RainEffects.class, rain, "lastPlayerRippleTick") < 0, "replacement world has no previous ripple cooldown");
        invoke(rain, "clearGroundState", new Class<?>[0]);
        check(queue(rain).isEmpty() && get(RainEffects.class, rain, "scannedWorld") == null,
                "explicit cleanup invalidates the active queue and world");
    }

    private static void checkPruningAndRows() throws Exception {
        RainEffects rain = new RainEffects();
        ClientWorld world = world();
        start(rain, world, new BlockPos(0, 64, 0), RainGeometry.MIN_DISTANCE, 100);
        Map<Long, List<Object>> columns = map(rain, "groundSurfaces");
        Map<Long, Integer> ticks = map(rain, "groundScanTicks");
        for (int x = -8; x <= 8; x++) {
            columns.put(key(x, 0), List.of(surface(x, 64.004, 0, x + 1, 1, 1)));
            ticks.put(key(x, 0), 100);
        }
        columns.put(key(17, 0), List.of(surface(17, 64.004, 0, 18, 1, 1)));
        columns.put(key(0, 17), List.of(surface(0, 64.004, 17, 1, 18, 1)));
        ticks.put(key(17, 0), 100);
        ticks.put(key(0, 17), 100);
        map(rain, "groundRows").put(17, columns.get(key(0, 17)));
        start(rain, world, new BlockPos(0, 64, 0), RainGeometry.MIN_DISTANCE, 101);
        check(!columns.containsKey(key(17, 0)) && !columns.containsKey(key(0, 17)), "scan restart evicts distant surface columns");
        check(!ticks.containsKey(key(17, 0)) && !ticks.containsKey(key(0, 17)), "scan restart evicts distant timestamps");
        invoke(rain, "rebuildDirtyRows", new Class<?>[0]);
        check(!map(rain, "groundRows").containsKey(17), "pruning also removes previously merged rows");
        List<?> row = (List<?>) map(rain, "groundRows").get(0);
        check(row.size() == 3, "seventeen contiguous fully exposed columns form three bounded strips");
        double covered = 0;
        for (Object strip : row) {
            double width = value(strip, "x1") - value(strip, "x0");
            covered += width;
            check(width <= RainGeometry.MAX_STRIP_LENGTH, "merged production strips obey the sampling-length limit");
        }
        check(covered == 17, "merging preserves every original surface width");
        columns.remove(key(0, 0));
        columns.put(key(1, 0), List.of(surface(1, 64.004, 0, 2, 1, 0.5F)));
        set(rain, "dirtyRows").add(0);
        invoke(rain, "rebuildDirtyRows", new Class<?>[0]);
        row = (List<?>) map(rain, "groundRows").get(0);
        boolean foundFeather = false;
        for (Object strip : row) {
            double x0 = value(strip, "x0"), x1 = value(strip, "x1");
            check(!(x0 < 0 && x1 > 0), "row merging never bridges a missing ground column");
            if (x0 == 1 && x1 == 2) foundFeather = true;
        }
        check(foundFeather, "the partially exposed eave column remains independent");
    }

    private static void start(RainEffects rain, ClientWorld world, BlockPos center, int range, int tick) throws Exception {
        invoke(rain, "startGroundScan", new Class<?>[]{ClientWorld.class, BlockPos.class, int.class, int.class}, world, center, range, tick);
    }

    private static ClientWorld world() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (ClientWorld) ((Unsafe) field.get(null)).allocateInstance(ClientWorld.class);
    }

    private static Object surface(double x0, double y, double z0, double x1, double z1, float exposure) throws Exception {
        Class<?> type = Class.forName(RainEffects.class.getName() + "$GroundSurface");
        Constructor<?> constructor = type.getDeclaredConstructor(double.class, double.class, double.class,
                double.class, double.class, float.class, float.class, float.class, float.class);
        constructor.setAccessible(true);
        return constructor.newInstance(x0, y, z0, x1, z1, exposure, exposure, exposure, exposure);
    }

    private static double value(Object record, String name) throws Exception {
        Field field = record.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return ((Number) field.get(record)).doubleValue();
    }

    @SuppressWarnings("unchecked") private static <K, V> Map<K, V> map(RainEffects rain, String name) throws Exception {
        return (Map<K, V>) get(RainEffects.class, rain, name);
    }
    @SuppressWarnings("unchecked") private static Set<Integer> set(RainEffects rain, String name) throws Exception {
        return (Set<Integer>) get(RainEffects.class, rain, name);
    }
    @SuppressWarnings("unchecked") private static List<Object> list(RainEffects rain, String name) throws Exception {
        return (List<Object>) get(RainEffects.class, rain, name);
    }
    @SuppressWarnings("unchecked") private static ArrayDeque<BlockPos> queue(RainEffects rain) throws Exception {
        return (ArrayDeque<BlockPos>) get(RainEffects.class, rain, "scanQueue");
    }
    private static Object get(Class<?> type, Object object, String name) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(object);
    }
    private static void set(Class<?> type, Object object, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    private static Object invoke(Object object, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = object.getClass().getDeclaredMethod(name, types); method.setAccessible(true); return method.invoke(object, args);
    }
    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }
    private static void check(boolean condition, String message) {
        assertions++; if (!condition) throw new AssertionError(message);
    }
}
