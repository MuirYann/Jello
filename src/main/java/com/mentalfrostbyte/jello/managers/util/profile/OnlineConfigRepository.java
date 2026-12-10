package com.mentalfrostbyte.jello.managers.util.profile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Read-only catalogue of configuration files. This class never writes or applies a profile. */
public final class OnlineConfigRepository {
    public static final String REPOSITORY_URL = "https://github.com/Tenyze/Sigma-CN";
    public static final String REFERENCE = "client-config";
    public static final String DIRECTORY_URL = REPOSITORY_URL + "/tree/" + REFERENCE + "/Config";
    public static final int MAX_CONFIG_BYTES = 2 * 1024 * 1024;
    private static final int MAX_INDEX_BYTES = 1024 * 1024;
    private static final int MAX_ENTRIES = 1000;
    private static final String RAW_ROOT = "https://raw.githubusercontent.com/Tenyze/Sigma-CN/" + REFERENCE + "/";
    private static final String INDEX_URL = RAW_ROOT + "Config/index.json";
    private static final String CONTENTS_URL = "https://api.github.com/repos/Tenyze/Sigma-CN/contents/Config?ref=" + REFERENCE;
    private final Transport transport;

    /** Optional manifest facts; -1 installs and 0 updatedAt mean that the publisher supplied no value. */
    public record Metadata(String author, String description, String category, long installs, long updatedAt,
                           boolean featured, boolean official, int artwork) {
        private static final Metadata EMPTY = new Metadata("", "", "", -1, 0, false, false, 0);

        public static Metadata empty() {
            return EMPTY;
        }
    }

    public record Entry(String name, String path, String downloadUrl, long size, Metadata metadata) {
        public Entry {
            metadata = metadata == null ? Metadata.empty() : metadata;
        }

        public Entry(String name, String path, String downloadUrl, long size) {
            this(name, path, downloadUrl, size, Metadata.empty());
        }
    }

    @FunctionalInterface
    interface Transport {
        Response get(String url, int limit) throws IOException;
    }

    record Response(int status, String body) { }

    public OnlineConfigRepository() {
        this(OnlineConfigRepository::request);
    }

    OnlineConfigRepository(Transport transport) {
        this.transport = transport;
    }

    /** A raw manifest avoids GitHub's low anonymous API quota. The API supports older catalogues. */
    public List<Entry> listConfigs() throws IOException {
        Response index = this.transport.get(INDEX_URL, MAX_INDEX_BYTES);
        if (index.status() == HttpURLConnection.HTTP_OK) {
            return parseManifest(index.body());
        }
        if (index.status() != HttpURLConnection.HTTP_NOT_FOUND) {
            throw statusError(index.status());
        }

        Response contents = this.transport.get(CONTENTS_URL, MAX_INDEX_BYTES);
        if (contents.status() == HttpURLConnection.HTTP_NOT_FOUND) {
            return List.of();
        }
        if (contents.status() != HttpURLConnection.HTTP_OK) {
            throw statusError(contents.status());
        }
        return parseContents(contents.body());
    }

    public String download(Entry entry) throws IOException {
        if (entry == null) {
            throw new IOException("Select an online configuration first.");
        }
        Entry checked = createEntry(entry.name(), entry.path(), entry.size());
        // Catalogue metadata can never redirect a download to another repository or host.
        if (!checked.downloadUrl().equals(entry.downloadUrl())) {
            throw new IOException("The configuration download address does not match this repository.");
        }
        Response response = this.transport.get(checked.downloadUrl(), MAX_CONFIG_BYTES);
        if (response.status() != HttpURLConnection.HTTP_OK) {
            throw statusError(response.status());
        }
        if (response.body().getBytes(StandardCharsets.UTF_8).length > MAX_CONFIG_BYTES) {
            throw new IOException("Configuration exceeds the 2 MiB download limit.");
        }
        return response.body();
    }

    private static List<Entry> parseManifest(String json) throws IOException {
        try {
            JsonObject manifest = JsonParser.parseString(json).getAsJsonObject();
            if (!manifest.has("version") || !manifest.get("version").isJsonPrimitive()
                    || !manifest.get("version").getAsJsonPrimitive().isNumber()
                    || !manifest.get("version").getAsString().equals("1")
                    || !manifest.has("files") || !manifest.get("files").isJsonArray()) {
                throw new IOException("Unsupported online configuration index.");
            }
            return parseEntries(manifest.getAsJsonArray("files"), false);
        } catch (IllegalStateException | IllegalArgumentException | com.google.gson.JsonParseException e) {
            throw new IOException("The online configuration index is invalid.", e);
        }
    }

    private static List<Entry> parseContents(String json) throws IOException {
        try {
            return parseEntries(JsonParser.parseString(json).getAsJsonArray(), true);
        } catch (IllegalStateException | IllegalArgumentException | com.google.gson.JsonParseException e) {
            throw new IOException("GitHub returned an invalid configuration list.", e);
        }
    }

    private static List<Entry> parseEntries(JsonArray files, boolean githubContents) throws IOException {
        if (files.size() > MAX_ENTRIES) {
            throw new IOException("The online configuration list is too large.");
        }
        List<Entry> entries = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (JsonElement element : files) {
            if (!element.isJsonObject()) {
                throw new IOException("Invalid entry in the online configuration list.");
            }
            JsonObject object = element.getAsJsonObject();
            if (githubContents && !"file".equals(string(object, "type"))) {
                continue;
            }
            String name = string(object, "name");
            String lowerName = name.toLowerCase(Locale.ROOT);
            if (githubContents && (!isConfigName(name) || lowerName.equals("index.json"))) {
                continue;
            }
            if (lowerName.equals("index.json")) {
                throw new IOException("The catalogue index is not a configuration.");
            }
            long size = 0;
            if (object.has("size")) {
                if (!object.get("size").isJsonPrimitive()
                        || !object.get("size").getAsJsonPrimitive().isNumber()) {
                    throw new IOException("Invalid configuration size.");
                }
                try {
                    size = object.get("size").getAsBigDecimal().longValueExact();
                } catch (ArithmeticException e) {
                    throw new IOException("Invalid configuration size.", e);
                }
            }
            Entry checked = createEntry(name, string(object, "path"), size);
            Metadata metadata = githubContents ? Metadata.empty() : parseMetadata(object);
            Entry entry = new Entry(checked.name(), checked.path(), checked.downloadUrl(), checked.size(), metadata);
            if (!names.add(lowerName)) {
                throw new IOException("Duplicate name in the online configuration list: " + name);
            }
            entries.add(entry);
        }
        entries.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(entries);
    }

    private static Metadata parseMetadata(JsonObject object) throws IOException {
        return new Metadata(optionalText(object, "author", 128, false),
                optionalText(object, "description", 2048, true),
                optionalText(object, "category", 64, false),
                optionalLong(object, "installs", -1, -1, Long.MAX_VALUE),
                optionalUpdatedAt(object), optionalBoolean(object, "featured"),
                optionalBoolean(object, "official"), (int) optionalLong(object, "artwork", 0, 0, 2));
    }

    private static String optionalText(JsonObject object, String key, int maxLength, boolean multiline) throws IOException {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) {
            return "";
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw invalidMetadata(key);
        }
        String text = value.getAsString();
        if (text.length() > maxLength || text.codePoints().anyMatch(c ->
                (Character.isISOControl(c) && !(multiline && (c == '\n' || c == '\r' || c == '\t')))
                        || (c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE))) {
            throw invalidMetadata(key);
        }
        return text.strip();
    }

    private static long optionalLong(JsonObject object, String key, long fallback, long minimum, long maximum) throws IOException {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) {
            return fallback;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw invalidMetadata(key);
        }
        try {
            long number = value.getAsBigDecimal().longValueExact();
            if (number < minimum || number > maximum) {
                throw invalidMetadata(key);
            }
            return number;
        } catch (ArithmeticException | NumberFormatException e) {
            throw new IOException("Invalid " + key + " in the online configuration metadata.", e);
        }
    }

    private static long optionalUpdatedAt(JsonObject object) throws IOException {
        JsonElement value = object.get("updatedAt");
        if (value == null || value.isJsonNull()) {
            return 0;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            return optionalLong(object, "updatedAt", 0, 0, Long.MAX_VALUE);
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().length() > 64) {
            throw invalidMetadata("updatedAt");
        }
        try {
            // Requiring an ISO instant with an offset avoids interpreting a publisher's local time zone.
            long millis = Instant.parse(value.getAsString().strip()).toEpochMilli();
            if (millis < 0) {
                throw invalidMetadata("updatedAt");
            }
            return millis;
        } catch (DateTimeException | ArithmeticException e) {
            throw new IOException("Invalid updatedAt in the online configuration metadata.", e);
        }
    }

    private static boolean optionalBoolean(JsonObject object, String key) throws IOException {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) {
            return false;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw invalidMetadata(key);
        }
        return value.getAsBoolean();
    }

    private static IOException invalidMetadata(String key) {
        return new IOException("Invalid " + key + " in the online configuration metadata.");
    }

    private static String string(JsonObject object, String key) throws IOException {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.get(key).getAsJsonPrimitive().isString()) {
            throw new IOException("Missing or invalid " + key + " in the online configuration list.");
        }
        return object.get(key).getAsString();
    }

    private static Entry createEntry(String name, String path, long size) throws IOException {
        if (name == null || !isConfigName(name) || name.equalsIgnoreCase("index.json")
                || name.length() > 128 || name.startsWith(".") || name.contains("..")
                || name.chars().anyMatch(c -> c < 32 || "<>:\"/\\|?*".indexOf(c) >= 0)
                || !("Config/" + name).equals(path)) {
            throw new IOException("Unsafe configuration path in the online list.");
        }
        if (size < 0 || size > MAX_CONFIG_BYTES) {
            throw new IOException("Configuration exceeds the 2 MiB download limit: " + name);
        }
        String encodedName = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        return new Entry(name, path, RAW_ROOT + "Config/" + encodedName, size);
    }

    private static boolean isConfigName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".json") || lower.endsWith(".profile");
    }

    private static IOException statusError(int status) {
        if (status == 403 || status == 429) {
            return new IOException("GitHub denied or rate-limited this request. Please try again later.");
        }
        if (status == 404) {
            return new IOException("This online configuration is no longer available. Refresh the list.");
        }
        return new IOException("GitHub request failed (HTTP " + status + ").");
    }

    private static Response request(String url, int limit) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(15_000);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "SigmaCN-ClientConfig/1");
        connection.setRequestProperty("Accept", "application/vnd.github+json, application/json, text/plain");
        try {
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                return new Response(status, "");
            }
            if (connection.getContentLengthLong() > limit) {
                throw new IOException("GitHub response exceeds the download limit.");
            }
            try (InputStream input = connection.getInputStream()) {
                return new Response(status, readUtf8(input, limit));
            }
        } finally {
            connection.disconnect();
        }
    }

    static String readUtf8(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() > limit - count) {
                throw new IOException("GitHub response exceeds the download limit.");
            }
            output.write(buffer, 0, count);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(output.toByteArray())).toString();
        } catch (CharacterCodingException e) {
            throw new IOException("The downloaded file is not valid UTF-8.", e);
        }
    }
}
