package com.mentalfrostbyte.jello.util.client.recording;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Conservative attribution: an actual local attack must precede an explicit server death status. */
final class KillTracker {
    static final long ATTRIBUTION_WINDOW_MILLIS = 10_000;
    private static final int MAX_TARGETS = 128;
    private final Map<UUID, Attack> attacks = new LinkedHashMap<>();
    private final List<Marker> kills = new ArrayList<>();

    void attack(UUID player, String name, long timeMillis) {
        if (player == null || name == null || timeMillis < 0) return;
        attacks.entrySet().removeIf(entry -> timeMillis - entry.getValue().timeMillis > ATTRIBUTION_WINDOW_MILLIS);
        attacks.remove(player);
        attacks.put(player, new Attack(name, timeMillis));
        while (attacks.size() > MAX_TARGETS) attacks.remove(attacks.keySet().iterator().next());
    }

    Marker confirmedDeath(UUID player, long timeMillis) {
        Attack attack = attacks.remove(player);
        if (attack == null || timeMillis < attack.timeMillis
                || timeMillis - attack.timeMillis > ATTRIBUTION_WINDOW_MILLIS) return null;
        Marker marker = new Marker(timeMillis, attack.name);
        kills.add(marker);
        return marker;
    }

    List<Marker> markers() { return List.copyOf(kills); }
    record Marker(long timeMillis, String name) { }
    private record Attack(String name, long timeMillis) { }
}
