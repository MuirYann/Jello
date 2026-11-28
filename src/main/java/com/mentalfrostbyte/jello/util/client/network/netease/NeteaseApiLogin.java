package com.mentalfrostbyte.jello.util.client.network.netease;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.awt.image.BufferedImage;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

   
                           
      
                    
                                           
                                   
                                                               
                
      
      
                                           
                                                                      
                                             
                                                     
                                                             
   
public class NeteaseApiLogin {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String RANDOM_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

                                                          

                                               
    private static final Map<String, String> cookieJar = new LinkedHashMap<>();

    private static String nickname = "";
    private static long userId = 0;

                                                       

       
                              
                                                   
      
                                   
       
    public static String getUniKey() {
        return retryOnce(() -> {
            try {
                String uri = "/api/login/qrcode/unikey";

                JsonObject params = new JsonObject();
                params.addProperty("type", 3);

                Map<String, String> result = doEapiRequest(uri, params, CryptoType.PC_EAPI);
                String response = result.get("body");
                ;

                collectResponseCookies(result.get("cookies"), uri);

                JsonObject json = JsonParser.parseString(response).getAsJsonObject();
                if (json.get("code").getAsInt() == 200) {
                    return json.get("unikey").getAsString();
                } else {
                    System.err.println("[NeteaseLogin] getUniKey bad code: " + json.get("code"));
                }
            } catch (Exception e) {
                System.err.println("[NeteaseLogin] getUniKey failed: " + e.getMessage());
                e.printStackTrace();
            }
            return null;
        });
    }

       
                             
                           
      
                                                
                                                   
       
    public static BufferedImage generateQRCode(String uniKey) {
        try {
            String qrUrl = NeteaseConstants.QR_LOGIN_URL_PREFIX + uniKey;
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(qrUrl, BarcodeFormat.QR_CODE, 200, 200);
            int w = matrix.getWidth();
            int h = matrix.getHeight();
            BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    image.setRGB(x, y, matrix.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
                }
            }
            return image;
        } catch (Exception e) {
            System.err.println("[NeteaseLogin] generateQRCode failed: " + e.getMessage());
            e.printStackTrace();
        }
        return null;
    }

       
                      
                                                         
      
                               
                                                    
       
    public static int checkQrLogin(String uniKey) {
        return retryOnce(() -> {
            try {
                String uri = "/api/login/qrcode/client/login";

                JsonObject params = new JsonObject();
                params.addProperty("key", uniKey);
                params.addProperty("type", 3);

                Map<String, String> result = doEapiRequest(uri, params, CryptoType.PC_EAPI);
                String response = result.get("body");
                ;
                ;

                collectResponseCookies(result.get("cookies"), uri);

                JsonObject json = JsonParser.parseString(response).getAsJsonObject();
                int code = json.get("code").getAsInt();
                ;

                if (code == 803) {
                                                     
                    if (json.has("cookie") && !json.get("cookie").isJsonNull()) {
                        String bodyCookie = json.get("cookie").getAsString();
                        if (bodyCookie != null && !bodyCookie.isEmpty()) {
                            parseCookieString(bodyCookie);
                            ;
                        }
                    }
                    saveCookieJar();
                    ;
                    return 803;
                }

                return code;
            } catch (Exception e) {
                System.err.println("[NeteaseLogin] checkQrLogin failed: " + e.getMessage());
                e.printStackTrace();
            }
            return -1;
        });
    }

       
                     
                           
      
                                                
                                                  
       
    public static JsonObject getLoginStatus(String cookie) {
        try {
            if (cookie == null || cookie.isEmpty()) {
                cookie = buildWeapiCookieString();
            }

            JsonObject data = new JsonObject();
            String[] encrypted = NeteaseApiEncrypt.encrypt(data.toString());
            String body = "params=" + urlEncode(encrypted[0])
                    + "&encSecKey=" + urlEncode(encrypted[1]);

            String response = postRequest(
                    NeteaseConstants.WEB_DOMAIN + "/weapi/w/nuser/account/get", body, cookie);
            JsonObject json = JsonParser.parseString(response).getAsJsonObject();

            if (json.has("profile") && !json.get("profile").isJsonNull()) {
                JsonObject profile = json.getAsJsonObject("profile");
                nickname = profile.has("nickname") ? profile.get("nickname").getAsString() : "";
                userId = profile.has("userId") ? profile.get("userId").getAsLong() : 0;
                ;
            }

            return json;
        } catch (Exception e) {
            System.err.println("[NeteaseLogin] getLoginStatus failed: " + e.getMessage());
            e.printStackTrace();
        }
        return null;
    }

                                                        

    public static boolean isLoggedIn() {
        return cookieJar.containsKey("MUSIC_U") && !cookieJar.get("MUSIC_U").isEmpty();
    }

       
                                          
       
    public static String getLoginCookie() {
        return buildWeapiCookieString();
    }

    public static void setLoginCookie(String cookie) {
        if (cookie != null && !cookie.isEmpty()) {
            parseCookieString(cookie);
        }
    }

    public static String getNmtidCookie() {
        String nmtid = cookieJar.get("NMTID");
        return nmtid != null ? "NMTID=" + nmtid : "";
    }

       
                                   
          
                                             
                                          
                                              
      
                          
                                                                       
                                   
       
    public static String getSongUrlEapi(long songId, String level) {
        try {
            com.google.gson.JsonArray ids = new com.google.gson.JsonArray();
            ids.add(songId);

            JsonObject params = new JsonObject();
            params.addProperty("ids", ids.toString());
            params.addProperty("level", level == null ? "exhigh" : level);
            params.addProperty("encodeType", "flac");
            if ("sky".equals(level)) {
                params.addProperty("immerseType", "c51");
            }

            Map<String, String> result = doEapiRequest(
                    "/api/song/enhance/player/url/v1", params, CryptoType.PC_EAPI);
            String response = result.get("body");
            if (response == null || response.isEmpty()) {
                System.err.println("[NeteaseLogin] getSongUrlEapi empty response for " + songId);
                return null;
            }

                                                             
            String trimmed = response.trim();
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
                String decrypted = NeteaseApiEncrypt.eapiDecrypt(trimmed);
                if (decrypted != null && !decrypted.isEmpty()) {
                    response = decrypted;
                }
            }

            JsonObject json = JsonParser.parseString(response).getAsJsonObject();
            if (!json.has("code") || json.get("code").getAsInt() != 200) {
                System.err.println("[NeteaseLogin] getSongUrlEapi bad code: "
                        + (json.has("code") ? json.get("code") : "?")
                        + " resp=" + trimForLog(response));
                return null;
            }

            com.google.gson.JsonArray dataArr = json.getAsJsonArray("data");
            if (dataArr == null || dataArr.size() == 0) return null;

            JsonObject item = dataArr.get(0).getAsJsonObject();
            String url = item.has("url") && !item.get("url").isJsonNull()
                    ? item.get("url").getAsString() : null;
            int fee = item.has("fee") && !item.get("fee").isJsonNull()
                    ? item.get("fee").getAsInt() : 0;
            int code = item.has("code") ? item.get("code").getAsInt() : 0;

            if (url == null || url.isEmpty()) {
                System.err.println("[NeteaseLogin] getSongUrlEapi url=null for " + songId
                        + " fee=" + fee + " itemCode=" + code
                        + " (可能需要会员或该音质不可用)");
                return null;
            }
                                                
            return url;
        } catch (Exception e) {
            System.err.println("[NeteaseLogin] getSongUrlEapi failed: " + e.getMessage());
            return null;
        }
    }

    private static String trimForLog(String s) {
        if (s == null) return "null";
        return s.length() > 400 ? s.substring(0, 400) + "..." : s;
    }

       
                                                                                                 
                                                                   
       
    public static String eapiRequest(String apiUri, JsonObject params) throws IOException {
        Map<String, String> result = doEapiRequest(apiUri, params, CryptoType.PC_EAPI);
        String body = result == null ? null : result.get("body");

        if (body == null || body.isEmpty()) {
            return body;
        }

        String trimmed = body.trim();

        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            String decrypted = NeteaseApiEncrypt.eapiDecrypt(trimmed);

            if (decrypted != null && !decrypted.isEmpty()) {
                return decrypted;
            }
        }

        return body;
    }

    public static String getNickname() {
        return nickname;
    }

    public static long getUserId() {
        return userId;
    }

    public static void logout() {
        cookieJar.clear();
        nickname = "";
        userId = 0;
        try {
            Path cookieFile = getCookieFilePath();
            if (cookieFile != null) {
                Files.deleteIfExists(cookieFile);
            }
        } catch (Exception ignored) {
        }
    }

                                                          

    private enum CryptoType {
        PC_EAPI, ANDROID_EAPI
    }

       
                                  
          
            
                                                
                                              
                      
                               
       
    private static Map<String, String> doEapiRequest(String apiUri, JsonObject params, CryptoType type)
            throws IOException {
        NeteaseDeviceData device = NeteaseDeviceData.getInstance();

                                 
        JsonObject header = new JsonObject();
        if (type == CryptoType.PC_EAPI) {
            header.addProperty("clientSign", device.getClientSign());
            header.addProperty("os", "pc");
            header.addProperty("appver", NeteaseConstants.PC_APP_VER);
            header.addProperty("deviceId", device.getDeviceId());
            header.addProperty("requestId", 0);
            header.addProperty("osver", NeteaseConstants.PC_OS_VER);
        }
                                             

                               
        JsonObject data = new JsonObject();
                 
        for (String key : params.keySet()) {
            data.add(key, params.get(key));
        }
        data.add("header", header);
        data.addProperty("e_r", false);

                               
        String jsonText = new Gson().toJson(data);
        String encryptedParams = NeteaseApiEncrypt.eapiEncrypt(apiUri, jsonText);
        if (encryptedParams == null) {
            throw new IOException("EAPI encryption failed for " + apiUri);
        }
        String body = "params=" + encryptedParams;

                              
        String eapiPath = apiUri.replace("/api/", "/eapi/");
        String domain;
        String userAgent;
        if (type == CryptoType.ANDROID_EAPI) {
            domain = NeteaseConstants.ANDROID_EAPI_DOMAIN;
            userAgent = NeteaseConstants.UA_ANDROID;
        } else {
            domain = NeteaseConstants.PC_EAPI_DOMAIN;
            userAgent = NeteaseConstants.UA_PC_DESKTOP;
        }
        String fullUrl = domain + eapiPath;

                                 
        String cookieStr = buildEapiCookieString(apiUri, type);

                            
        ;
        return postRequestWithHeaders(fullUrl, body, cookieStr, userAgent);
    }

                                                          

       
                              
                                                             
       
    private static String buildEapiCookieString(String uri, CryptoType type) {
        Map<String, String> cookies = new LinkedHashMap<>();

                 
        cookies.put("_ntes_nuid", randomString(16));
        if (!uri.contains("login")) {
            cookies.put("NMTID", randomString(16));
        }

                       
        String csrf = cookieJar.get("__csrf");
        if (csrf != null && !csrf.isEmpty()) cookies.put("__csrf", csrf);
        String musicU = cookieJar.get("MUSIC_U");
        if (musicU != null && !musicU.isEmpty()) cookies.put("MUSIC_U", musicU);
        String nmtid = cookieJar.get("NMTID");
        if (nmtid != null && !nmtid.isEmpty()) cookies.put("NMTID", nmtid);

                    
        if (type == CryptoType.PC_EAPI) {
            cookies.put("os", "pc");
            cookies.put("appver", NeteaseConstants.PC_APP_VER);
            cookies.put("osver", NeteaseConstants.PC_OS_VER);
            cookies.put("WEVNSM", "1.0.0");
        } else {
            cookies.put("os", "android");
            cookies.put("appver", NeteaseConstants.ANDROID_APP_VER);
            cookies.put("osver", NeteaseConstants.ANDROID_OS_VER);
            cookies.put("EVNSM", "1.0.0");
            cookies.put("buildver", NeteaseConstants.ANDROID_BUILD_VER);
            cookies.put("versioncode", NeteaseConstants.ANDROID_VERSION_CODE);
            cookies.put("mobilename", NeteaseConstants.ANDROID_MOBILE_NAME);
            cookies.put("resolution", "2316x1080");
        }
        cookies.put("ntes_kaola_ad", "1");
        cookies.put("channel", "netease");

        return serializeCookies(cookies);
    }

       
                               
       
    private static String buildWeapiCookieString() {
        Map<String, String> cookies = new LinkedHashMap<>();

        cookies.put("_ntes_nuid", randomString(16));
        cookies.put("__remember_me", "true");

                       
        String csrf = cookieJar.get("__csrf");
        if (csrf != null && !csrf.isEmpty()) cookies.put("__csrf", csrf);
        String musicU = cookieJar.get("MUSIC_U");
        if (musicU != null && !musicU.isEmpty()) cookies.put("MUSIC_U", musicU);
        String nmtid = cookieJar.get("NMTID");
        if (nmtid != null && !nmtid.isEmpty()) cookies.put("NMTID", nmtid);

                                               
                         

        return serializeCookies(cookies);
    }

    private static String serializeCookies(Map<String, String> cookies) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(entry.getKey()).append("=").append(entry.getValue());
        }
        return sb.toString();
    }

       
                                             
       
    private static void collectResponseCookies(String setCookieStr, String uri) {
        if (setCookieStr == null || setCookieStr.isEmpty()) return;
        String[] pairs = setCookieStr.split(";\\s*");
        for (String pair : pairs) {
            pair = pair.trim();
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String name = pair.substring(0, eq).trim();
                String value = pair.substring(eq + 1).trim();
                               
                if (!name.equalsIgnoreCase("path") && !name.equalsIgnoreCase("domain")
                        && !name.equalsIgnoreCase("expires") && !name.equalsIgnoreCase("max-age")
                        && !name.equalsIgnoreCase("httponly") && !name.equalsIgnoreCase("secure")
                        && !name.equalsIgnoreCase("samesite")) {
                    cookieJar.put(name, value);
                }
            }
        }
    }

       
                                                                                  
       
    private static void parseCookieString(String cookieStr) {
        if (cookieStr == null || cookieStr.isEmpty()) return;
                    
        cookieStr = cookieStr.replace(";;", ";");
        String[] pairs = cookieStr.split(";\\s*");
        for (String pair : pairs) {
            pair = pair.trim();
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String name = pair.substring(0, eq).trim();
                String value = pair.substring(eq + 1).trim();
                               
                if (!name.equalsIgnoreCase("path") && !name.equalsIgnoreCase("domain")
                        && !name.equalsIgnoreCase("expires") && !name.equalsIgnoreCase("max-age")
                        && !name.equalsIgnoreCase("httponly") && !name.equalsIgnoreCase("secure")
                        && !name.equalsIgnoreCase("samesite")) {
                    cookieJar.put(name, value);
                }
            }
        }
    }

                                                           

       
                                                  
       
    public static void savePersistentCookie() {
        saveCookieJar();
    }

    private static void saveCookieJar() {
        try {
            Path cookieFile = getCookieFilePath();
            if (cookieFile == null) return;
            JsonObject json = new JsonObject();
            JsonObject cookiesJson = new JsonObject();
            for (Map.Entry<String, String> entry : cookieJar.entrySet()) {
                cookiesJson.addProperty(entry.getKey(), entry.getValue());
            }
            json.add("cookies", cookiesJson);
            json.addProperty("nickname", nickname);
            json.addProperty("userId", userId);
            Files.writeString(cookieFile, json.toString(), StandardCharsets.UTF_8);
            ;
        } catch (Exception e) {
            System.err.println("[NeteaseLogin] saveCookieJar failed: " + e.getMessage());
        }
    }

       
                                
      
                                 
       
    public static boolean loadPersistentCookie() {
        try {
            Path cookieFile = getCookieFilePath();
            if (cookieFile == null || !Files.exists(cookieFile)) return false;
            String content = Files.readString(cookieFile, StandardCharsets.UTF_8);
            JsonObject json = JsonParser.parseString(content).getAsJsonObject();

                    
            if (json.has("cookies") && json.get("cookies").isJsonObject()) {
                JsonObject cookiesJson = json.getAsJsonObject("cookies");
                for (String key : cookiesJson.keySet()) {
                    cookieJar.put(key, cookiesJson.get(key).getAsString());
                }
            } else if (json.has("cookie")) {
                                      
                String savedCookie = json.get("cookie").getAsString();
                if (savedCookie != null && !savedCookie.isEmpty()) {
                    parseCookieString(savedCookie);
                }
            }

            nickname = json.has("nickname") ? json.get("nickname").getAsString() : "";
            userId = json.has("userId") ? json.get("userId").getAsLong() : 0;

            if (!isLoggedIn()) return false;

                                 
            new Thread(() -> {
                try {
                    JsonObject status = getLoginStatus(null);
                    if (status != null && status.has("profile") && !status.get("profile").isJsonNull()) {
                        ;
                    } else {
                        ;
                        cookieJar.clear();
                        nickname = "";
                        userId = 0;
                        Files.deleteIfExists(cookieFile);
                    }
                } catch (Exception e) {
                    System.err.println("[NeteaseLogin] Cookie validation failed: " + e.getMessage());
                }
            }, "NeteaseLogin-CookieValidation").start();

            return true;
        } catch (Exception e) {
            System.err.println("[NeteaseLogin] loadPersistentCookie failed: " + e.getMessage());
        }
        return false;
    }

    private static Path getCookieFilePath() {
        try {
            File sigma5Dir = new File("sigma5");
            if (!sigma5Dir.exists()) {
                sigma5Dir.mkdirs();
            }
            return sigma5Dir.toPath().resolve("netease_cookie.dat");
        } catch (Exception e) {
            return null;
        }
    }

                                                     

    @FunctionalInterface
    private interface RetrySupplier<T> {
        T get() throws Exception;
    }

    private static <T> T retryOnce(RetrySupplier<T> supplier) {
        try {
            return supplier.get();
        } catch (Exception e) {
            try {
                Thread.sleep(500 + ThreadLocalRandom.current().nextInt(1000));
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            try {
                return supplier.get();
            } catch (Exception e2) {
                System.err.println("[NeteaseLogin] Retry also failed: " + e2.getMessage());
                return null;
            }
        }
    }

                                                          

       
                                          
       
    public static String postRequest(String urlStr, String body, String cookie) throws IOException {
        Map<String, String> result = postRequestWithHeaders(
                urlStr, body, cookie, NeteaseConstants.UA_PC_BROWSER);
        return result.get("body");
    }

       
                                    
       
    public static Map<String, String> postRequestWithHeaders(
            String urlStr, String body, String cookie, String userAgent) throws IOException {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("User-Agent", userAgent);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        conn.setRequestProperty("Referer", "https://music.163.com/");
        conn.setRequestProperty("Origin", "https://music.163.com");

        if (cookie != null && !cookie.isEmpty()) {
            conn.setRequestProperty("Cookie", cookie);
        }

        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
            os.flush();
        }

               
        int status = conn.getResponseCode();
        InputStream is = (status >= 200 && status < 400)
                ? conn.getInputStream() : conn.getErrorStream();

        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        }

                        
        StringBuilder cookieBuilder = new StringBuilder();
        Map<String, List<String>> headers = conn.getHeaderFields();
        List<String> setCookies = null;
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase("Set-Cookie")) {
                setCookies = entry.getValue();
                break;
            }
        }
        if (setCookies != null) {
            for (String sc : setCookies) {
                String kv = sc.split(";")[0];
                if (cookieBuilder.length() > 0) {
                    cookieBuilder.append("; ");
                }
                cookieBuilder.append(kv);
            }
        }

        Map<String, String> result = new HashMap<>();
        result.put("body", sb.toString());
        result.put("cookies", cookieBuilder.toString());
        conn.disconnect();

        return result;
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

       
                                 
       
    private static String randomString(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(RANDOM_CHARS.charAt(RANDOM.nextInt(RANDOM_CHARS.length())));
        }
        return sb.toString();
    }
}
