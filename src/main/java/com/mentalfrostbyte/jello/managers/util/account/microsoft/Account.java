package com.mentalfrostbyte.jello.managers.util.account.microsoft;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.util.client.network.microsoft.ElaraMicrosoftAuth;
import com.mentalfrostbyte.jello.util.client.network.microsoft.MicrosoftLoginUtil;
import com.mentalfrostbyte.jello.util.system.network.ImageUtil;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import org.newdawn.slick.opengl.Texture;
import org.newdawn.slick.util.BufferedImageUtil;
import fr.litarvan.openauth.microsoft.MicrosoftAuthResult;
import fr.litarvan.openauth.microsoft.MicrosoftAuthenticationException;
import fr.litarvan.openauth.microsoft.MicrosoftAuthenticator;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;
import org.apache.commons.codec.binary.Base64;
import org.apache.commons.codec.binary.Base64OutputStream;
import org.apache.commons.io.output.ByteArrayOutputStream;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.regex.Pattern;

public class Account {
    private String knownName = "Unknown name";
    private String uuid = "8667ba71-b85a-4004-af54-457a9734eed7";
    private String email;
    private String password;
    private ArrayList<Ban> bans = new ArrayList<>();
    private long lastUsed;
    private final long dateAdded;
    private int useCount;
    private BufferedImage skin;
    private Texture head;
    private Thread skinUpdateThread;

    private String token = "";

    public enum Type {
        OFFLINE,
        MICROSOFT,
        REFRESH,
        ACCESS
    }

    private Type authType = Type.OFFLINE;

    public Account(String email, String password, ArrayList<Ban> bans, String knownName) {
        this.email = email;
        this.password = password;
        this.dateAdded = System.currentTimeMillis();
        this.lastUsed = 0L;
        this.useCount = 0;
        if (bans != null) {
            this.bans = bans;
        }

        if (knownName != null) {
            this.knownName = knownName;
        }
        this.authType = password == null || password.isEmpty() ? Type.OFFLINE : Type.MICROSOFT;
    }

    public Account(String username, String playerID, String token) {
        this(username, playerID, null, null);
        this.token = sanitizeToken(token);
        this.authType = detectTokenType(this.token);
    }

    public Account(String email, String password, ArrayList<Ban> bans) {
        this(email, password, bans, null);
    }

    public Account(String email, String password) {
        this(email, password, null, null);
    }

    public Account(JsonObject json) throws IOException {
        if (json.has("email")) {
            this.email = json.get("email").getAsString();
        }

        if (json.has("password")) {
            this.password = decodeBase64(json.get("password").getAsString());
        }

        if (json.has("token")) {
            this.token = sanitizeToken(decodeBase64(json.get("token").getAsString()));
        }

        if (json.has("bans")) {
            for (var ban : json.getAsJsonArray("bans")) {
                this.bans.add(new Ban(ban.getAsJsonObject()));
            }
        }

        if (json.has("knownName")) {
            this.knownName = json.get("knownName").getAsString();
        }

        if (json.has("knownUUID")) {
            this.uuid = json.get("knownUUID").getAsString();
        }

        if (json.has("dateAdded")) {
            this.dateAdded = json.get("dateAdded").getAsLong();
        } else {
            this.dateAdded = System.currentTimeMillis();
        }

        if (json.has("lastUsed")) {
            this.lastUsed = json.get("lastUsed").getAsLong();
        }

        if (json.has("useCount")) {
            this.useCount = json.get("useCount").getAsInt();
        }

        if (json.has("skin")) {
            byte[] var7 = parseBase64Binary(json.get("skin").getAsString());

            try {
                this.skin = ImageIO.read(new ByteArrayInputStream(var7));
            } catch (IOException var6) {
                throw new IOException(var6);
            }
        }

        if (json.has("authType")) {
            try {
                this.authType = Type.valueOf(json.get("authType").getAsString().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                this.authType = inferAuthType();
            }
        } else {
            this.authType = inferAuthType();
        }
    }

    public static String encodeBase64(String s) {
        byte[] bytes = Base64.encodeBase64(s.getBytes());
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static String decodeBase64(String s) {
        byte[] bytes = Base64.decodeBase64(s.getBytes());
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public Type getAuthType() {
        return this.authType;
    }

    public void setAuthType(Type type) {
        this.authType = type == null ? Type.OFFLINE : type;
    }

    public String getTypeLabel() {
        return switch (this.authType) {
            case OFFLINE -> "Offline";
            case MICROSOFT -> "Microsoft";
            case REFRESH -> "Refresh token";
            case ACCESS -> "Access token";
        };
    }

    private Type inferAuthType() {
        if (this.token != null && !this.token.isEmpty()) {
            return detectTokenType(this.token);
        }
        if (!"Token Account".equals(this.email) && this.password != null && !this.password.isEmpty()) {
            return Type.MICROSOFT;
        }
        return Type.OFFLINE;
    }

    private static Type detectTokenType(String token) {
        if (token == null || token.isEmpty()) {
            return Type.OFFLINE;
        }
        String clean = token.trim();
        if (clean.regionMatches(true, 0, "refresh", 0, 7)
                || clean.startsWith("M.C")
                || clean.startsWith("0.A")
                || clean.length() > 300 && !clean.startsWith("eyJ")) {
            return Type.REFRESH;
        }
        return Type.ACCESS;
    }

    public void updateUsedCount() {
        this.useCount++;
    }

    public ArrayList<Ban> getBans() {
        return this.bans;
    }

    public String getEmail() {
        return this.email;
    }

    public String getKnownName() {
        return this.knownName;
    }

    public String getName() {
        return !this.knownName.equals("Unknown name") ? this.knownName : this.email;
    }

    public String getUUID() {
        return this.uuid;
    }

    public String getFormattedUUID() {
        return this.uuid.replaceAll("-", "");
    }

    public String getPassword() {
        return this.password == null ? "" : this.password;
    }

    public void setPassword(String var1) {
        this.password = var1;
    }

    public void setEmail(String var1) {
        this.email = var1;
    }

    public void setToken(String token) {
        this.token = sanitizeToken(token);
    }

    public String getToken() {
        return this.token == null ? "" : this.token;
    }

    public void registerBan(Ban ban) {
        this.unbanFromServerIP(ban.getServerIP());
        this.bans.add(ban);
    }

    public void unbanFromServerIP(String serverIP) {
        this.bans.removeIf(ban -> ban.getServerIP().equals(serverIP));
    }

    public void setName(String name) {
        this.knownName = name;
        this.skinUpdateThread = null;
    }

    public void setUuid(String var1) {
        this.uuid = var1;
    }

    public Texture setHeadTexture() {
        if (this.head == null) {
            this.head = Resources.head;
            new Thread(() -> {
                String identifier = (this.password == null || this.password.isEmpty()) ? getName() : getFormattedUUID();
                BufferedImage bufferedImage = ImageUtil.loadBufferedImageFromURL("https://mc-heads.net/avatar/" + identifier + "/100");
                if (bufferedImage != null) {
                    Minecraft.getInstance().execute(() -> {
                        try {
                            this.head = BufferedImageUtil.getTexture(getFormattedUUID(), bufferedImage);
                        } catch (IOException e) {
                            System.out.println("Failed to convert buffered image to texture: " + e.getMessage());
                        }
                    });
                }
            }).start();
        }

        return this.head;
    }

    public BufferedImage getSkin() {
        return this.skin;
    }

    public void updateSkin() {
        if (this.skinUpdateThread == null) {
            this.skinUpdateThread = new Thread(() -> {
                try {
                    String identifier = (this.password == null || this.password.isEmpty()) ? getName() : getFormattedUUID();
                    this.skin = ImageIO.read(new URL(ImageUtil.getSkinUrlByID(identifier)));
                } catch (Exception ignored) {
                }
            });
            this.skinUpdateThread.start();
        }
    }

    public Session.Type getAccountType() {
        return this.email.contains("@") ? Session.Type.MOJANG : Session.Type.LEGACY;
    }

    public Session login() throws MicrosoftAuthenticationException {
        try {
            return switch (this.authType) {
                case OFFLINE -> this.loginOffline();
                case ACCESS -> this.loginWithAccessTokenStrict(this.token);
                case REFRESH -> this.loginWithRefreshTokenStrict(this.token);
                case MICROSOFT -> {
                    if (this.token != null && !this.token.isEmpty()) {
                        yield this.loginWithRefreshTokenStrict(this.token);
                    }
                    yield this.loginWithMicrosoftCredentials();
                }
            };
        } catch (ElaraMicrosoftAuth.AuthException e) {
            throw new MicrosoftAuthenticationException(e);
        }
    }

    private Session loginOffline() {
        String name = this.knownName != null && !this.knownName.equals("Unknown name")
                ? this.knownName : this.email;
        UUID offlineUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        this.knownName = name;
        this.uuid = offlineUuid.toString();
        this.lastUsed = System.currentTimeMillis();
        return new Session(name, offlineUuid.toString().replace("-", ""), "0", Session.Type.LEGACY.name());
    }

    private Session loginWithAccessTokenStrict(String accessToken) throws ElaraMicrosoftAuth.AuthException {
        JsonObject profile = ElaraMicrosoftAuth.minecraftProfile(accessToken);
        String name = profile.get("name").getAsString();
        String id = profile.get("id").getAsString();
        UUID uuid = ElaraMicrosoftAuth.parseProfileUuid(id);
        this.knownName = name;
        this.uuid = uuid.toString();
        this.token = sanitizeToken(accessToken);
        this.authType = Type.ACCESS;
        this.updateSkin();
        this.lastUsed = System.currentTimeMillis();
        return new Session(name, uuid.toString().replace("-", ""), accessToken, Session.Type.MOJANG.name());
    }

    private Session loginWithRefreshTokenStrict(String refreshToken) throws ElaraMicrosoftAuth.AuthException {
        ElaraMicrosoftAuth.MicrosoftTokens tokens = ElaraMicrosoftAuth.refreshMicrosoft(refreshToken);
        ElaraMicrosoftAuth.MinecraftAuth auth =
                ElaraMicrosoftAuth.completeXboxChain(tokens.accessToken(), tokens.refreshToken());
        this.token = sanitizeToken(tokens.refreshToken());
        this.knownName = auth.name();
        this.uuid = auth.uuid().toString();
        this.authType = Type.REFRESH;
        this.updateSkin();
        this.lastUsed = System.currentTimeMillis();
        return new Session(auth.name(), auth.uuid().toString().replace("-", ""),
                auth.mcAccessToken(), Session.Type.MOJANG.name());
    }

    private Session loginWithMicrosoftCredentials() throws MicrosoftAuthenticationException {
        if (this.isEmailAValidEmailFormat()) {
            return this.loginOffline();
        }

        MicrosoftAuthenticator authenticator = new MicrosoftAuthenticator();
        MicrosoftAuthResult result = authenticator.loginWithCredentials(this.email, this.password);
        this.setName(result.getProfile().getName());
        this.setUuid(fixUUID(result.getProfile().getId()));
        this.authType = Type.MICROSOFT;
        this.updateSkin();
        this.lastUsed = System.currentTimeMillis();
        return new Session(result.getProfile().getName(), result.getProfile().getId(),
                result.getAccessToken(), Session.Type.MOJANG.name());
    }

    public boolean isPossibleRefreshToken(String token) {
        if (token == null) {
            return false;
        }
        String clean = token.trim();
        return clean.startsWith("M.C")
                || clean.startsWith("0.A")
                || clean.regionMatches(true, 0, "refresh", 0, 7)
                || clean.length() > 300 && !clean.startsWith("eyJ");
    }

    private Session loginWithMinecraftAccessToken(String accessToken) {
        JsonObject profile = fetchProfile(accessToken);
        if (profile == null) {
            return null;
        }

        this.knownName = profile.get("name").getAsString();
        this.uuid = fixUUID(profile.get("id").getAsString());
        this.updateSkin();
        this.lastUsed = System.currentTimeMillis();
        return new Session(this.knownName, this.uuid.replace("-", ""), accessToken, "mojang");
    }

    private Session loginWithMicrosoftRefreshToken(String refreshToken) {
        try {
            MicrosoftLoginUtil.MicrosoftTokenResponse msToken = MicrosoftLoginUtil
                    .acquireMSAccessTokenFromRefreshToken(refreshToken, Runnable::run)
                    .join();
            String xboxAccessToken = MicrosoftLoginUtil
                    .acquireXboxAccessToken(msToken.accessToken(), Runnable::run)
                    .join();
            Map<String, String> xstsData = MicrosoftLoginUtil
                    .acquireXboxXstsToken(xboxAccessToken, Runnable::run)
                    .join();
            MicrosoftLoginUtil.MCAccessTokenResponse mcTokenResponse = MicrosoftLoginUtil
                    .acquireMCAccessToken(xstsData.get("Token"), xstsData.get("uhs"), Runnable::run)
                    .join();
            Session session = MicrosoftLoginUtil.login(mcTokenResponse.accessToken(), mcTokenResponse.uuid(), Runnable::run).join();

            this.token = sanitizeToken(msToken.refreshToken());
            this.knownName = session.getUsername();
            this.uuid = fixUUID(session.getPlayerID());
            this.updateSkin();
            this.lastUsed = System.currentTimeMillis();
            return new Session(this.knownName, this.uuid.replace("-", ""), session.getToken(), "mojang");
        } catch (CompletionException e) {
            throw e;
        }
    }

    private boolean isTokenOnlyAccount() {
        return "Token Account".equals(this.email) && "Token ID".equals(this.password);
    }

    private static String sanitizeToken(String token) {
        if (token == null) {
            return "";
        }

        String sanitized = token.trim().replaceAll("[\r\n]", "");
        if (sanitized.regionMatches(true, 0, "mctoken:", 0, 8)) {
            return sanitized.substring(8).trim();
        }
        if (sanitized.regionMatches(true, 0, "access:", 0, 7)) {
            return sanitized.substring(7).trim();
        }
        if (sanitized.regionMatches(true, 0, "refresh:", 0, 8)) {
            return sanitized.substring(8).trim();
        }
        if (sanitized.regionMatches(true, 0, "refresh_token:", 0, 14)) {
            return sanitized.substring(14).trim();
        }
        return sanitized;
    }




    public static String fixUUID(String uuidString) {
        return uuidString.replaceFirst(
                "(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}+)",
                "$1-$2-$3-$4-$5"
        );
    }

    public static Account offline(String name) {
        Account account = new Account(name, "");
        account.knownName = name;
        account.uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8)).toString();
        account.authType = Type.OFFLINE;
        return account;
    }

    public static Account accessToken(String token, JsonObject profile) throws ElaraMicrosoftAuth.AuthException {
        String name = profile.get("name").getAsString();
        UUID uuid = ElaraMicrosoftAuth.parseProfileUuid(profile.get("id").getAsString());
        Account account = new Account(name, "");
        account.token = sanitizeToken(token);
        account.knownName = name;
        account.uuid = uuid.toString();
        account.authType = Type.ACCESS;
        return account;
    }

    public static Account refreshToken(ElaraMicrosoftAuth.MinecraftAuth auth) {
        Account account = new Account(auth.name(), "");
        account.token = sanitizeToken(auth.refreshToken());
        account.knownName = auth.name();
        account.uuid = auth.uuid().toString();
        account.authType = Type.REFRESH;
        return account;
    }

    public JsonObject toJSON() {
        JsonObject obj = new JsonObject();
        obj.add("bans", this.makeBanJSONArray());
        obj.addProperty("email", this.email);
        obj.addProperty("password", encodeBase64(this.password == null ? "" : this.password));
        obj.addProperty("token", encodeBase64(this.token == null ? "" : this.token));
        obj.addProperty("knownName", this.knownName);
        obj.addProperty("knownUUID", this.uuid);
        obj.addProperty("useCount", this.useCount);
        obj.addProperty("lastUsed", this.lastUsed);
        obj.addProperty("dateAdded", this.dateAdded);
        obj.addProperty("authType", this.authType.name());
        if (this.skin != null) {
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            Base64OutputStream base64OutputStream = new Base64OutputStream(outputStream);
            String skinBase64 = "";

            try {
                ImageIO.write(this.skin, "png", base64OutputStream);
                skinBase64 = outputStream.toString("UTF-8");
            } catch (IOException ex) {
                ex.printStackTrace();
            }

            obj.addProperty("skin", skinBase64);
        }

        return obj;
    }

    public static byte[] parseBase64Binary(String base64String) {
        return Base64.decodeBase64(base64String);
    }

    public JsonArray makeBanJSONArray() {
        JsonArray jsonArray = new JsonArray();

        for (Ban ban : this.bans) {
            jsonArray.add(ban.asJSONObject());
        }

        return jsonArray;
    }

    public int getUseCount() {
        return this.useCount;
    }

    public long getLastUsed() {
        return this.lastUsed;
    }

    public long getDateAdded() {
        return this.dateAdded;
    }

    public Ban getBanInfo(String serverIP) {
        for (Ban ban : this.getBans()) {
            if (ban.getServerIP().equals(serverIP)) {
                return ban;
            }
        }

        return null;
    }

    public boolean isEmailAValidEmailFormat() {
        if (this.getPassword().isEmpty())
            return true;

        Pattern var3 = Pattern.compile("[a-zA-Z0-9_]{2,16}");
        return var3.matcher(this.getEmail()).matches();
    }

    private JsonObject fetchProfile(String accessToken) {
        try {
            URL url = new URL("https://api.minecraftservices.com/minecraft/profile");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Authorization", "Bearer " + accessToken.replaceAll("[\r\n]", ""));
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");

            if (connection.getResponseCode() == 200) {
                BufferedReader in = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String inputLine;
                while ((inputLine = in.readLine()) != null) {
                    response.append(inputLine);
                }
                in.close();
                return JsonParser.parseString(response.toString()).getAsJsonObject();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }
}
