package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store;

import com.mentalfrostbyte.jello.managers.util.profile.OnlineConfigRepository.Entry;
import com.mentalfrostbyte.jello.managers.util.profile.OnlineConfigRepository.Metadata;
import com.mentalfrostbyte.jello.managers.util.profile.Profile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Data-only catalogue projection. Unknown activity is never turned into invented statistics. */
public final class StoreCatalog {
    public enum Tab { LOCAL, STORE, CREATE }
    public enum Filter { ALL, FEATURED, INSTALLED, MINE }
    public enum Sort { POPULAR, NEWEST, NAME }

    public record Item(String id, String title, String author, String description, String category,
                       long installs, long updatedAt, boolean featured, boolean official, int artwork,
                       Profile local, Entry remote) {
        public boolean installed() { return local != null; }
        public boolean mine() { return local != null && remote == null; }
        public String activity() { return installs < 0 ? installed() ? "Local config" : "Community config" : compact(installs) + " installs"; }
    }

    private StoreCatalog() { }

    public static List<Item> merge(List<Profile> locals, List<Entry> online, Map<String, String> receipts, String user) {
        List<Item> items = new ArrayList<>();
        Set<Profile> matched = new HashSet<>();
        for (Entry entry : online) {
            String installedName = receipts.get(entry.path());
            Profile local = installedName == null ? null : locals.stream()
                    .filter(p -> p.profileName != null && p.profileName.equalsIgnoreCase(installedName)).findFirst().orElse(null);
            if (local != null) matched.add(local);
            Metadata m = entry.metadata();
            String title = displayName(entry.name());
            items.add(new Item("online:" + entry.path(), title, m.author().isBlank() ? "Sigma community" : m.author(),
                    m.description().isBlank() ? "A community configuration for Jello. Install it to your local collection, then apply it when you are ready." : m.description(),
                    m.category().isBlank() ? "Configs" : m.category(), m.installs(), m.updatedAt(), m.featured(), m.official(),
                    m.artwork(), local, entry));
        }
        for (Profile local : locals) {
            if (local == null || matched.contains(local)) continue;
            String title = local.profileName == null ? "Unnamed config" : local.profileName;
            items.add(new Item("local:" + title.toLowerCase(Locale.ROOT), title, user == null || user.isBlank() ? "You" : user,
                    "Your saved Jello configuration. Apply it with its visuals, or keep your current HUD, theme and rendering settings.",
                    "Configs", -1, 0, false, false, Math.floorMod(title.hashCode(), 3), local, null));
        }
        return List.copyOf(items);
    }

    public static List<Item> filter(List<Item> items, Tab tab, Filter filter, String category, String query, Sort sort) {
        String needle = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        Comparator<Item> order = switch (sort) {
            case NAME -> Comparator.comparing(Item::title, String.CASE_INSENSITIVE_ORDER);
            case NEWEST -> Comparator.comparingLong(Item::updatedAt).reversed().thenComparing(Item::title, String.CASE_INSENSITIVE_ORDER);
            case POPULAR -> Comparator.comparingLong(Item::installs).reversed().thenComparing(Item::title, String.CASE_INSENSITIVE_ORDER);
        };
        return items.stream().filter(item -> tab != Tab.LOCAL || item.installed())
                .filter(item -> switch (filter) {
                    case ALL -> true; case FEATURED -> item.featured(); case INSTALLED -> item.installed(); case MINE -> item.mine();
                })
                .filter(item -> category == null || category.equals("All") || item.category().equalsIgnoreCase(category))
                .filter(item -> needle.isEmpty() || (item.title() + " " + item.author() + " " + item.category()).toLowerCase(Locale.ROOT).contains(needle))
                .sorted(order).toList();
    }

    public static List<Item> hero(List<Item> items) {
        List<Item> selected = items.stream().filter(Item::featured).limit(5).toList();
        if (!selected.isEmpty()) return selected;
        selected = items.stream().filter(i -> i.remote() != null).limit(3).toList();
        return selected.isEmpty() ? items.stream().limit(3).toList() : selected;
    }

    public static List<Item> top(List<Item> items) {
        return items.stream().filter(i -> i.installs() >= 0).sorted(Comparator.comparingLong(Item::installs).reversed())
                .limit(10).toList();
    }

    public static List<Item> trending(List<Item> items) {
        return items.stream().filter(i -> i.updatedAt() > 0).sorted(Comparator.comparingLong(Item::updatedAt).reversed())
                .limit(12).toList();
    }

    public static List<String> categories(List<Item> items) {
        List<String> result = new ArrayList<>(); result.add("All");
        items.stream().map(Item::category).filter(s -> !s.isBlank()).distinct().sorted(String.CASE_INSENSITIVE_ORDER).forEach(result::add);
        return List.copyOf(result);
    }

    public static String displayName(String filename) {
        String lower = filename.toLowerCase(Locale.ROOT);
        return lower.endsWith(".json") ? filename.substring(0, filename.length() - 5)
                : lower.endsWith(".profile") ? filename.substring(0, filename.length() - 8) : filename;
    }

    public static String compact(long count) {
        if (count >= 1_000_000) return String.format(Locale.ROOT, "%.1fm", count / 1_000_000.0).replace(".0", "");
        if (count >= 1_000) return String.format(Locale.ROOT, "%.1fk", count / 1_000.0).replace(".0", "");
        return Long.toString(count);
    }
}
