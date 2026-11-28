package com.mentalfrostbyte.jello.util.client.network.netease;



import com.google.gson.*;



import java.io.IOException;

import java.net.URLEncoder;

import java.nio.charset.StandardCharsets;

import java.util.ArrayList;

import java.util.HashMap;

import java.util.List;

import java.util.Map;



   

                       

                       

   

public class NeteaseApiSearch {



    private static final String BASE_URL = "https://music.163.com";



                                                        



       

                 

       

    public static class NeteaseTrack {

        public long id;

        public String name;

        public String artist;

        public String album;

        public long duration;      

        public String coverUrl;



        public NeteaseTrack(long id, String name, String artist, String album, long duration, String coverUrl) {

            this.id = id;

            this.name = name;

            this.artist = artist;

            this.album = album;

            this.duration = duration;

            this.coverUrl = coverUrl;

        }



           

                                

           

        public String getDisplayTitle() {

            return artist + " - " + name;

        }



        @Override

        public String toString() {

            return "NeteaseTrack{id=" + id + ", name='" + name + "', artist='" + artist + "'}";

        }

    }



       

                   

       

    public static class NeteaseSongUrl {

        public long id;

        public String url;

        public int br;      

        public String type;                



        public NeteaseSongUrl(long id, String url, int br, String type) {

            this.id = id;

            this.url = url;

            this.br = br;

            this.type = type;

        }

    }



                                                       



       

            

      

                           

                                    

                             

                     

       

    public static List<NeteaseTrack> search(String keyword, int limit, int offset) {

        List<NeteaseTrack> tracks = new ArrayList<>();

        try {

            JsonObject data = new JsonObject();

            data.addProperty("s", keyword);

            data.addProperty("type", 1);        

            data.addProperty("limit", limit);

            data.addProperty("offset", offset);

            data.addProperty("total", true);

            data.addProperty("csrf_token", "");



            String cookie = NeteaseApiLogin.isLoggedIn()

                    ? NeteaseApiLogin.getLoginCookie() : "";



                                                                                         

                                                                    

            String response;

            try {

                response = NeteaseApiLogin.eapiRequest("/api/cloudsearch/pc", data);

                if (response == null || response.isEmpty()) {

                    throw new IOException("empty cloudsearch response");

                }

            } catch (Exception eapiFailure) {

                System.err.println("[NeteaseSearch] eapi search failed, falling back to weapi: "

                        + eapiFailure.getMessage());

                String[] encrypted = NeteaseApiEncrypt.encrypt(data.toString());

                String body = "params=" + urlEncode(encrypted[0])

                        + "&encSecKey=" + urlEncode(encrypted[1]);

                response = NeteaseApiLogin.postRequest(BASE_URL + "/weapi/search/get", body, cookie);

            }



            JsonObject json = JsonParser.parseString(response).getAsJsonObject();

            if (json.get("code").getAsInt() != 200) {

                System.err.println("[NeteaseSearch] Bad response code: " + json.get("code"));

                return tracks;

            }



            JsonObject result = json.getAsJsonObject("result");

            if (result == null || !result.has("songs")) {

                return tracks;

            }



            JsonArray songs = result.getAsJsonArray("songs");

            for (JsonElement elem : songs) {

                JsonObject song = elem.getAsJsonObject();

                long id = song.get("id").getAsLong();

                String name = song.get("name").getAsString();



                           

                String artist = "Unknown";

                if (song.has("artists") && song.getAsJsonArray("artists").size() > 0) {

                    artist = song.getAsJsonArray("artists")

                            .get(0).getAsJsonObject().get("name").getAsString();

                } else if (song.has("ar") && song.getAsJsonArray("ar").size() > 0) {

                    artist = song.getAsJsonArray("ar")

                            .get(0).getAsJsonObject().get("name").getAsString();

                }



                        

                String album = "";

                if (song.has("album") && !song.get("album").isJsonNull()) {

                    album = song.getAsJsonObject("album").get("name").getAsString();

                } else if (song.has("al") && !song.get("al").isJsonNull()) {

                    album = song.getAsJsonObject("al").get("name").getAsString();

                }



                     

                long duration = song.has("duration") ? song.get("duration").getAsLong() : 0;

                if (duration == 0 && song.has("dt")) {

                    duration = song.get("dt").getAsLong();

                }



                           

                String coverUrl = "";

                if (song.has("al") && !song.get("al").isJsonNull()

                        && song.getAsJsonObject("al").has("picUrl")) {

                    coverUrl = song.getAsJsonObject("al").get("picUrl").getAsString();

                } else if (song.has("album") && !song.get("album").isJsonNull()

                        && song.getAsJsonObject("album").has("picUrl")) {

                    coverUrl = song.getAsJsonObject("album").get("picUrl").getAsString();

                }



                tracks.add(new NeteaseTrack(id, name, artist, album, duration, coverUrl));

            }

        } catch (Exception e) {

            System.err.println("[NeteaseSearch] search failed: " + e.getMessage());

            e.printStackTrace();

        }

        return tracks;

    }



       

                                    

       

    public static List<NeteaseTrack> search(String keyword) {

        return search(keyword, 30, 0);

    }



       

                  

      

                                

                     

       

    public static List<NeteaseSongUrl> getSongUrls(long... songIds) {

        List<NeteaseSongUrl> urls = new ArrayList<>();

                                                                     
        try {

            for (long id : songIds) {

                String songUrl = NeteaseApiLogin.getSongUrlEapi(id, "exhigh");

                if (songUrl == null || songUrl.isEmpty()) {

                    songUrl = NeteaseApiLogin.getSongUrlEapi(id, "standard");

                }

                if (songUrl == null || songUrl.isEmpty()) {

                    continue;

                }

                urls.add(new NeteaseSongUrl(id, songUrl, 0, songUrl.contains(".flac") ? "flac" : "mp3"));

            }

        } catch (Exception exception) {

            System.err.println("[NeteaseSearch] eapi getSongUrls failed: " + exception.getMessage());

        }

        if (!urls.isEmpty()) {

            return urls;

        }

        try {

            JsonArray ids = new JsonArray();

            for (long id : songIds) {

                ids.add(id);

            }



            JsonObject data = new JsonObject();

            data.add("ids", ids);

            data.addProperty("level", "standard");

            data.addProperty("encodeType", "mp3");

            data.addProperty("csrf_token", "");



            String[] encrypted = NeteaseApiEncrypt.encrypt(data.toString());

            String body = "params=" + urlEncode(encrypted[0])

                    + "&encSecKey=" + urlEncode(encrypted[1]);



            String cookie = NeteaseApiLogin.isLoggedIn()

                    ? NeteaseApiLogin.getLoginCookie() : "";

            String response = NeteaseApiLogin.postRequest(

                    BASE_URL + "/weapi/song/enhance/player/url/v1", body, cookie);



            JsonObject json = JsonParser.parseString(response).getAsJsonObject();

            if (json.get("code").getAsInt() != 200) {

                System.err.println("[NeteaseSearch] getSongUrls bad code: " + json.get("code"));

                return urls;

            }



            JsonArray dataArr = json.getAsJsonArray("data");

            for (JsonElement elem : dataArr) {

                JsonObject item = elem.getAsJsonObject();

                long id = item.get("id").getAsLong();

                String songUrl = item.has("url") && !item.get("url").isJsonNull()

                        ? item.get("url").getAsString() : null;

                int br = item.has("br") ? item.get("br").getAsInt() : 0;

                String type = item.has("type") && !item.get("type").isJsonNull()

                        ? item.get("type").getAsString() : "mp3";



                if (songUrl != null && !songUrl.isEmpty()) {

                    urls.add(new NeteaseSongUrl(id, songUrl, br, type));

                } else {

                    int fee = item.has("fee") && !item.get("fee").isJsonNull()
                            ? item.get("fee").getAsInt() : -1;
                    int itemCode = item.has("code") ? item.get("code").getAsInt() : -1;
                    System.err.println("[NeteaseSearch] weapi url=null for song " + id
                            + " fee=" + fee + " itemCode=" + itemCode
                            + " loggedIn=" + NeteaseApiLogin.isLoggedIn());

                }

            }

        } catch (Exception e) {

            System.err.println("[NeteaseSearch] getSongUrls failed: " + e.getMessage());

            e.printStackTrace();

        }

        return urls;

    }



       

                                

       

    public static String getSongUrl(long songId) {

        List<NeteaseSongUrl> urls = getSongUrls(songId);

        if (!urls.isEmpty()) {

            return urls.get(0).url;

        }

                                                      
                                                
        String[] levels = {"exhigh", "higher", "standard"};
        for (String level : levels) {
            String eapiUrl = NeteaseApiLogin.getSongUrlEapi(songId, level);
            if (eapiUrl != null && !eapiUrl.isEmpty()) {
                return eapiUrl;
            }
        }

                                                  
                                                          
        String resolved = resolveOuterUrl(songId);
        if (resolved != null) {
            return resolved;
        }

        System.err.println("[NeteaseSearch] Failed to resolve song URL for ID: " + songId
                + " (weapi/eapi returned null and outer/url fallback failed)");
        return null;

    }

       
                                   
                                          
                                        
      
                             
                                 
       
    private static String resolveOuterUrl(long songId) {
        String requestUrl = "https://music.163.com/song/media/outer/url?id=" + songId + ".mp3";
        String cookie = NeteaseApiLogin.isLoggedIn()
                ? NeteaseApiLogin.getLoginCookie() : "";

        try {
            java.net.HttpURLConnection conn =
                    (java.net.HttpURLConnection) new java.net.URL(requestUrl).openConnection();
            conn.setInstanceFollowRedirects(false);              
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            conn.setRequestProperty("Referer", "https://music.163.com/");
            if (!cookie.isEmpty()) {
                conn.setRequestProperty("Cookie", cookie);
            }

            int maxRedirects = 5;
            for (int i = 0; i < maxRedirects; i++) {
                int status = conn.getResponseCode();
                if (status == java.net.HttpURLConnection.HTTP_OK) {
                                  
                    return conn.getURL().toString();
                }
                if (status == java.net.HttpURLConnection.HTTP_MOVED_PERM
                        || status == java.net.HttpURLConnection.HTTP_MOVED_TEMP
                        || status == 307) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (location == null || location.isEmpty()) break;
                    conn = (java.net.HttpURLConnection) new java.net.URL(location).openConnection();
                    conn.setInstanceFollowRedirects(false);
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setRequestMethod("GET");
                    conn.setRequestProperty("User-Agent",
                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
                    continue;
                }
                                   
                conn.disconnect();
                break;
            }
        } catch (Exception e) {
            System.err.println("[NeteaseSearch] resolveOuterUrl failed: " + e.getMessage());
        }
        return null;
    }

    public static Map<Long, NeteaseSongUrl> getSongUrlMap(long... songIds) {

        Map<Long, NeteaseSongUrl> urlMap = new HashMap<>();
        if (songIds == null || songIds.length == 0) {
            return urlMap;
        }

        for (NeteaseSongUrl songUrl : getSongUrls(songIds)) {

            urlMap.put(songUrl.id, songUrl);

        }

        return urlMap;

    }



       

                         

      

                              

                              

       

    public static List<NeteaseTrack> getSongDetail(long... songIds) {

        List<NeteaseTrack> tracks = new ArrayList<>();

        try {

            JsonArray c = new JsonArray();
            JsonArray ids = new JsonArray();

            for (long id : songIds) {

                JsonObject obj = new JsonObject();

                obj.addProperty("id", id);

                c.add(obj);
                ids.add(id);

            }



            JsonObject data = new JsonObject();

            data.addProperty("c", c.toString());
            data.addProperty("ids", ids.toString());

            data.addProperty("csrf_token", "");



            String[] encrypted = NeteaseApiEncrypt.encrypt(data.toString());

            String body = "params=" + urlEncode(encrypted[0])

                    + "&encSecKey=" + urlEncode(encrypted[1]);



            String cookie = NeteaseApiLogin.isLoggedIn()

                    ? NeteaseApiLogin.getLoginCookie() : "";

            String response = NeteaseApiLogin.postRequest(

                    BASE_URL + "/weapi/v3/song/detail", body, cookie);



            JsonObject json = JsonParser.parseString(response).getAsJsonObject();

            if (json.has("songs")) {

                JsonArray songs = json.getAsJsonArray("songs");

                for (JsonElement elem : songs) {

                    JsonObject song = elem.getAsJsonObject();

                    long id = song.get("id").getAsLong();

                    String name = song.get("name").getAsString();



                    String artist = "Unknown";

                    if (song.has("ar") && song.getAsJsonArray("ar").size() > 0) {

                        artist = song.getAsJsonArray("ar")

                                .get(0).getAsJsonObject().get("name").getAsString();

                    }



                    String album = "";

                    String coverUrl = "";

                    if (song.has("al") && !song.get("al").isJsonNull()) {

                        JsonObject al = song.getAsJsonObject("al");

                        album = al.has("name") ? al.get("name").getAsString() : "";

                        coverUrl = al.has("picUrl") ? al.get("picUrl").getAsString() : "";

                    }



                    long duration = song.has("dt") ? song.get("dt").getAsLong() : 0;



                    tracks.add(new NeteaseTrack(id, name, artist, album, duration, coverUrl));

                }

            }

        } catch (Exception e) {

            System.err.println("[NeteaseSearch] getSongDetail failed: " + e.getMessage());

            e.printStackTrace();

        }

        return tracks;

    }



       

            

      

                          

                                                       

       

    public static String getLyrics(long songId) {

        try {

            JsonObject data = new JsonObject();

            data.addProperty("id", songId);

            data.addProperty("lv", -1);

            data.addProperty("tv", -1);

                                                         
            data.addProperty("yv", -1);

            data.addProperty("ytv", -1);

            data.addProperty("csrf_token", "");



            String[] encrypted = NeteaseApiEncrypt.encrypt(data.toString());

            String body = "params=" + urlEncode(encrypted[0])

                    + "&encSecKey=" + urlEncode(encrypted[1]);



            String cookie = NeteaseApiLogin.isLoggedIn()

                    ? NeteaseApiLogin.getLoginCookie() : "";

            String response = NeteaseApiLogin.postRequest(

                    BASE_URL + "/weapi/song/lyric", body, cookie);



            JsonObject json = JsonParser.parseString(response).getAsJsonObject();

                                              
            if (json.has("yrc") && !json.get("yrc").isJsonNull()) {

                JsonObject yrc = json.getAsJsonObject("yrc");

                if (yrc.has("lyric") && !yrc.get("lyric").isJsonNull()) {

                    String yrcText = yrc.get("lyric").getAsString();

                    if (yrcText != null && !yrcText.isEmpty()) {

                        return yrcText;

                    }

                }

            }

            if (json.has("lrc") && !json.get("lrc").isJsonNull()) {

                JsonObject lrc = json.getAsJsonObject("lrc");

                if (lrc.has("lyric") && !lrc.get("lyric").isJsonNull()) {

                    return lrc.get("lyric").getAsString();

                }

            }

        } catch (Exception e) {

            System.err.println("[NeteaseSearch] getLyrics failed: " + e.getMessage());

            e.printStackTrace();

        }

        return null;

    }



    private static String urlEncode(String s) {

        return URLEncoder.encode(s, StandardCharsets.UTF_8);

    }

}

