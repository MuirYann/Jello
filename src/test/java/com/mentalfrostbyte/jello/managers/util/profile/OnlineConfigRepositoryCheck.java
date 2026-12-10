package com.mentalfrostbyte.jello.managers.util.profile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

/** Offline checks; the injected transport never opens a socket or initializes Minecraft. */
public final class OnlineConfigRepositoryCheck {
    public static void main(String[] args) throws Exception {
        manifestAndDownload();
        metadataDefaults();
        metadataManifestAndDownload();
        metadataTimestampsAndBounds();
        rejectInvalidMetadata();
        fallbackAndEmpty();
        rejectInvalidCatalogues();
        rejectInvalidDownloads();
        boundedUtf8();
        System.out.println("OnlineConfigRepositoryCheck passed");
    }

    private static void manifestAndDownload() throws Exception {
        int[] calls = {0};
        String content = "{\"name\":\"Sample\",\"modConfig\":{\"mods\":[]}}";
        OnlineConfigRepository repository = new OnlineConfigRepository((url, limit) -> {
            calls[0]++;
            if (url.endsWith("/index.json")) {
                check(limit < OnlineConfigRepository.MAX_CONFIG_BYTES, "smaller catalogue limit");
                return ok("{\"version\":1,\"files\":["
                        + "{\"name\":\"中文 参数.json\",\"path\":\"Config/中文 参数.json\",\"size\":50},"
                        + "{\"name\":\"Alpha.profile\",\"path\":\"Config/Alpha.profile\"}]}");
            }
            check(url.contains("/client-config/Config/"), "pinned branch and folder");
            check(url.endsWith("%E4%B8%AD%E6%96%87%20%E5%8F%82%E6%95%B0.json"), "encoded Unicode filename");
            check(limit == OnlineConfigRepository.MAX_CONFIG_BYTES, "bounded download");
            return ok(content);
        });
        List<OnlineConfigRepository.Entry> entries = repository.listConfigs();
        check(entries.size() == 2 && entries.get(0).name().equals("Alpha.profile"), "sorted catalogue");
        check(repository.download(entries.get(1)).equals(content), "download returns config unchanged");
        check(calls[0] == 2, "raw catalogue avoids contents API");
        try {
            entries.clear();
            throw new AssertionError("catalogue must be immutable");
        } catch (UnsupportedOperationException expected) { }
    }

    private static void metadataDefaults() throws Exception {
        OnlineConfigRepository.Metadata empty = OnlineConfigRepository.Metadata.empty();
        check(empty.author().isEmpty() && empty.description().isEmpty() && empty.category().isEmpty(), "empty text metadata");
        check(empty.installs() == -1 && empty.updatedAt() == 0, "unknown metrics stay unknown");
        check(!empty.featured() && !empty.official() && empty.artwork() == 0, "no invented catalogue flags");
        check(metadataEntry("").metadata().equals(empty), "old manifests have empty metadata");
        check(metadataEntry("\"author\":null,\"description\":null,\"category\":null,\"installs\":null,"
                + "\"updatedAt\":null,\"featured\":null,\"official\":null,\"artwork\":null").metadata().equals(empty),
                "optional JSON null metadata behaves like omission");
        OnlineConfigRepository.Entry old = new OnlineConfigRepository.Entry("A.json", "Config/A.json", "", 0);
        check(old.metadata().equals(empty), "original four-argument source API remains valid");
        check(new OnlineConfigRepository.Entry("A.json", "Config/A.json", "", 0, null).metadata().equals(empty),
                "null record metadata is normalized");
    }

    private static void metadataManifestAndDownload() throws Exception {
        String fields = "\"author\":\"  社区作者  \",\"description\":\"Clean HUD\\nReadable layout.\","
                + "\"category\":\" Theme \",\"installs\":28400,\"updatedAt\":\"2026-12-08T10:15:30.123Z\","
                + "\"featured\":true,\"official\":true,\"artwork\":2,"
                + "\"coverUrl\":\"https://untrusted.example/cover.png\","
                + "\"downloadUrl\":\"https://untrusted.example/other.json\"";
        int[] downloads = {0};
        OnlineConfigRepository repository = new OnlineConfigRepository((url, limit) -> {
            if (url.endsWith("/index.json")) {
                return ok(metadataManifest(fields));
            }
            downloads[0]++;
            check(url.equals("https://raw.githubusercontent.com/Tenyze/Sigma-CN/client-config/Config/A.json"),
                    "metadata never changes the pinned download target");
            return ok("{}");
        });
        OnlineConfigRepository.Entry entry = repository.listConfigs().get(0);
        OnlineConfigRepository.Metadata metadata = entry.metadata();
        check(metadata.author().equals("社区作者") && metadata.category().equals("Theme"), "optional text is trimmed");
        check(metadata.description().equals("Clean HUD\nReadable layout."), "description retains safe multiline text");
        check(metadata.installs() == 28400 && metadata.updatedAt() == Instant.parse("2026-12-08T10:15:30.123Z").toEpochMilli(),
                "published count and ISO timestamp retained");
        check(metadata.featured() && metadata.official() && metadata.artwork() == 2, "publisher flags and built-in artwork retained");
        check(repository.download(entry).equals("{}"), "metadata entry downloads successfully");
        OnlineConfigRepository.Metadata replacement = new OnlineConfigRepository.Metadata("Other", "Other", "Other",
                Long.MAX_VALUE, Long.MAX_VALUE, false, false, 1);
        check(repository.download(new OnlineConfigRepository.Entry(entry.name(), entry.path(), entry.downloadUrl(), entry.size(), replacement))
                .equals("{}"), "download revalidation does not depend on metadata equality");
        expectIo(() -> repository.download(new OnlineConfigRepository.Entry(entry.name(), entry.path(),
                "https://untrusted.example/A.json", entry.size(), metadata)));
        check(downloads[0] == 2, "forged target rejected before contacting the transport");
    }

    private static void metadataTimestampsAndBounds() throws Exception {
        long timestamp = 1796724930123L;
        check(metadataEntry("\"updatedAt\":" + timestamp).metadata().updatedAt() == timestamp, "millisecond timestamp");
        check(metadataEntry("\"updatedAt\":\"2026-12-08T18:15:30.123+08:00\"").metadata().updatedAt()
                == Instant.parse("2026-12-08T10:15:30.123Z").toEpochMilli(), "ISO timezone offset");
        check(metadataEntry("\"updatedAt\":\"1970-01-01T00:00:00Z\",\"installs\":0").metadata().installs() == 0,
                "a published zero remains zero");
        check(metadataEntry("\"installs\":-1").metadata().installs() == -1, "explicit unknown count");
        check(metadataEntry("\"installs\":9223372036854775807,\"updatedAt\":9223372036854775807").metadata().installs()
                == Long.MAX_VALUE, "exact long values do not round through floating point");
        for (int artwork = 0; artwork <= 2; artwork++) {
            check(metadataEntry("\"artwork\":" + artwork).metadata().artwork() == artwork, "built-in artwork index");
        }
        OnlineConfigRepository.Metadata boundaries = metadataEntry("\"author\":\"" + "a".repeat(128) + "\","
                + "\"description\":\"" + "d".repeat(2048) + "\",\"category\":\"" + "c".repeat(64) + "\"").metadata();
        check(boundaries.author().length() == 128 && boundaries.description().length() == 2048 && boundaries.category().length() == 64,
                "text size boundaries accepted");
    }

    private static void rejectInvalidMetadata() throws Exception {
        for (String field : List.of(
                "\"author\":7", "\"author\":[]", "\"author\":\"line\\nbreak\"", "\"author\":\"nul\\u0000\"",
                "\"author\":\"\\ud800\"", "\"author\":\"" + "a".repeat(129) + "\"",
                "\"description\":{}", "\"description\":false", "\"description\":\"bell\\u0007\"",
                "\"description\":\"" + "d".repeat(2049) + "\"",
                "\"category\":true", "\"category\":\"line\\rbreak\"", "\"category\":\"" + "c".repeat(65) + "\"",
                "\"installs\":\"28\"", "\"installs\":true", "\"installs\":{}", "\"installs\":-2", "\"installs\":1.5",
                "\"installs\":9223372036854775808", "\"installs\":1e30",
                "\"updatedAt\":true", "\"updatedAt\":[]", "\"updatedAt\":-1", "\"updatedAt\":1.25",
                "\"updatedAt\":9223372036854775808", "\"updatedAt\":\"not-a-date\"", "\"updatedAt\":\"2026-12-08\"",
                "\"updatedAt\":\"2026-12-08T10:00:00\"", "\"updatedAt\":\"1969-12-31T23:59:59Z\"",
                "\"updatedAt\":\"+999999999-12-31T23:59:59Z\"", "\"updatedAt\":\"" + "0".repeat(65) + "\"",
                "\"featured\":\"true\"", "\"featured\":1", "\"featured\":[]",
                "\"official\":\"false\"", "\"official\":0", "\"official\":{}",
                "\"artwork\":-1", "\"artwork\":3", "\"artwork\":0.5", "\"artwork\":\"1\"", "\"artwork\":false")) {
            expectIo(() -> metadataEntry(field));
        }
    }

    private static OnlineConfigRepository.Entry metadataEntry(String fields) throws IOException {
        return new OnlineConfigRepository((url, limit) -> ok(metadataManifest(fields))).listConfigs().get(0);
    }

    private static String metadataManifest(String fields) {
        return "{\"version\":1,\"files\":[{\"name\":\"A.json\",\"path\":\"Config/A.json\""
                + (fields.isEmpty() ? "" : "," + fields) + "}]}";
    }

    private static void fallbackAndEmpty() throws Exception {
        int[] calls = {0};
        OnlineConfigRepository fallback = new OnlineConfigRepository((url, limit) -> {
            calls[0]++;
            if (url.contains("raw.githubusercontent.com")) {
                return new OnlineConfigRepository.Response(404, "");
            }
            check(url.endsWith("?ref=client-config"), "fallback branch");
            return ok("[{\"type\":\"file\",\"name\":\"README.md\"},"
                    + "{\"type\":\"dir\",\"name\":\"Folder\"},"
                    + "{\"type\":\"file\",\"name\":\"index.json\"},"
                    + "{\"type\":\"file\",\"name\":\"One.json\",\"path\":\"Config/One.json\",\"size\":10,"
                    + "\"download_url\":\"https://untrusted.example/file\",\"installs\":500,"
                    + "\"featured\":true,\"official\":true,\"author\":{}}]");
        });
        List<OnlineConfigRepository.Entry> entries = fallback.listConfigs();
        check(calls[0] == 2 && entries.size() == 1, "contents fallback filters non-configs");
        check(entries.get(0).downloadUrl().startsWith("https://raw.githubusercontent.com/Tenyze/Sigma-CN/"), "derive trusted raw URL");
        check(entries.get(0).metadata().equals(OnlineConfigRepository.Metadata.empty()), "contents fallback keeps metadata unknown");
        OnlineConfigRepository empty = new OnlineConfigRepository((url, limit) -> ok("{\"version\":1,\"files\":[]}"));
        check(empty.listConfigs().isEmpty(), "empty manifest is a valid empty state");
        OnlineConfigRepository missing = new OnlineConfigRepository((url, limit) -> new OnlineConfigRepository.Response(404, ""));
        check(missing.listConfigs().isEmpty(), "unpublished folder is empty");
    }

    private static void rejectInvalidCatalogues() throws Exception {
        for (String json : List.of("{}", "[]", "<html>unavailable</html>",
                "{\"version\":2,\"files\":[]}", "{\"version\":1.5,\"files\":[]}",
                "{\"version\":1,\"files\":[{}]}",
                manifest("../Escape.json", "Config/../Escape.json", "0"),
                manifest("Other.json", "Scripts/Other.json", "0"),
                manifest("Huge.json", "Config/Huge.json", "2097153"),
                manifest("Bad.json", "Config/Bad.json", "-1"),
                manifest("Bad.json", "Config/Bad.json", "0.5"),
                manifest("index.json", "Config/index.json", "0"),
                "{\"version\":1,\"files\":[{\"name\":\"A.json\",\"path\":\"Config/A.json\"},"
                        + "{\"name\":\"a.json\",\"path\":\"Config/a.json\"}]}")) {
            expectIo(() -> new OnlineConfigRepository((url, limit) -> ok(json)).listConfigs());
        }
        for (int status : new int[]{403, 429, 500, 301}) {
            expectIo(() -> new OnlineConfigRepository((url, limit) -> new OnlineConfigRepository.Response(status, "")).listConfigs());
        }
    }

    private static void rejectInvalidDownloads() throws Exception {
        OnlineConfigRepository repository = new OnlineConfigRepository((url, limit) -> ok("{}"));
        expectIo(() -> repository.download(null));
        expectIo(() -> repository.download(new OnlineConfigRepository.Entry("A.json", "Config/A.json", "https://untrusted.example/A.json", 0)));
        expectIo(() -> repository.download(new OnlineConfigRepository.Entry("../A.json", "Config/../A.json", "", 0)));
        OnlineConfigRepository.Entry entry = new OnlineConfigRepository((url, limit) -> ok(manifest("A.json", "Config/A.json", "0"))).listConfigs().get(0);
        expectIo(() -> new OnlineConfigRepository((url, limit) -> new OnlineConfigRepository.Response(404, "")).download(entry));
        String huge = "a".repeat(OnlineConfigRepository.MAX_CONFIG_BYTES + 1);
        expectIo(() -> new OnlineConfigRepository((url, limit) -> ok(huge)).download(entry));
    }

    private static void boundedUtf8() throws Exception {
        byte[] text = "中文".getBytes(StandardCharsets.UTF_8);
        check(OnlineConfigRepository.readUtf8(new ByteArrayInputStream(text), text.length).equals("中文"), "exact UTF-8 limit");
        expectIo(() -> OnlineConfigRepository.readUtf8(new ByteArrayInputStream(text), text.length - 1));
        expectIo(() -> OnlineConfigRepository.readUtf8(new ByteArrayInputStream(new byte[]{(byte) 0xC3, 0x28}), 10));
    }

    private static String manifest(String name, String path, String size) {
        return "{\"version\":1,\"files\":[{\"name\":\"" + name + "\",\"path\":\"" + path + "\",\"size\":" + size + "}]}";
    }

    private static OnlineConfigRepository.Response ok(String json) {
        return new OnlineConfigRepository.Response(200, json);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    @FunctionalInterface
    private interface IoAction {
        void run() throws IOException;
    }

    private static void expectIo(IoAction action) throws Exception {
        try {
            action.run();
            throw new AssertionError("Expected an IOException");
        } catch (IOException expected) { }
    }
}
