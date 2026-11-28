package com.mentalfrostbyte.jello.util.client.network.microsoft;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.util.Session;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.RandomStringUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.NameValuePair;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.utils.URIBuilder;
import org.apache.http.client.utils.URLEncodedUtils;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.util.EntityUtils;

import java.awt.*;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public final class MicrosoftLoginUtil {

    public static final RequestConfig REQUEST_CONFIG = RequestConfig
            .custom()
            .setConnectionRequestTimeout(30_000)
            .setConnectTimeout(30_000)
            .setSocketTimeout(30_000)
            .build();
    public static final String CLIENT_ID = "42a60a84-599d-44b2-a7c6-b00cdef1d6a2";
    public static final int PORT = 25575;

    public static final List<OAuthClientConfig> REFRESH_TOKEN_CLIENTS = Arrays.asList(
            new OAuthClientConfig("00000000402b5328", "service::user.auth.xboxlive.com::MBI_SSL"),
            new OAuthClientConfig(CLIENT_ID, "XboxLive.signin offline_access")
    );

    public static void openWebLink(final URI url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(url);
            } else {
                String os = System.getProperty("os.name").toLowerCase();
                if (os.contains("win")) {
                    new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url.toString()).start();
                } else if (os.contains("mac")) {
                    new ProcessBuilder("open", url.toString()).start();
                } else {
                    new ProcessBuilder("xdg-open", url.toString()).start();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static JsonObject postForm(String url, List<NameValuePair> params) throws Exception {
        try (CloseableHttpClient client = HttpClients.createMinimal()) {
            HttpPost request = new HttpPost(URI.create(url));
            request.setConfig(REQUEST_CONFIG);
            request.setHeader("Content-Type", "application/x-www-form-urlencoded");
            request.setHeader("Accept", "application/json");
            request.setEntity(new UrlEncodedFormEntity(params, "UTF-8"));

            org.apache.http.HttpResponse res = client.execute(request);
            String responseBody = EntityUtils.toString(res.getEntity());
            return new JsonParser().parse(responseBody).getAsJsonObject();
        }
    }

    private static JsonObject postJson(String url, JsonObject body) throws Exception {
        try (CloseableHttpClient client = HttpClients.createMinimal()) {
            HttpPost request = new HttpPost(URI.create(url));
            request.setConfig(REQUEST_CONFIG);
            request.setHeader("Content-Type", "application/json");
            request.setHeader("Accept", "application/json");
            request.setEntity(new StringEntity(body.toString()));

            org.apache.http.HttpResponse res = client.execute(request);
            if (res.getEntity() == null) {
                return new JsonObject();
            }
            String responseBody = EntityUtils.toString(res.getEntity());
            return new JsonParser().parse(responseBody).getAsJsonObject();
        }
    }

    private static JsonObject getJson(String url, String bearerToken) throws Exception {
        try (CloseableHttpClient client = HttpClients.createMinimal()) {
            HttpGet request = new HttpGet(URI.create(url));
            request.setConfig(REQUEST_CONFIG);
            request.setHeader("Accept", "application/json");
            if (bearerToken != null && !bearerToken.isEmpty()) {
                request.setHeader("Authorization", "Bearer " + bearerToken);
            }

            org.apache.http.HttpResponse res = client.execute(request);
            if (res.getStatusLine().getStatusCode() == 404) {
                throw new Exception("404 Not Found");
            }
            if (res.getEntity() == null) {
                throw new Exception("Empty response");
            }
            String responseBody = EntityUtils.toString(res.getEntity());
            return new JsonParser().parse(responseBody).getAsJsonObject();
        }
    }

    public static CompletableFuture<String> acquireMSAuthCode(final Executor executor) {
        return acquireMSAuthCode(MicrosoftLoginUtil::openWebLink, executor);
    }

    public static CompletableFuture<String> acquireMSAuthCode(final Consumer<URI> browserAction, final Executor executor) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                final String state = RandomStringUtils.randomAlphanumeric(8);
                final HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
                final CountDownLatch latch = new CountDownLatch(1);
                final AtomicReference<String> authCode = new AtomicReference<>(null);
                final AtomicReference<String> errorMsg = new AtomicReference<>(null);

                server.createContext("/callback", exchange -> {
                    Map<String, String> query = URLEncodedUtils.parse(
                            exchange.getRequestURI().toString().replaceAll("/callback\\?", ""),
                            StandardCharsets.UTF_8
                    ).stream().collect(Collectors.toMap(NameValuePair::getName, NameValuePair::getValue));

                    if (!state.equals(query.get("state"))) {
                        errorMsg.set(String.format("State mismatch! Expected '%s' but got '%s'.", state, query.get("state")));
                    } else if (query.containsKey("code")) {
                        authCode.set(query.get("code"));
                    } else if (query.containsKey("error")) {
                        errorMsg.set(String.format("%s: %s", query.get("error"), query.get("error_description")));
                    }

                    InputStream stream = MicrosoftLoginUtil.class.getResourceAsStream("/callback.html");
                    byte[] response = stream != null ? IOUtils.toByteArray(stream) : new byte[0];
                    exchange.getResponseHeaders().add("Content-Type", "text/html");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                    exchange.getResponseBody().close();
                    latch.countDown();
                });

                URI uri = new URIBuilder("https://login.live.com/oauth20_authorize.srf")
                        .addParameter("client_id", CLIENT_ID)
                        .addParameter("response_type", "code")
                        .addParameter("redirect_uri", String.format("http://localhost:%d/callback", PORT))
                        .addParameter("scope", "XboxLive.signin XboxLive.offline_access")
                        .addParameter("state", state)
                        .addParameter("prompt", "select_account")
                        .build();

                browserAction.accept(uri);
                try {
                    server.start();
                    latch.await();

                    return Optional.ofNullable(authCode.get())
                            .filter(code -> !StringUtils.isBlank(code))
                            .orElseThrow(() -> new Exception(
                                    Optional.ofNullable(errorMsg.get()).orElse("There was no auth code or error description present.")
                            ));
                } finally {
                    server.stop(2);
                }
            } catch (InterruptedException e) {
                throw new CancellationException("Microsoft auth code acquisition was cancelled!");
            } catch (Exception e) {
                throw new CompletionException("Unable to acquire Microsoft auth code!", e);
            }
        }, executor);
    }

    public static CompletableFuture<String> acquireMSAccessToken(final String authCode, final Executor executor) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonObject json = postForm("https://login.live.com/oauth20_token.srf", Arrays.asList(
                        new BasicNameValuePair("client_id", CLIENT_ID),
                        new BasicNameValuePair("grant_type", "authorization_code"),
                        new BasicNameValuePair("code", authCode),
                        new BasicNameValuePair("redirect_uri", String.format("http://localhost:%d/callback", PORT))
                ));

                return Optional.ofNullable(json.get("access_token"))
                        .map(JsonElement::getAsString)
                        .filter(token -> !StringUtils.isBlank(token))
                        .orElseThrow(() -> new Exception(
                                json.has("error") ? String.format("%s: %s", json.get("error").getAsString(), json.get("error_description").getAsString()) 
                                : "There was no access token or error description present."
                        ));
            } catch (Exception e) {
                throw new CompletionException("Unable to acquire Microsoft access token!", e);
            }
        }, executor);
    }

    public static CompletableFuture<MicrosoftTokenResponse> acquireMSAccessTokenFromRefreshToken(final String refreshToken, final Executor executor) {
        return CompletableFuture.supplyAsync(() -> {
            Exception lastError = null;
            for (OAuthClientConfig config : REFRESH_TOKEN_CLIENTS) {
                try {
                    return acquireMSAccessTokenFromRefreshToken(refreshToken, config);
                } catch (Exception e) {
                    lastError = e;
                }
            }
            throw new CompletionException("Unable to refresh Microsoft access token!", lastError);
        }, executor);
    }

    private static MicrosoftTokenResponse acquireMSAccessTokenFromRefreshToken(final String refreshToken, final OAuthClientConfig config) throws Exception {
        JsonObject json = postForm("https://login.live.com/oauth20_token.srf", Arrays.asList(
                new BasicNameValuePair("client_id", config.clientId()),
                new BasicNameValuePair("grant_type", "refresh_token"),
                new BasicNameValuePair("refresh_token", refreshToken),
                new BasicNameValuePair("scope", config.scope())
        ));

        String accessToken = Optional.ofNullable(json.get("access_token"))
                .map(JsonElement::getAsString)
                .filter(token -> !StringUtils.isBlank(token))
                .orElseThrow(() -> new Exception(
                        json.has("error") ? String.format("%s: %s", json.get("error").getAsString(), json.has("error_description") ? json.get("error_description").getAsString() : "")
                        : "There was no access token or error description present."
                ));

        String rotatedRefreshToken = Optional.ofNullable(json.get("refresh_token"))
                .map(JsonElement::getAsString)
                .filter(token -> !StringUtils.isBlank(token))
                .orElse(refreshToken);

        return new MicrosoftTokenResponse(accessToken, rotatedRefreshToken);
    }

    public static CompletableFuture<String> acquireXboxAccessToken(final String accessToken, final Executor executor) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonObject properties = new JsonObject();
                properties.addProperty("AuthMethod", "RPS");
                properties.addProperty("SiteName", "user.auth.xboxlive.com");
                properties.addProperty("RpsTicket", String.format("d=%s", accessToken));
                
                JsonObject entity = new JsonObject();
                entity.add("Properties", properties);
                entity.addProperty("RelyingParty", "http://auth.xboxlive.com");
                entity.addProperty("TokenType", "JWT");

                JsonObject json = postJson("https://user.auth.xboxlive.com/user/authenticate", entity);

                return Optional.ofNullable(json.get("Token"))
                        .map(JsonElement::getAsString)
                        .filter(token -> !StringUtils.isBlank(token))
                        .orElseThrow(() -> new Exception(
                                json.has("XErr") ? String.format("%s: %s", json.get("XErr").getAsString(), json.get("Message").getAsString()) 
                                : "There was no access token or error description present."
                        ));
            } catch (Exception e) {
                throw new CompletionException("Unable to acquire Xbox Live access token!", e);
            }
        }, executor);
    }

    public static CompletableFuture<Map<String, String>> acquireXboxXstsToken(final String accessToken, final Executor executor) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonArray userTokens = new JsonArray();
                userTokens.add(new JsonPrimitive(accessToken));

                JsonObject properties = new JsonObject();
                properties.addProperty("SandboxId", "RETAIL");
                properties.add("UserTokens", userTokens);

                JsonObject entity = new JsonObject();
                entity.add("Properties", properties);
                entity.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
                entity.addProperty("TokenType", "JWT");

                JsonObject json = postJson("https://xsts.auth.xboxlive.com/xsts/authorize", entity);

                return Optional.ofNullable(json.get("Token"))
                        .map(JsonElement::getAsString)
                        .filter(token -> !StringUtils.isBlank(token))
                        .map(token -> {
                            String uhs = json.get("DisplayClaims").getAsJsonObject()
                                    .get("xui").getAsJsonArray()
                                    .get(0).getAsJsonObject()
                                    .get("uhs").getAsString();

                            Map<String, String> result = new HashMap<>();
                            result.put("Token", token);
                            result.put("uhs", uhs);
                            return result;
                        })
                        .orElseThrow(() -> new Exception(
                                json.has("XErr") ? String.format("%s: %s", json.get("XErr").getAsString(), json.get("Message").getAsString()) 
                                : "There was no access token or error description present."
                        ));
            } catch (Exception e) {
                throw new CompletionException("Unable to acquire Xbox Live XSTS token!", e);
            }
        }, executor);
    }

    public static CompletableFuture<MCAccessTokenResponse> acquireMCAccessToken(final String xstsToken, final String userHash, final Executor executor) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonObject entity = new JsonObject();
                entity.addProperty("identityToken", String.format("XBL3.0 x=%s;%s", userHash, xstsToken));

                JsonObject json = postJson("https://api.minecraftservices.com/authentication/login_with_xbox", entity);

                if (json.has("access_token")) {
                    String accessToken = json.get("access_token").getAsString();
                    if (!StringUtils.isBlank(accessToken)) {
                        String uuid = json.has("username") ? json.get("username").getAsString() : "";
                        return new MCAccessTokenResponse(accessToken, uuid);
                    }
                }
                throw new Exception("Unexpected login_with_xbox response: " + json.toString());
            } catch (Exception e) {
                throw new CompletionException("Unable to acquire Minecraft access token!", e);
            }
        }, executor);
    }

    public static CompletableFuture<Session> login(final String mcToken, final String uuid, final Executor executor) {
        return CompletableFuture.supplyAsync(() -> fetchProfile(mcToken, uuid), executor);
    }

    private static Session fetchProfile(String mcToken, String uuid) {
        try {
            JsonObject json = getJson("https://api.minecraftservices.com/minecraft/profile", mcToken);
            if (json.has("id") && json.has("name")) {
                return new Session(
                        json.get("name").getAsString(),
                        json.get("id").getAsString(),
                        mcToken,
                        Session.Type.MOJANG.toString()
                );
            }
        } catch (Exception e) {
            if (e.getMessage().contains("404 Not Found")) {
                throw new CompletionException(new Exception("No Minecraft profile found! Does this Microsoft account own Minecraft: Java Edition?"));
            }
        }

                                                                                                                                                                     
        if (!uuid.isEmpty()) {
            try {
                JsonObject json = getJson("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid, null);
                if (json.has("name") && json.has("id")) {
                    return new Session(
                            json.get("name").getAsString(),
                            uuid,
                            mcToken,
                            Session.Type.MOJANG.toString()
                    );
                }
            } catch (Exception e) {
                                             
            }
        }

        throw new CompletionException(new Exception("No Minecraft profile found! Does this Microsoft account own Minecraft: Java Edition?"));
    }

    public static class MicrosoftTokenResponse {
        private final String accessToken;
        private final String refreshToken;
        public MicrosoftTokenResponse(String accessToken, String refreshToken) {
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
        }
        public String accessToken() { return accessToken; }
        public String refreshToken() { return refreshToken; }
    }

    public static class MCAccessTokenResponse {
        private final String accessToken;
        private final String uuid;
        public MCAccessTokenResponse(String accessToken, String uuid) {
            this.accessToken = accessToken;
            this.uuid = uuid;
        }
        public String accessToken() { return accessToken; }
        public String uuid() { return uuid; }
    }

    public static class OAuthClientConfig {
        private final String clientId;
        private final String scope;
        public OAuthClientConfig(String clientId, String scope) {
            this.clientId = clientId;
            this.scope = scope;
        }
        public String clientId() { return clientId; }
        public String scope() { return scope; }
    }
}
