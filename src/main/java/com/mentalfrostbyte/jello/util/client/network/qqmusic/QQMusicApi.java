package com.mentalfrostbyte.jello.util.client.network.qqmusic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

   
                                
  
                                       
                   
        
                                             
                                                 
                                              
                                 
         
  
                                               
                                        
   
public class QQMusicApi {

                                
                                                                  
                                            
    private static final String SEARCH_URL =
            "https://c.y.qq.com/soso/fcgi-bin/search_for_qq_cp";
                                       
    private static final String SMARTBOX_URL =
            "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg";
                                                                 
                                    
    private static final String LYRIC_URL =
            "https://c.y.qq.com/qqmusic/fcgi-bin/lyric_download.fcg";

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String REFERER = "https://y.qq.com/";
                                            
    private static final String LYRIC_REFERER = "https://y.qq.com/portal/player.html";

    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 8000;

                                                    

                          
    public static class QQTrack {
        public final long songId;                                                   
        public final String songMid;                 
        public final String name;            
        public final String artist;                    
        public final String album;            
        public final long durationMs;            

        public QQTrack(long songId, String songMid, String name, String artist,
                       String album, long durationMs) {
            this.songId = songId;
            this.songMid = songMid;
            this.name = name;
            this.artist = artist;
            this.album = album;
            this.durationMs = durationMs;
        }

        @Override
        public String toString() {
            return "QQTrack{id=" + songId + ", mid=" + songMid + ", name='" + name
                    + "', artist='" + artist + "', dur=" + durationMs + "}";
        }
    }

                                                       

       
            
      
                                        
                            
                             
       
    public static List<QQTrack> search(String keyword, int limit) {
        List<QQTrack> tracks = new ArrayList<>();
        if (keyword == null || keyword.trim().isEmpty()) {
            return tracks;
        }

        try {
            String url = SEARCH_URL
                    + "?format=json&p=1&n=" + Math.max(1, limit)
                    + "&w=" + urlEncode(keyword.trim());

            String response = getRequest(url);
            if (response != null && !response.isEmpty()) {
                tracks = parseSearchResponse(response);
            }
        } catch (Exception e) {
            System.err.println("[QQMusicApi] search failed: " + e.getMessage());
        }

                                              
        if (tracks.isEmpty()) {
            tracks = searchSuggest(keyword.trim(), limit);
        }
        return tracks;
    }

                                                                    
    private static List<QQTrack> parseSearchResponse(String response) {
        List<QQTrack> tracks = new ArrayList<>();
        JsonObject json = JsonParser.parseString(response).getAsJsonObject();
        if (!json.has("data")) {
            return tracks;
        }
        JsonObject data = json.getAsJsonObject("data");
        if (data == null || !data.has("song")) {
            return tracks;
        }
        JsonObject song = data.getAsJsonObject("song");
        if (song == null || !song.has("list")) {
            return tracks;
        }

        JsonArray list = song.getAsJsonArray("list");
        for (JsonElement elem : list) {
            QQTrack track = parseSongObject(elem.getAsJsonObject());
            if (track != null) {
                tracks.add(track);
            }
        }
        return tracks;
    }

       
                                         
                                     
                                                   
       
    private static List<QQTrack> searchSuggest(String keyword, int limit) {
        List<QQTrack> tracks = new ArrayList<>();
        try {
            String url = SMARTBOX_URL
                    + "?format=json&key=" + urlEncode(keyword);

            String response = getRequest(url);
            if (response == null || response.isEmpty()) {
                return tracks;
            }

            JsonObject json = JsonParser.parseString(response).getAsJsonObject();
            if (!json.has("data")) {
                return tracks;
            }
            JsonObject data = json.getAsJsonObject("data");
            if (data == null || !data.has("song")) {
                return tracks;
            }
            JsonObject song = data.getAsJsonObject("song");
            if (song == null || !song.has("itemlist")) {
                return tracks;
            }

            for (JsonElement elem : song.getAsJsonArray("itemlist")) {
                JsonObject item = elem.getAsJsonObject();
                long songId = item.has("id") ? item.get("id").getAsLong() : 0L;
                if (songId <= 0L) {
                    continue;
                }
                String mid = item.has("mid") ? item.get("mid").getAsString() : "";
                String name = item.has("name") ? item.get("name").getAsString() : "";
                String singer = item.has("singer") ? item.get("singer").getAsString() : "";
                tracks.add(new QQTrack(songId, mid, name, singer, "", 0L));
                if (tracks.size() >= Math.max(1, limit)) {
                    break;
                }
            }
        } catch (Exception e) {
            System.err.println("[QQMusicApi] suggest search failed: " + e.getMessage());
        }
        return tracks;
    }

       
                                     
      
                                                           
                                                                  
                                                   
                                                             
                                                    
                        
      
                            
                                              
       
    public static String fetchQrc(long songId) {
        if (songId <= 0L) {
            return null;
        }

        try {
            String url = LYRIC_URL
                    + "?version=15&miniversion=82&lrctype=4&musicid=" + songId;

            String response = getRequest(url, LYRIC_REFERER);
            if (response == null || response.isEmpty()) {
                return null;
            }

                                                  
            String hex = extractFirstCdata(response);
            if (hex == null || hex.isEmpty()) {
                return null;
            }

            String decrypted = QQMusicDecoder.decryptLyrics(hex);
            if (decrypted != null && !decrypted.isEmpty()) {
                return decrypted;
            }
        } catch (Exception e) {
            System.err.println("[QQMusicApi] fetchQrc failed: " + e.getMessage());
        }
        return null;
    }

                                                    
    private static String extractFirstCdata(String xml) {
        int start = xml.indexOf("<![CDATA[");
        if (start < 0) {
            return null;
        }
        int end = xml.indexOf("]]>", start);
        if (end < 0) {
            return null;
        }
        return xml.substring(start + 9, end).trim();
    }

                                                     

    private static QQTrack parseSongObject(JsonObject song) {
        try {
                                          
            long songId = 0L;
            if (song.has("songid")) {
                songId = song.get("songid").getAsLong();
            } else if (song.has("id")) {
                songId = song.get("id").getAsLong();
            }
            if (songId <= 0L) {
                return null;
            }

            String mid = song.has("songmid") ? song.get("songmid").getAsString()
                    : (song.has("mid") ? song.get("mid").getAsString() : "");

            String name = song.has("songname") ? song.get("songname").getAsString()
                    : (song.has("name") ? song.get("name").getAsString() : "");

                           
            StringBuilder artist = new StringBuilder();
            if (song.has("singer") && song.get("singer").isJsonArray()) {
                JsonArray singers = song.getAsJsonArray("singer");
                for (int i = 0; i < singers.size(); i++) {
                    JsonObject s = singers.get(i).getAsJsonObject();
                    if (s.has("name")) {
                        if (artist.length() > 0) artist.append("/");
                        artist.append(s.get("name").getAsString());
                    }
                }
            }

            String album = "";
            if (song.has("albumname")) {
                album = song.get("albumname").getAsString();
            } else if (song.has("album") && song.get("album").isJsonObject()) {
                JsonObject al = song.getAsJsonObject("album");
                album = al.has("name") ? al.get("name").getAsString() : "";
            }

                                 
            long durationMs = 0L;
            if (song.has("interval")) {
                durationMs = song.get("interval").getAsLong() * 1000L;
            }

            return new QQTrack(songId, mid, name, artist.toString(), album, durationMs);
        } catch (Exception e) {
            return null;
        }
    }

    private static String getRequest(String urlStr) throws IOException {
        return getRequest(urlStr, REFERER);
    }

    private static String getRequest(String urlStr, String referer) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", referer);

            int status = conn.getResponseCode();
            InputStream is = (status >= 200 && status < 400)
                    ? conn.getInputStream() : conn.getErrorStream();
            if (is == null) {
                return null;
            }

            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
