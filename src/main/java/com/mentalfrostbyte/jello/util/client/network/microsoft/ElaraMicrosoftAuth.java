package com.mentalfrostbyte.jello.util.client.network.microsoft;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * OAuth/Xbox Live chain used by Elara. Kept independent from the legacy
 * MicrosoftLoginUtil so cookie, refresh and access token paths share one
 * implementation.
 */
public final class ElaraMicrosoftAuth {
    public static class AuthException extends Exception {
        public AuthException(String message) {
            super(message);
        }

        public AuthException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final String MS_AUTHORITY = "https://login.microsoftonline.com/consumers/oauth2/v2.0";
    private static final String CLIENT_ID = "00000000402b5328";
    private static final String SCOPE = "XboxLive.signin offline_access";
    private static final String REDIRECT_URI = "https://login.live.com/oauth20_desktop.srf";

    private static final String XBL_URL = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String MC_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox";
    private static final String MC_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final HttpClient COOKIE_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private ElaraMicrosoftAuth() {
    }

    public record MicrosoftTokens(String accessToken, String refreshToken) {
    }

    public record MinecraftAuth(String name, UUID uuid, String mcAccessToken, String refreshToken, String xuid) {
    }

    public static String codeFromCookies(String cookie) throws AuthException {
        if (cookie == null || cookie.isBlank()) {
            throw new AuthException("Paste a cookie header first.");
        }
        String url = MS_AUTHORITY + "/authorize"
                + "?client_id=" + CLIENT_ID
                + "&response_type=code"
                + "&redirect_uri=" + URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
                + "&scope=" + URLEncoder.encode(SCOPE, StandardCharsets.UTF_8)
                + "&response_mode=query";

        for (int hop = 0; hop < 3; hop++) {
            HttpResponse<String> response = getNoRedirect(url, cookie);
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                String location = response.headers().firstValue("Location").orElse("");
                if (location.isBlank()) {
                    throw new AuthException("Sign-in redirect came back empty.");
                }
                String code = queryParam(location, "code");
                if (code != null && !code.isBlank()) {
                    return code;
                }
                url = location;
                continue;
            }
            throw new AuthException("The cookies did not authenticate. Sign in to login.live.com and copy "
                    + "the Cookie header from a request to that domain again.");
        }
        throw new AuthException("Too many redirects during cookie sign-in.");
    }

    private static HttpResponse<String> getNoRedirect(String url, String cookie) throws AuthException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Cookie", cookie)
                .header("Accept", "text/html,application/xhtml+xml")
                .GET()
                .build();
        try {
            return COOKIE_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AuthException("Network error - check your connection.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthException("Sign-in was interrupted.", e);
        }
    }

    private static String queryParam(String url, String key) {
        int hash = url.indexOf('#');
        if (hash >= 0) {
            url = url.substring(0, hash);
        }
        int question = url.indexOf('?');
        if (question < 0) {
            return null;
        }
        for (String pair : url.substring(question + 1).split("&")) {
            int equals = pair.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            try {
                String name = URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8);
                String value = URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8);
                if (name.equals(key)) {
                    return value;
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    public static MicrosoftTokens tokensFromCode(String code) throws AuthException {
        if (code == null || code.isBlank()) {
            throw new AuthException("The sign-in code came back empty.");
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", CLIENT_ID);
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("redirect_uri", REDIRECT_URI);
        form.put("scope", SCOPE);
        JsonObject json = postForm(MS_AUTHORITY + "/token", form);
        if (!json.has("access_token")) {
            String error = json.has("error_description")
                    ? json.get("error_description").getAsString()
                    : json.has("error") ? json.get("error").getAsString() : "unknown";
            throw new AuthException("Sign-in code was rejected (" + error + ").");
        }
        String refresh = json.has("refresh_token") ? json.get("refresh_token").getAsString() : "";
        return new MicrosoftTokens(json.get("access_token").getAsString(), refresh);
    }

    public static MicrosoftTokens refreshMicrosoft(String refreshToken) throws AuthException {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new AuthException("No refresh token stored for this account.");
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("client_id", CLIENT_ID);
        form.put("refresh_token", refreshToken);
        form.put("scope", SCOPE);
        JsonObject json = postForm(MS_AUTHORITY + "/token", form);
        if (!json.has("access_token")) {
            String error = json.has("error_description")
                    ? json.get("error_description").getAsString()
                    : json.has("error") ? json.get("error").getAsString() : "unknown";
            throw new AuthException("refresh_token was rejected (" + error + ") - sign in again.");
        }
        String newRefresh = json.has("refresh_token") ? json.get("refresh_token").getAsString() : refreshToken;
        return new MicrosoftTokens(json.get("access_token").getAsString(), newRefresh);
    }

    public static MinecraftAuth completeXboxChain(String msAccessToken, String refreshToken) throws AuthException {
        String xblToken = xblToken(msAccessToken);
        Xsts xsts = xstsToken(xblToken);
        String mcToken = minecraftToken(xsts.uhs(), xsts.token());
        JsonObject profile = minecraftProfile(mcToken);
        try {
            String name = profile.get("name").getAsString();
            UUID uuid = parseProfileUuid(profile.get("id").getAsString());
            return new MinecraftAuth(name, uuid, mcToken, refreshToken, xsts.xid());
        } catch (AuthException e) {
            throw e;
        } catch (Exception e) {
            throw new AuthException("This Microsoft account does not own Minecraft.", e);
        }
    }

    private static String xblToken(String msAccessToken) throws AuthException {
        JsonObject properties = new JsonObject();
        properties.addProperty("AuthMethod", "RPS");
        properties.addProperty("SiteName", "user.auth.xboxlive.com");
        properties.addProperty("RpsTicket", "d=" + msAccessToken);
        JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", "http://auth.xboxlive.com");
        body.addProperty("TokenType", "JWT");
        JsonObject json = postJson(XBL_URL, body);
        return extractToken(json);
    }

    private record Xsts(String token, String uhs, String xid) {
    }

    private static Xsts xstsToken(String xblToken) throws AuthException {
        JsonObject properties = new JsonObject();
        properties.addProperty("SandboxId", "RETAIL");
        JsonArray tokens = new JsonArray();
        tokens.add(xblToken);
        properties.add("UserTokens", tokens);
        JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
        body.addProperty("TokenType", "JWT");
        JsonObject json = postJson(XSTS_URL, body);
        try {
            JsonObject xui = json.getAsJsonObject("DisplayClaims").getAsJsonArray("xui").get(0).getAsJsonObject();
            String uhs = xui.get("uhs").getAsString();
            String xid = xui.has("xid") && !xui.get("xid").getAsString().isBlank()
                    ? xui.get("xid").getAsString() : "";
            return new Xsts(extractToken(json), uhs, xid);
        } catch (AuthException e) {
            throw e;
        } catch (Exception e) {
            throw new AuthException("Xbox sign-in came back without identity claims.", e);
        }
    }

    private static String minecraftToken(String uhs, String xstsToken) throws AuthException {
        JsonObject body = new JsonObject();
        body.addProperty("identityToken", "XBL3.0 x=" + uhs + ";" + xstsToken);
        JsonObject json = postJson(MC_LOGIN_URL, body);
        if (!json.has("access_token")) {
            throw new AuthException("Minecraft services rejected the Xbox token.");
        }
        return json.get("access_token").getAsString();
    }

    public static JsonObject minecraftProfile(String mcAccessToken) throws AuthException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(MC_PROFILE_URL))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + mcAccessToken)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response = send(request);
        if (response.statusCode() == 404) {
            throw new AuthException("This account does not own Minecraft (no profile).");
        }
        if (response.statusCode() == 401) {
            throw new AuthException("Access token expired or invalid (HTTP 401).");
        }
        if (response.statusCode() != 200) {
            throw new AuthException("Profile fetch failed (HTTP " + response.statusCode() + ").");
        }
        try {
            return JsonParser.parseString(response.body()).getAsJsonObject();
        } catch (Exception e) {
            throw new AuthException("Malformed profile response.", e);
        }
    }

    public static UUID parseProfileUuid(String id) throws AuthException {
        if (id == null || id.isBlank()) {
            throw new AuthException("The profile came back without an id.");
        }
        String compact = id.trim().toLowerCase(java.util.Locale.ROOT);
        if (compact.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            return UUID.fromString(compact);
        }
        if (compact.matches("[0-9a-f]{32}")) {
            String dashed = compact.substring(0, 8) + "-" + compact.substring(8, 12) + "-"
                    + compact.substring(12, 16) + "-" + compact.substring(16, 20) + "-"
                    + compact.substring(20);
            return UUID.fromString(dashed);
        }
        throw new AuthException("The profile UUID came back malformed: " + compact);
    }

    private static JsonObject postForm(String url, Map<String, String> form) throws AuthException {
        StringBuilder encoded = new StringBuilder();
        for (Map.Entry<String, String> entry : form.entrySet()) {
            if (encoded.length() > 0) {
                encoded.append('&');
            }
            encoded.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(encoded.toString()))
                .build();
        HttpResponse<String> response = send(request);
        try {
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            if (response.statusCode() != 200) {
                String error = json.has("error_description")
                        ? json.get("error_description").getAsString()
                        : json.has("error") ? json.get("error").getAsString() : "HTTP " + response.statusCode();
                throw new AuthException(error);
            }
            return json;
        } catch (AuthException e) {
            throw e;
        } catch (Exception e) {
            throw new AuthException("Malformed response from " + hostOf(url) + ".", e);
        }
    }

    private static JsonObject postJson(String url, JsonObject body) throws AuthException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        HttpResponse<String> response = send(request);
        try {
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            if (response.statusCode() != 200) {
                throw xboxFriendlyError(response, json);
            }
            return json;
        } catch (AuthException e) {
            throw e;
        } catch (Exception e) {
            throw new AuthException("Malformed response from " + hostOf(url) + ".", e);
        }
    }

    private static AuthException xboxFriendlyError(HttpResponse<String> response, JsonObject json) {
        int status = response.statusCode();
        if (status == 409 && json.has("XErr")) {
            long xerr = json.get("XErr").getAsLong();
            if (xerr == 2148916233L) {
                return new AuthException("This Microsoft account has no Xbox profile.");
            }
            if (xerr == 2148916238L) {
                return new AuthException("This is a child account - it cannot play multiplayer.");
            }
            if (xerr == 2148916235L) {
                return new AuthException("Xbox Live is not available in this region.");
            }
            return new AuthException("Xbox sign-in failed (code " + xerr + ").");
        }
        String message = json.has("Message") ? json.get("Message").getAsString() : "";
        return new AuthException("Xbox sign-in failed (HTTP " + status + ")"
                + (message.isBlank() ? "." : ": " + message));
    }

    private static String extractToken(JsonObject json) throws AuthException {
        if (json.has("Token") && !json.get("Token").getAsString().isBlank()) {
            return json.get("Token").getAsString();
        }
        throw new AuthException("Xbox did not return a token.");
    }

    private static HttpResponse<String> send(HttpRequest request) throws AuthException {
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AuthException("Network error - check your connection.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthException("Sign-in was interrupted.", e);
        }
    }

    private static String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (Throwable ignored) {
            return "authentication service";
        }
    }

    public static String mask(String token) {
        if (token == null || token.isBlank()) {
            return "";
        }
        return token.substring(0, Math.min(4, token.length())) + "..." + token.length() + " chars";
    }
}
