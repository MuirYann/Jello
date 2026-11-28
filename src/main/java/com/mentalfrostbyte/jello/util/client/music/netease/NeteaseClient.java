package com.mentalfrostbyte.jello.util.client.music.netease;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

   
                                                     
  
                                                       
       
                                                                                            
                                                                                           
                                                                                             
                                                                                             
        
  
                                                                       
   
public class NeteaseClient {
    private static final List<String> DEFAULT_BASES = List.of(
            "https://musicapi.mingqwq.top",
            "https://ncm-api.vercel.app",
            "https://netease-cloud-music-api-sigma-five.vercel.app"
    );

    private static final String WAPI_BASE = "https://music.163.com";
    private static final String WAPI_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final String GATEWAY_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final long GATEWAY_COOLDOWN_MS = 60_000L;
    private static final Set<String> COOKIE_ATTRIBUTES = Set.of(
            "max-age", "expires", "path", "domain", "samesite", "httponly", "secure",
            "version", "comment", "commenturl", "port", "discard", "priority"
    );

    private final Map<String, Long> cooldownUntil = new ConcurrentHashMap<>();
    private final String[] baseOverride = new String[1];
    private volatile String cookie;
    private volatile String weapiBaseCookies = "";
    private volatile boolean weapiCookiesReady;

    private volatile String lastError;
    private volatile String lastUrlReason;

                                                                                

    public String getLastError() {
        return this.lastError;
    }

    public String getLastUrlReason() {
        return this.lastUrlReason;
    }

    public String getCookie() {
        return this.cookie;
    }

    public void setBaseOverride(String base) {
        this.baseOverride[0] = base == null ? null : base.trim();
    }

    public boolean hasSession() {
        return this.cookie != null && !this.cookie.isBlank();
    }

    public void setCookie(String raw) {
        this.cookie = normalizeCookie(raw);
    }

    public void clearCookie() {
        this.cookie = null;
    }

       
                                                                                                 
                                                                                             
                                                          
       
    public static String normalizeCookie(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }

        Map<String, String> pairs = new LinkedHashMap<>();

        for (String part : raw.split(";")) {
            String token = part.trim();
            int eq = token.indexOf('=');

            if (eq <= 0) {
                continue;
            }

            String name = token.substring(0, eq).trim();
            String value = token.substring(eq + 1).trim();

            if (name.isEmpty() || value.isEmpty()
                    || COOKIE_ATTRIBUTES.contains(name.toLowerCase(Locale.ROOT))) {
                continue;
            }

            pairs.put(name, value);
        }

        return pairs.isEmpty() ? null : joinCookie(pairs);
    }

    private static String joinCookie(Map<String, String> pairs) {
        StringBuilder builder = new StringBuilder();

        for (Map.Entry<String, String> entry : pairs.entrySet()) {
            if (builder.length() > 0) {
                builder.append("; ");
            }

            builder.append(entry.getKey()).append('=').append(entry.getValue());
        }

        return builder.toString();
    }

    public static String musicU(String cookie) {
        if (cookie == null) {
            return null;
        }

        for (String part : cookie.split(";")) {
            String token = part.trim();
            if (token.startsWith("MUSIC_U=")) {
                String value = token.substring("MUSIC_U=".length()).trim();
                return value.isEmpty() ? null : value;
            }
        }

        return null;
    }

                                                                               

    private List<String> bases() {
        String override = this.baseOverride[0];
        return override == null || override.isBlank() ? DEFAULT_BASES : List.of(override);
    }

    private JsonObject get(String path, Map<String, String> params) {
        String failure = null;
        List<String> candidates = this.bases();
        long now = System.currentTimeMillis();

        List<String> tryList = new ArrayList<>();
        for (String base : candidates) {
            if (this.cooldownUntil.getOrDefault(base, 0L) <= now) {
                tryList.add(base);
            }
        }

        if (tryList.isEmpty()) {
            tryList = candidates;
        }

        for (String base : tryList) {
            String text;

            try {
                text = request(base, path, params);
            } catch (Throwable throwable) {
                failure = throwable.getMessage();
                text = null;
            }

            if (text != null) {
                JsonObject json = parse(text);

                if (json != null) {
                    this.cooldownUntil.remove(base);
                    this.lastError = null;
                    return json;
                }

                failure = "Gateway did not return JSON";
            }

            this.cooldownUntil.put(base, System.currentTimeMillis() + GATEWAY_COOLDOWN_MS);
        }

        this.lastError = failure == null ? "All gateways unavailable" : failure;
        return null;
    }

    private String request(String base, String path, Map<String, String> params) throws IOException {
        String query = encodeQuery(params);
        URL url = new URL(query.isEmpty() ? base + path : base + path + "?" + query);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();

        try {
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(4_000);
            connection.setReadTimeout(12_000);
            connection.setRequestProperty("User-Agent", GATEWAY_UA);
            connection.setRequestProperty("Referer", "https://music.163.com/");
            connection.setRequestProperty("Accept", "application/json, text/plain, */*");

            if (this.cookie != null) {
                connection.setRequestProperty("Cookie", this.cookie);
            }

            int code = connection.getResponseCode();

            if (code < 200 || code >= 300) {
                this.lastError = "Gateway returned HTTP " + code;
                return null;
            }

            return read(connection.getInputStream());
        } finally {
            connection.disconnect();
        }
    }

    private static String encodeQuery(Map<String, String> params) {
        if (params == null || params.isEmpty()) {
            return "";
        }

        StringBuilder builder = new StringBuilder();

        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (builder.length() > 0) {
                builder.append('&');
            }

            builder.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(entry.getValue() == null ? "" : entry.getValue(), StandardCharsets.UTF_8));
        }

        return builder.toString();
    }

    private static String read(InputStream stream) throws IOException {
        if (stream == null) {
            return null;
        }

        try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;

            while ((read = input.read(buffer)) >= 0) {
                output.write(buffer, 0, read);
            }

            return output.toString(StandardCharsets.UTF_8);
        }
    }

    private static JsonObject parse(String text) {
        if (text == null) {
            return null;
        }

        try {
            JsonElement element = new JsonParser().parse(text);
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

                                                                              

    private void ensureWeapiCookies() {
        if (this.weapiCookiesReady) {
            return;
        }

        synchronized (this) {
            if (this.weapiCookiesReady) {
                return;
            }

            try {
                HttpURLConnection connection = (HttpURLConnection) new URL(WAPI_BASE + "/").openConnection();

                try {
                    connection.setRequestMethod("GET");
                    connection.setConnectTimeout(5_000);
                    connection.setReadTimeout(8_000);
                    connection.setRequestProperty("User-Agent", WAPI_UA);
                    connection.getResponseCode();

                    Map<String, String> extra = new LinkedHashMap<>();

                    for (Map.Entry<String, List<String>> field : connection.getHeaderFields().entrySet()) {
                        if (field.getKey() == null || !"Set-Cookie".equalsIgnoreCase(field.getKey())) {
                            continue;
                        }

                        for (String line : field.getValue()) {
                            String pair = line.split(";")[0];
                            int eq = pair.indexOf('=');

                            if (eq <= 0) {
                                continue;
                            }

                            String name = pair.substring(0, eq).trim();
                            String value = pair.substring(eq + 1).trim();

                            if (!name.isEmpty() && !value.isEmpty()) {
                                extra.put(name, value);
                            }
                        }
                    }

                    this.weapiBaseCookies = joinCookie(extra);
                } finally {
                    connection.disconnect();
                }
            } catch (Throwable ignored) {
                                                                                                     
            }

            this.weapiCookiesReady = true;
        }
    }

    private String weapiCookiePairs() {
        this.ensureWeapiCookies();
        Map<String, String> merged = new LinkedHashMap<>();

        for (String raw : new String[]{this.weapiBaseCookies, this.cookie == null ? "" : this.cookie}) {
            for (String part : raw.split(";")) {
                String token = part.trim();
                int eq = token.indexOf('=');

                if (eq <= 0) {
                    continue;
                }

                String name = token.substring(0, eq).trim();
                String value = token.substring(eq + 1).trim();

                if (!name.isEmpty() && !value.isEmpty()) {
                    merged.put(name, value);
                }
            }
        }

        return joinCookie(merged);
    }

    private JsonObject weapiPost(String path, JsonObject body) {
        HttpURLConnection connection = null;

        try {
            String cookiePairs = this.weapiCookiePairs();
            JsonObject payload = body.deepCopy();

            if (!cookiePairs.isEmpty()) {
                for (String part : cookiePairs.split(";")) {
                    String token = part.trim();

                    if (token.startsWith("__csrf=")) {
                        payload.addProperty("csrf_token", token.substring("__csrf=".length()).trim());
                        break;
                    }
                }
            }

            String[] encrypted = NeteaseCrypto.weapiEncrypt(payload.toString());
            String form = "params=" + URLEncoder.encode(encrypted[0], StandardCharsets.UTF_8)
                    + "&encSecKey=" + URLEncoder.encode(encrypted[1], StandardCharsets.UTF_8);

            connection = (HttpURLConnection) new URL(WAPI_BASE + path).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(15_000);
            connection.setRequestProperty("User-Agent", WAPI_UA);
            connection.setRequestProperty("Referer", WAPI_BASE + "/");
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            connection.setRequestProperty("Accept", "*/*");

            if (!cookiePairs.isEmpty()) {
                connection.setRequestProperty("Cookie", cookiePairs);
            }

            connection.setDoOutput(true);

            try (OutputStream output = connection.getOutputStream()) {
                output.write(form.getBytes(StandardCharsets.UTF_8));
            }

            int code = connection.getResponseCode();

            if (code < 200 || code >= 300) {
                this.lastError = "NetEase API HTTP " + code;
                return null;
            }

            return parse(read(connection.getInputStream()));
        } catch (Throwable throwable) {
            this.lastError = "NetEase API: " + throwable.getMessage();
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

                                                                              

    public List<Song> searchSongs(String keywords, int limit) {
        JsonObject json = this.get("/cloudsearch", Map.of(
                "keywords", keywords,
                "type", "1",
                "limit", String.valueOf(limit),
                "offset", "0"
        ));

        if (json == null) {
            return Collections.emptyList();
        }

        JsonObject result = obj(json, "result");
        return this.enrichSongs(parseSongArray(result == null ? null : result.get("songs")));
    }

    public List<Song> personalizedNewSongs(int limit) {
        JsonObject json = this.get("/personalized/newsong", Map.of("limit", String.valueOf(limit)));

        if (json == null) {
            return Collections.emptyList();
        }

        return this.enrichSongs(parseSongArray(json.get("result")));
    }

    public List<Song> playlistTracks(long playlistId) {
        JsonObject json = this.get("/playlist/detail", Map.of("id", String.valueOf(playlistId)));

        if (json == null) {
            return Collections.emptyList();
        }

        JsonObject playlist = obj(json, "playlist");

        if (playlist == null) {
            return Collections.emptyList();
        }

        return this.enrichSongs(parseSongArray(playlist.get("tracks")));
    }

       
                                                                                                     
                                                                                               
       
    private List<Song> enrichSongs(List<Song> songs) {
        if (songs.isEmpty()) {
            return songs;
        }

        List<Long> ids = new ArrayList<>();

        for (Song song : songs) {
            if (song.artist.isBlank() || song.cover == null || song.cover.isBlank() || song.durationMs <= 0L) {
                ids.add(song.id);
            }
        }

        if (ids.isEmpty()) {
            return songs;
        }

        StringBuilder builder = new StringBuilder();

        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }

            builder.append(ids.get(i));
        }

                                                                                             
        JsonObject json = this.get("/song/detail", Map.of("ids", builder.toString()));

        if (json == null) {
            return songs;
        }

        Map<Long, Song> detail = new HashMap<>();

        for (JsonObject object : array(json.get("songs"))) {
            Song song = parseSong(object);

            if (song != null) {
                detail.put(song.id, song);
            }
        }

        for (Song song : songs) {
            Song full = detail.get(song.id);

            if (full == null) {
                continue;
            }

            if (song.artist.isBlank()) {
                song.artist = full.artist;
            }

            if (song.album.isBlank()) {
                song.album = full.album;
            }

            if ((song.cover == null || song.cover.isBlank()) && full.cover != null) {
                song.cover = full.cover;
            }

            if (song.durationMs <= 0L) {
                song.durationMs = full.durationMs;
            }
        }

        return songs;
    }

    public List<Playlist> userPlaylists(long uid) {
        JsonObject json = this.get("/user/playlist", Map.of(
                "uid", String.valueOf(uid),
                "limit", "100"
        ));

        if (json == null) {
            return Collections.emptyList();
        }

        List<Playlist> result = new ArrayList<>();

        for (JsonObject element : array(json.get("playlist"))) {
            Playlist playlist = new Playlist();
            playlist.id = number(element, "id");
            playlist.name = string(element, "name");
            playlist.cover = https(string(element, "coverImgUrl"));
            playlist.trackCount = (int) number(element, "trackCount");
            result.add(playlist);
        }

        return result;
    }

    public List<Playlist> topLists() {
        JsonObject json = this.get("/toplist", Map.of());

        if (json == null) {
            return Collections.emptyList();
        }

        List<Playlist> result = new ArrayList<>();

        for (JsonObject element : array(json.get("list"))) {
            Playlist playlist = new Playlist();
            playlist.id = number(element, "id");
            playlist.name = string(element, "name");
            playlist.cover = https(string(element, "coverImgUrl"));
            playlist.trackCount = (int) number(element, "trackCount");
            result.add(playlist);
        }

        return result;
    }

                                                                              

    public String songUrl(long id, String level) {
        if (this.hasSession()) {
            String url = this.songUrlWeapi(id, level);

            if (url != null) {
                return url;
            }
        }

        String url = this.songUrlMirror(id, level);

        if (url != null) {
            return url;
        }

        if (!this.hasSession()) {
            return this.songUrlWeapi(id, level);
        }

        return null;
    }

    private String songUrlWeapi(long id, String level) {
        JsonObject body = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add(id);
        body.add("ids", ids);
        body.addProperty("level", level);
        body.addProperty("encodeType", "mp3");

        JsonObject json = this.weapiPost("/weapi/song/enhance/player/url/v1", body);

        if (json == null) {
            return null;
        }

        JsonObject first = array(json.get("data")).isEmpty() ? null : array(json.get("data")).get(0);

        if (first == null) {
            return null;
        }

        String url = string(first, "url");
        int code = (int) number(first, "code");

        if (url.isBlank()) {
            this.lastUrlReason = code == 404
                    ? (this.hasSession()
                    ? "会员曲：当前账号拿不到播放地址"
                    : "会员曲：请先登录有会员的账号")
                    : code == 403 ? "无版权（地区限制）" : "网易云没有返回播放地址 (code=" + code + ")";
            return null;
        }

        this.lastUrlReason = null;
        return url;
    }

    private String songUrlMirror(long id, String level) {
        JsonObject json = this.get("/song/url", Map.of(
                "id", String.valueOf(id),
                "level", level
        ));

        if (json == null) {
            return null;
        }

        List<JsonObject> data = array(json.get("data"));

        if (data.isEmpty()) {
            return null;
        }

        String url = string(data.get(0), "url");
        int code = (int) number(data.get(0), "code");

        if (url.isBlank()) {
            this.lastUrlReason = code == 404 ? "会员曲：该网关不认账号权限" : "无可用播放地址 (code=" + code + ")";
            return null;
        }

        this.lastUrlReason = null;
        return url;
    }

    public String lyric(long id) {
        JsonObject json = this.get("/lyric", Map.of("id", String.valueOf(id)));

        if (json == null && this.hasSession()) {
            JsonObject body = new JsonObject();
            body.addProperty("id", id);
            body.addProperty("lv", -1);
            body.addProperty("kv", -1);
            body.addProperty("tv", -1);
            json = this.weapiPost("/weapi/song/lyric", body);
        }

        if (json == null) {
            return null;
        }

        JsonObject lrc = obj(json, "lrc");
        String text = lrc == null ? null : string(lrc, "lyric");

        JsonObject translated = obj(json, "tlyric");
        String translation = translated == null ? null : string(translated, "lyric");

        if (translation == null || translation.isBlank()) {
            return text;
        }

        return text + "\n" + translation;
    }

                                                                              

    public LoginStatus loginStatus() {
        JsonObject json = this.get("/login/status", Map.of());

        if (json == null) {
            return new LoginStatus(false, null);
        }

        JsonObject data = obj(json, "data");
        JsonObject profileObject = data == null ? null : obj(data, "profile");

        if (profileObject == null) {
            profileObject = obj(json, "profile");
        }

        Profile direct = profileObject == null ? null : parseProfile(profileObject);

        if (direct != null && (direct.userId != 0L || !direct.nickname.isBlank())) {
            return new LoginStatus(true, direct);
        }

        JsonObject account = data == null ? null : obj(data, "account");

        if (account == null) {
            account = obj(json, "account");
        }

        if (account == null) {
            return new LoginStatus(true, null);
        }

        boolean anonymous = bool(account, "anonimousUser");
        long uid = number(account, "id");

        if (anonymous || uid == 0L) {
            return new LoginStatus(true, null);
        }

        return new LoginStatus(true, this.userDetail(uid));
    }

    public Profile userDetail(long uid) {
        JsonObject json = this.get("/user/detail", Map.of("uid", String.valueOf(uid)));

        if (json == null) {
            return null;
        }

        JsonObject profile = obj(json, "profile");

        if (profile == null) {
            Profile fallback = new Profile();
            fallback.userId = uid;
            return fallback;
        }

        Profile result = parseProfile(profile);
        result.level = (int) number(json, "level");
        return result;
    }

    public LoginResult loginWithCookie(String raw) {
        String previous = this.cookie;
        this.setCookie(raw);

        if (!this.hasSession()) {
            this.cookie = previous;
            return LoginResult.failure("Cookie 为空");
        }

        LoginStatus status = this.loginStatus();
        Profile profile = status.profile;

        if (profile != null) {
            return LoginResult.success(this.cookie, profile);
        }

        this.cookie = previous;
        return LoginResult.failure(status.reachable ? "Cookie 无效或已过期" : "网关不可用：" + this.lastError);
    }

    public LoginResult loginByCaptcha(String phone, String captcha) {
        return this.login("/login/cellphone", Map.of(
                "phone", phone,
                "captcha", captcha,
                "countrycode", "86"
        ));
    }

    public LoginResult loginByPassword(String phone, String password) {
        return this.login("/login/cellphone", Map.of(
                "phone", phone,
                "password", password,
                "countrycode", "86"
        ));
    }

    public String sendCaptcha(String phone) {
        JsonObject json = this.get("/captcha/sent", Map.of("phone", phone, "ctcode", "86"));

        if (json == null) {
            return this.lastError == null ? "发送失败" : this.lastError;
        }

        int code = (int) number(json, "code");

        if (code == 200) {
            return null;
        }

        String message = string(json, "message");
        return message.isBlank() ? string(json, "msg") : message;
    }

    public boolean verifyCaptcha(String phone, String captcha) {
        JsonObject json = this.get("/captcha/verify", Map.of(
                "phone", phone,
                "captcha", captcha,
                "ctcode", "86"
        ));

        return json != null && number(json, "code") == 200L;
    }

    private LoginResult login(String path, Map<String, String> params) {
        JsonObject json = this.get(path, params);

        if (json == null) {
            return LoginResult.failure(this.lastError == null ? "请求失败" : this.lastError);
        }

        int code = (int) number(json, "code");

        if (code != 200) {
            String message = string(json, "message");

            if (message.isBlank()) {
                message = string(json, "msg");
            }

            if (message.isBlank()) {
                message = switch (code) {
                    case 400 -> "手机号格式错误";
                    case 501 -> "账号不存在";
                    case 502 -> "密码错误";
                    case 503 -> "需要验证码";
                    case 504 -> "验证码错误或已过期";
                    case 505 -> "该手机号未注册";
                    case -460 -> "网络异常，请稍后再试";
                    default -> "登录失败 (" + code + ")";
                };
            }

            return LoginResult.failure(message);
        }

        String raw = string(json, "cookie");

        if (!raw.isBlank()) {
            this.setCookie(raw);
        }

        JsonObject profileObject = obj(json, "profile");
        Profile profile = profileObject == null ? null : parseProfile(profileObject);

        if (profile == null) {
            this.loginStatus();
            long uid = 0L;

            JsonObject status = this.get("/login/status", Map.of());

            if (status != null) {
                JsonObject data = obj(status, "data");
                JsonObject account = data == null ? null : obj(data, "account");
                uid = account == null ? 0L : number(account, "id");
            }

            if (uid != 0L) {
                profile = this.userDetail(uid);
            }
        }

        return LoginResult.success(this.cookie, profile);
    }

    public void logout() {
        this.get("/logout", Map.of());
        this.cookie = null;
    }

    public String qrKey() {
        JsonObject json = this.get("/login/qr/key", Map.of(
                "timestamp", String.valueOf(System.currentTimeMillis())
        ));

        if (json == null) {
            return null;
        }

        JsonObject data = obj(json, "data");
        return data == null ? null : string(data, "unikey");
    }

       
                                                                          
       
    public String qrImage(String key) {
        JsonObject json = this.get("/login/qr/create", Map.of(
                "key", key,
                "qrimg", "true",
                "timestamp", String.valueOf(System.currentTimeMillis())
        ));

        if (json == null) {
            return null;
        }

        JsonObject data = obj(json, "data");
        return data == null ? null : string(data, "qrimg");
    }

    public QrStatus qrCheck(String key) {
        JsonObject json = this.get("/login/qr/check", Map.of(
                "key", key,
                "timestamp", String.valueOf(System.currentTimeMillis())
        ));

        if (json == null) {
            return new QrStatus(-1, this.lastError, null);
        }

        return new QrStatus(
                (int) number(json, "code"),
                string(json, "message"),
                string(json, "cookie")
        );
    }

                                                                              

    private List<Song> parseSongArray(JsonElement element) {
        List<Song> songs = new ArrayList<>();

        for (JsonObject object : array(element)) {
            Song song = parseSong(object);

            if (song != null) {
                songs.add(song);
            }
        }

        return songs;
    }

    private static Song parseSong(JsonObject object) {
        JsonObject inner = obj(object, "song") != null ? obj(object, "song") : object;
        Song song = new Song();
        song.id = number(inner, "id") != 0L ? number(inner, "id") : number(object, "id");
        song.name = string(inner, "name");
        song.durationMs = number(inner, "duration") > 0L ? number(inner, "duration") : number(inner, "dt");
        song.fee = (int) number(inner, "fee");

        JsonArray artists = arrayOrNull(inner, "artists") != null
                ? arrayOrNull(inner, "artists")
                : arrayOrNull(inner, "ar");
        JsonArray albumArray = arrayOrNull(inner, "album") != null
                ? arrayOrNull(inner, "album")
                : arrayOrNull(inner, "al");

        if (artists != null) {
            for (JsonElement element : artists) {
                if (!element.isJsonObject()) {
                    continue;
                }

                String name = string(element.getAsJsonObject(), "name");

                if (!name.isBlank()) {
                    song.artist = song.artist.isBlank() ? name : song.artist + " / " + name;
                }
            }
        }

        JsonObject album = inner.getAsJsonObject("album") != null
                ? inner.getAsJsonObject("album")
                : inner.getAsJsonObject("al");
        String cover = null;

        if (album != null) {
            song.album = string(album, "name");
            cover = string(album, "picUrl");
        }

        if (cover == null || cover.isBlank()) {
            cover = string(inner, "picUrl");
        }

        if (cover == null || cover.isBlank()) {
            cover = string(object, "picUrl");
        }

        song.cover = https(cover);

        if (song.name.isBlank()) {
            return null;
        }

        return song;
    }

    private static Profile parseProfile(JsonObject object) {
        Profile profile = new Profile();
        profile.userId = number(object, "userId");
        profile.nickname = string(object, "nickname");
        profile.avatar = https(string(object, "avatarUrl"));
        profile.vipType = (int) number(object, "vipType");
        profile.level = (int) number(object, "level");
        return profile;
    }

    private static String https(String url) {
        if (url == null) {
            return null;
        }

        return url.startsWith("http://") ? "https://" + url.substring("http://".length()) : url;
    }

    private static JsonArray arrayOrNull(JsonObject object, String key) {
        if (object == null) {
            return null;
        }

        JsonElement element = object.get(key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : null;
    }

    private static JsonObject obj(JsonObject object, String key) {
        if (object == null) {
            return null;
        }

        JsonElement element = object.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static List<JsonObject> array(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return Collections.emptyList();
        }

        List<JsonObject> result = new ArrayList<>();

        for (JsonElement child : element.getAsJsonArray()) {
            if (child.isJsonObject()) {
                result.add(child.getAsJsonObject());
            }
        }

        return result;
    }

    private static String string(JsonObject object, String key) {
        if (object == null) {
            return "";
        }

        JsonElement element = object.get(key);

        if (element == null || element.isJsonNull()) {
            return "";
        }

        try {
            String value = element.getAsString();
            return value == null ? "" : value;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static long number(JsonObject object, String key) {
        if (object == null) {
            return 0L;
        }

        JsonElement element = object.get(key);

        if (element == null || element.isJsonNull()) {
            return 0L;
        }

        try {
            return element.getAsLong();
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static boolean bool(JsonObject object, String key) {
        if (object == null) {
            return false;
        }

        JsonElement element = object.get(key);

        if (element == null || element.isJsonNull()) {
            return false;
        }

        try {
            return element.getAsBoolean();
        } catch (Throwable ignored) {
            return false;
        }
    }

                                                                              

    public static class Song {
        public long id;
        public String name = "";
        public String artist = "";
        public String album = "";
        public String cover;
        public long durationMs;
        public int fee;

        public String displayTitle() {
            return this.artist.isBlank() ? this.name : this.name + " - " + this.artist;
        }

        @Override
        public String toString() {
            return this.displayTitle();
        }
    }

    public static class Profile {
        public long userId;
        public String nickname = "";
        public String avatar;
        public int vipType;
        public int level;

        public boolean isVip() {
            return this.vipType > 0;
        }
    }

    public static class Playlist {
        public long id;
        public String name = "";
        public String cover;
        public int trackCount;
    }

    public static class LoginResult {
        public final boolean ok;
        public final String message;
        public final String cookie;
        public final Profile profile;

        private LoginResult(boolean ok, String message, String cookie, Profile profile) {
            this.ok = ok;
            this.message = message;
            this.cookie = cookie;
            this.profile = profile;
        }

        public static LoginResult success(String cookie, Profile profile) {
            return new LoginResult(true, null, cookie, profile);
        }

        public static LoginResult failure(String message) {
            return new LoginResult(false, message, null, null);
        }
    }

    public static class LoginStatus {
        public final boolean reachable;
        public final Profile profile;

        public LoginStatus(boolean reachable, Profile profile) {
            this.reachable = reachable;
            this.profile = profile;
        }
    }

    public static class QrStatus {
        public final int code;
        public final String message;
        public final String cookie;

        public QrStatus(int code, String message, String cookie) {
            this.code = code;
            this.message = message == null ? "" : message;
            this.cookie = cookie;
        }

        public boolean expired() {
            return this.code == 800;
        }

        public boolean waitingScan() {
            return this.code == 801;
        }

        public boolean waitingConfirm() {
            return this.code == 802;
        }

        public boolean success() {
            return this.code == 803;
        }
    }
}
