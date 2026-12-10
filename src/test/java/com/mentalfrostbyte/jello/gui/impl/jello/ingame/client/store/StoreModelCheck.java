package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store;

import com.google.gson.JsonObject;
import com.mentalfrostbyte.jello.managers.util.profile.OnlineConfigRepository.Entry;
import com.mentalfrostbyte.jello.managers.util.profile.OnlineConfigRepository.Metadata;
import com.mentalfrostbyte.jello.managers.util.profile.Profile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Offline model checks; no Client singleton, network transport or real configuration directory is used. */
public final class StoreModelCheck {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        installationReceipts();
        metadataAndFiltering();
        unknownActivityAndDisplayCaps();
        responsiveGeometryAndScroll();
        preferencePersistence();
        System.out.println("StoreModelCheck passed (" + assertions + " assertions)");
    }

    private static void installationReceipts() {
        Profile sameName = local("Alpha");
        Entry remote = remote("Alpha.json", Metadata.empty());
        List<StoreCatalog.Item> separate = StoreCatalog.merge(List.of(sameName), List.of(remote), Map.of(), "Tester");
        check(separate.size() == 2, "same-name local and remote remain separate without a receipt");
        check(!online(separate, "Alpha.json").installed(), "filename resemblance cannot claim an installation");
        check(separate.stream().filter(StoreCatalog.Item::mine).count() == 1, "same-name personal config remains Mine");

        Profile renamed = local("Downloaded Copy");
        List<StoreCatalog.Item> installed = StoreCatalog.merge(List.of(sameName, renamed), List.of(remote),
                Map.of(remote.path(), "downloaded copy"), "Tester");
        check(installed.size() == 2, "receipt deduplicates only the installed local copy");
        check(online(installed, "Alpha.json").local() == renamed, "receipt resolves the explicit renamed local config");
        check(!online(installed, "Alpha.json").mine(), "downloaded collection is installed, not personal authorship");
        check(installed.stream().anyMatch(i -> i.local() == sameName && i.mine()), "unrelated same-name local survives receipt matching");

        List<StoreCatalog.Item> stale = StoreCatalog.merge(List.of(sameName), List.of(remote),
                Map.of(remote.path(), "No Longer Present"), "Tester");
        check(!online(stale, "Alpha.json").installed(), "stale receipt cannot claim a missing local copy");
        check(stale.size() == 2, "stale receipt does not hide personal content");
        check(StoreCatalog.merge(List.of(), List.of(), Map.of(), "").isEmpty(), "empty catalogue is a valid state");
        expectImmutable(installed, "merged projection is immutable");
    }

    private static List<StoreCatalog.Item> fixture() {
        List<Profile> locals = List.of(local("Alpha"), local("Renamed"), local("My Build 世界"));
        List<Entry> online = List.of(
                remote("Alpha.json", new Metadata("Ada", "A careful configuration.", "Configs", 10, 1000, false, false, 0)),
                remote("Nebula.profile", new Metadata("Jello Team", "Quiet visual settings.", "Themes", 2500, 3000, true, true, 2)),
                remote("Unknown.json", Metadata.empty()),
                remote("Zero.json", new Metadata("New Author", "A new collection.", "Configs", 0, 0, false, false, 1)));
        return StoreCatalog.merge(locals, online, Map.of("Config/Nebula.profile", "Renamed"), "Tester");
    }

    private static void metadataAndFiltering() {
        List<StoreCatalog.Item> items = fixture();
        check(items.size() == 6, "installed copy merges while unmatched locals remain visible");
        StoreCatalog.Item nebula = online(items, "Nebula.profile");
        check(nebula.title().equals("Nebula") && nebula.author().equals("Jello Team"), "published title and author retained");
        check(nebula.installs() == 2500 && nebula.updatedAt() == 3000 && nebula.artwork() == 2,
                "published metrics and built-in artwork retained");
        check(nebula.featured() && nebula.official(), "only explicit publisher flags mark an official feature");
        check(nebula.activity().equals("2.5k installs"), "known activity uses the published install count");
        StoreCatalog.Item unknown = online(items, "Unknown.json");
        check(unknown.category().equals("Configs") && !unknown.featured() && !unknown.official(),
                "missing metadata has plain defaults");

        List<StoreCatalog.Item> local = filtered(items, StoreCatalog.Tab.LOCAL, StoreCatalog.Filter.ALL, "All", "", StoreCatalog.Sort.NAME);
        check(local.size() == 3 && local.stream().allMatch(StoreCatalog.Item::installed), "Local includes installed remote and personal configs");
        List<StoreCatalog.Item> installed = filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.INSTALLED, "All", "", StoreCatalog.Sort.NAME);
        check(ids(installed).equals(ids(local)), "Installed filter and Local agree on installation state");
        List<StoreCatalog.Item> mine = filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.MINE, "All", "", StoreCatalog.Sort.NAME);
        check(mine.size() == 2 && mine.stream().allMatch(i -> i.remote() == null), "Mine excludes downloaded configs");
        check(mine.stream().allMatch(i -> i.author().equals("Tester")), "personal author comes from current user");
        List<StoreCatalog.Item> featured = filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.FEATURED, "All", "", StoreCatalog.Sort.NAME);
        check(featured.equals(List.of(nebula)), "Featured requires actual metadata");
        check(filtered(items, StoreCatalog.Tab.LOCAL, StoreCatalog.Filter.FEATURED, "themes", "team", StoreCatalog.Sort.NAME)
                .equals(List.of(nebula)), "tab, filter, category and author search compose");
        check(filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.ALL, "Themes", "  NEBULA  ", StoreCatalog.Sort.NAME)
                .equals(List.of(nebula)), "search trims and matches titles case-insensitively");
        check(filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.ALL, null, "jELLo tEaM", StoreCatalog.Sort.NAME)
                .equals(List.of(nebula)), "author search is case-insensitive");
        check(filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.ALL, "All", "themes", StoreCatalog.Sort.NAME)
                .equals(List.of(nebula)), "category text participates in search");
        check(filtered(items, StoreCatalog.Tab.LOCAL, StoreCatalog.Filter.MINE, "All", "世界", StoreCatalog.Sort.NAME).size() == 1,
                "Unicode personal names remain searchable");
        check(filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.ALL, "All", "no-such-result", StoreCatalog.Sort.POPULAR).isEmpty(),
                "empty search does not fabricate results");

        List<StoreCatalog.Item> popular = filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.ALL, "All", null, StoreCatalog.Sort.POPULAR);
        check(popular.get(0).id().equals(nebula.id()) && popular.get(1).title().equals("Alpha") && popular.get(1).installs() == 10,
                "Popular uses actual counts above unknown counts");
        check(popular.get(2).title().equals("Zero") && popular.get(2).installs() == 0,
                "published zero is distinct from unknown activity");
        List<StoreCatalog.Item> newest = filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.ALL, "All", "", StoreCatalog.Sort.NEWEST);
        check(newest.get(0).updatedAt() == 3000 && newest.get(1).updatedAt() == 1000, "Newest uses actual timestamps");
        List<String> names = filtered(items, StoreCatalog.Tab.STORE, StoreCatalog.Filter.ALL, "All", "", StoreCatalog.Sort.NAME)
                .stream().map(StoreCatalog.Item::title).toList();
        List<String> expectedNames = new ArrayList<>(names); expectedNames.sort(String.CASE_INSENSITIVE_ORDER);
        check(names.equals(expectedNames), "Name sorting is alphabetical");
        check(StoreCatalog.categories(items).equals(List.of("All", "Configs", "Themes")), "categories reflect catalogue data");
        check(StoreCatalog.hero(items).equals(List.of(nebula)), "hero favours explicit featured content");
        expectImmutable(popular, "filtered view is immutable");
    }

    private static void unknownActivityAndDisplayCaps() {
        List<StoreCatalog.Item> unknown = StoreCatalog.merge(List.of(local("Personal")),
                List.of(remote("Remote.json", Metadata.empty())), Map.of(), "");
        check(StoreCatalog.top(unknown).isEmpty(), "unknown installs cannot create a Top 10 ranking");
        check(StoreCatalog.trending(unknown).isEmpty(), "unknown timestamps cannot create Trending entries");
        check(unknown.stream().noneMatch(i -> i.activity().contains("installs")), "unknown metrics never display invented counts");
        check(unknown.stream().filter(StoreCatalog.Item::mine).allMatch(i -> i.author().equals("You")), "missing user has neutral local author");
        check(StoreCatalog.hero(unknown).size() == 1 && StoreCatalog.hero(unknown).get(0).remote() != null,
                "hero can discover remote content without falsely marking it featured");
        check(!StoreCatalog.hero(unknown).get(0).featured(), "hero fallback does not mutate publisher metadata");
        List<StoreCatalog.Item> localOnly = StoreCatalog.merge(List.of(local("Personal")), List.of(), Map.of(), null);
        check(StoreCatalog.hero(localOnly).size() == 1 && StoreCatalog.hero(localOnly).get(0).mine(), "local-only hero fallback");
        check(StoreCatalog.hero(List.of()).isEmpty(), "empty hero is safe");

        List<Entry> remote = new ArrayList<>();
        for (int index = 0; index < 15; index++) {
            remote.add(remote("Entry " + index + ".json", new Metadata("Publisher", "", "Configs", index,
                    1000 + index, true, false, index % 3)));
        }
        List<StoreCatalog.Item> known = StoreCatalog.merge(List.of(), remote, Map.of(), "Tester");
        List<StoreCatalog.Item> top = StoreCatalog.top(known), trending = StoreCatalog.trending(known);
        check(top.size() == 10 && top.get(0).installs() == 14 && top.get(9).installs() == 5, "Top 10 bounds real ranked data");
        check(trending.size() == 12 && trending.get(0).updatedAt() == 1014 && trending.get(11).updatedAt() == 1003,
                "Trending bounds and orders real timestamp data");
        check(StoreCatalog.hero(known).size() == 5, "hero bounds the featured carousel");
        check(known.size() == 15 && known.get(0).installs() == 0, "shelf projections do not mutate source data");
        check(StoreCatalog.displayName("TEST.JSON").equals("TEST") && StoreCatalog.displayName("Demo.PROFILE").equals("Demo"),
                "supported filename suffixes are removed case-insensitively");
    }

    private static void responsiveGeometryAndScroll() {
        int[][] viewports = {{1920,1080},{1600,1200},{1440,900},{1280,720},{1024,768},{854,480},{640,360},{390,844},{320,240},{320,200},{256,180}};
        for (int[] viewport : viewports) {
            StoreLayout layout = StoreLayout.fit(viewport[0], viewport[1]);
            String size = viewport[0] + "x" + viewport[1];
            check(layout.x() >= 0 && layout.y() >= 0 && layout.x() + layout.width() <= viewport[0]
                    && layout.y() + layout.height() <= viewport[1], size + " outer window stays inside viewport");
            check(layout.width() <= 850 && layout.height() <= 550, size + " window size cap");
            check(Math.abs(layout.x() * 2 + layout.width() - viewport[0]) <= 1
                    && Math.abs(layout.y() * 2 + layout.height() - viewport[1]) <= 1, size + " window remains centred");
            check(layout.sidebar() >= 0 && layout.sidebar() < layout.width(), size + " sidebar leaves content room");
            check(layout.contentX() >= layout.sidebar() && layout.contentWidth() > 0
                    && layout.contentX() + layout.contentWidth() <= layout.width() - layout.padding(), size + " content stays inside panel");
            check(layout.feedY() >= 0 && layout.feedHeight() > 0 && layout.feedY() + layout.feedHeight() <= layout.height(),
                    size + " feed viewport stays inside panel");
            check(layout.heroHeight() <= 220 && layout.heroHeight() > 0, size + " feature card stays compact");
            float content = layout.heroHeight() + 330;
            float maxScroll = Math.max(0, content - layout.feedHeight());
            check(close(StoreLayout.clampScroll(-50, content, layout.feedHeight()), 0), size + " scroll cannot move before start");
            check(close(StoreLayout.clampScroll(Float.MAX_VALUE, content, layout.feedHeight()), maxScroll), size + " scroll clamps to exact end");
            check(close(StoreLayout.clampScroll(maxScroll / 2, content, layout.feedHeight()), maxScroll / 2), size + " valid scroll position is retained");
        }
        check(StoreLayout.fit(1600,1200).width() == 850 && StoreLayout.fit(1600,1200).height() == 550,
                "desktop Client uses the Maps 850x550 window");
        check(StoreLayout.fit(800,480).width() == 760 && StoreLayout.fit(800,480).height() == 400,
                "short Client shares the Maps viewport margins");
        check(StoreLayout.fit(390,844).iconSidebar() && StoreLayout.fit(390,844).compact(), "narrow viewport enters compact mode");
        check(!StoreLayout.fit(1600,1200).iconSidebar(), "desktop viewport keeps sidebar labels");
        check(StoreLayout.clampScroll(50, 80, 100) == 0 && StoreLayout.clampScroll(-1, 80, 100) == 0,
                "content shorter than viewport has no scroll");
        check(StoreLayout.clampScroll(0, 0, 0) == 0, "empty viewport/content scroll is safe");
        check(StoreLayout.clampScroll(999, 1500, 896) == 604, "horizontal rail uses the same bounded scroll rule");
    }

    private static void preferencePersistence() throws Exception {
        Path target = Path.of("target").toAbsolutePath().normalize();
        Files.createDirectories(target);
        Path scratch = Files.createTempDirectory(target, "store-model-check-");
        try {
            Path file = scratch.resolve("nested").resolve("store.json");
            StorePreferences preferences = new StorePreferences(file);
            preferences.load();
            check(preferences.applyVisuals() && preferences.installations().isEmpty(), "missing preferences use safe defaults");
            preferences.setApplyVisuals(false);
            preferences.recordInstallation("Config/Nebula.profile", "Renamed");
            preferences.recordInstallation("Config/中文.json", "本地副本");
            StorePreferences loaded = new StorePreferences(file); loaded.load();
            check(!loaded.applyVisuals(), "Apply visuals persists across reload");
            check(loaded.installations().equals(Map.of("Config/Nebula.profile", "Renamed", "Config/中文.json", "本地副本")),
                    "Unicode receipts round-trip exactly");
            try { loaded.installations().put("Config/Another.json", "Other"); throw new AssertionError("receipt map must be immutable"); }
            catch (UnsupportedOperationException expected) { assertions++; }
            loaded.setApplyVisuals(true);
            loaded.recordInstallation("Config/Nebula.profile", "A New Name");
            StorePreferences reloaded = new StorePreferences(file); reloaded.load();
            check(reloaded.applyVisuals() && reloaded.installations().get("Config/Nebula.profile").equals("A New Name"),
                    "visuals toggle and receipt replacement survive subsequent saves");
            try (Stream<Path> files = Files.list(file.getParent())) {
                check(files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")), "atomic preference save leaves no temporary file");
            }
            Files.writeString(file, "{\"version\":1,\"applyVisuals\":false,\"installations\":{\"Config/Fresh.json\":\"Fresh\"}}", StandardCharsets.UTF_8);
            reloaded.load();
            check(!reloaded.applyVisuals() && reloaded.installations().equals(Map.of("Config/Fresh.json", "Fresh")),
                    "repeated load replaces stale receipts with current disk state");
            Files.writeString(file, "[]", StandardCharsets.UTF_8);
            expectIo(reloaded::load, "invalid reload surfaces an IOException");
            check(!reloaded.applyVisuals() && reloaded.installations().equals(Map.of("Config/Fresh.json", "Fresh")),
                    "invalid reload preserves previously accepted preferences");
            check(file.toAbsolutePath().normalize().startsWith(scratch.toAbsolutePath().normalize()),
                    "deleted preference fixture is inside the exact scratch tree");
            Files.delete(file);
            reloaded.load();
            check(reloaded.applyVisuals() && reloaded.installations().isEmpty(), "missing file on reload resets stale state");

            Path invalid = scratch.resolve("invalid.json");
            Files.writeString(invalid, "not-json", StandardCharsets.UTF_8);
            expectIo(() -> new StorePreferences(invalid).load(), "invalid preferences surface an IOException");
            Files.writeString(invalid, "x".repeat(256 * 1024 + 1), StandardCharsets.UTF_8);
            expectIo(() -> new StorePreferences(invalid).load(), "oversized preferences are bounded");
            Files.writeString(invalid, "{\"applyVisuals\":\"false\",\"installations\":{\"Elsewhere/A.json\":\"A\",\"Config/A.json\":5}}", StandardCharsets.UTF_8);
            StorePreferences wrongTypes = new StorePreferences(invalid); wrongTypes.load();
            check(wrongTypes.applyVisuals() && wrongTypes.installations().isEmpty(), "invalid optional values do not become false toggles or receipts");

            Path occupied = scratch.resolve("occupied-directory"); Files.createDirectories(occupied);
            StorePreferences failedSave = new StorePreferences(occupied);
            expectIo(() -> failedSave.setApplyVisuals(false), "failed visuals save surfaces an IOException");
            check(failedSave.applyVisuals(), "failed save rolls back the in-memory visuals choice");
            expectIo(() -> failedSave.recordInstallation("Config/A.json", "A"), "failed receipt save surfaces an IOException");
            check(failedSave.installations().isEmpty(), "failed save rolls back the new receipt");
        } finally {
            // Only delete the exact scratch tree created above, after verifying its resolved target.
            Path absoluteScratch = scratch.toAbsolutePath().normalize();
            if (!absoluteScratch.startsWith(target) || !absoluteScratch.getFileName().toString().startsWith("store-model-check-")) {
                throw new IOException("Unexpected scratch cleanup target: " + absoluteScratch);
            }
            try (Stream<Path> paths = Files.walk(absoluteScratch)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static Profile local(String name) {
        return new Profile(name, new JsonObject());
    }

    private static Entry remote(String name, Metadata metadata) {
        return new Entry(name, "Config/" + name,
                "https://raw.githubusercontent.com/Tenyze/Sigma-CN/client-config/Config/" + name.replace(" ", "%20"), 0, metadata);
    }

    private static StoreCatalog.Item online(List<StoreCatalog.Item> items, String filename) {
        return items.stream().filter(item -> item.remote() != null && item.remote().name().equals(filename)).findFirst().orElseThrow();
    }

    private static List<StoreCatalog.Item> filtered(List<StoreCatalog.Item> items, StoreCatalog.Tab tab, StoreCatalog.Filter filter,
                                                   String category, String query, StoreCatalog.Sort sort) {
        return StoreCatalog.filter(items, tab, filter, category, query, sort);
    }

    private static Set<String> ids(List<StoreCatalog.Item> items) {
        return items.stream().map(StoreCatalog.Item::id).collect(Collectors.toSet());
    }

    private static boolean close(float left, float right) { return Math.abs(left - right) < .001F; }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        assertions++;
    }

    private static void expectImmutable(List<StoreCatalog.Item> items, String message) {
        try { items.clear(); throw new AssertionError(message); }
        catch (UnsupportedOperationException expected) { assertions++; }
    }

    @FunctionalInterface private interface IoAction { void run() throws IOException; }

    private static void expectIo(IoAction action, String message) throws IOException {
        try { action.run(); throw new AssertionError(message); }
        catch (IOException expected) { assertions++; }
    }
}
