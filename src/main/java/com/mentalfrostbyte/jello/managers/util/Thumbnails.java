package com.mentalfrostbyte.jello.managers.util;

import com.mentalfrostbyte.jello.util.client.network.netease.NeteaseApiSearch;
import com.mentalfrostbyte.jello.util.client.network.netease.NeteaseRequestApi;
import com.mentalfrostbyte.jello.util.client.network.youtube.YoutubeContentType;
import com.mentalfrostbyte.jello.util.client.network.youtube.YoutubeVideoData;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.util.client.render.Resources;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class Thumbnails {
    public String name;
    public String videoId;
    public YoutubeContentType contentType;
    public List<YoutubeVideoData> videoList = new ArrayList<>();
    public boolean isUpdated = false;

    public Thumbnails(String name, String videoId, YoutubeContentType contentType) {
        this.name = name;
        this.videoId = videoId;
        this.contentType = contentType;
    }

    public void refreshVideoList() {
        this.videoList = new ArrayList<>();

        if (this.contentType == YoutubeContentType.LOCAL) {
            File musicDir = new File(Client.getInstance().file, "music");
            System.out.println("Scanning for local music in: " + musicDir.getAbsolutePath());
            if (!musicDir.exists()) {
                musicDir.mkdirs();
                System.out.println("Created music directory.");
            }

            if (musicDir.isDirectory()) {
                File[] files = musicDir.listFiles((dir, name) -> {
                    String lower = name.toLowerCase();
                    return lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".ogg");
                });
                if (files != null) {
                    System.out.println("Found " + files.length + " music files.");
                    for (File file : files) {
                        String fileName = file.getName();
                        String baseName = fileName.substring(0, fileName.lastIndexOf('.'));
                        String audioUri = file.toURI().toString();
                        String imageUri = null;

                        File pngFile = new File(musicDir, baseName + ".png");
                        File jpgFile = new File(musicDir, baseName + ".jpg");

                        if (pngFile.exists()) {
                            imageUri = pngFile.toURI().toString();
                        } else if (jpgFile.exists()) {
                            imageUri = jpgFile.toURI().toString();
                        }

                                                                                       
                        System.out.println(
                                "Adding local track: " + fileName + ", Cover: " + (imageUri != null ? "Yes" : "No"));
                        YoutubeVideoData videoData = new YoutubeVideoData(audioUri, baseName, imageUri);
                        videoData.trackName = baseName;
                        this.videoList.add(videoData);
                    }
                } else {
                    System.out.println("Music directory is empty or IO error.");
                }
            } else {
                System.out.println("Music path is not a directory!");
            }

                                                       
            this.loadBundledTracks();
            return;
        }

                                    
                                          
                                          
        if (this.contentType == YoutubeContentType.NETEASE) {
            System.out.println("Loading Netease Cloud Music list: " + this.name);
            try {
                List<NeteaseApiSearch.NeteaseTrack> tracks;

                if ("netease_hot".equals(this.videoId)) {
                    tracks = NeteaseRequestApi.getPlaylistDetail(NeteaseRequestApi.PLAYLIST_HOT_SONGS, 30, 0);
                } else if ("netease_new".equals(this.videoId)) {
                    tracks = NeteaseRequestApi.getPlaylistDetail(NeteaseRequestApi.PLAYLIST_NEW_SONGS, 30, 0);
                } else if (this.videoId != null && this.videoId.startsWith("netease_playlist:")) {
                    long playlistId = Long.parseLong(this.videoId.substring("netease_playlist:".length()));
                    tracks = NeteaseRequestApi.getPlaylistDetail(playlistId, 1000, 0);
                } else if (this.videoId != null && this.videoId.startsWith("netease_artist:")) {
                    long artistId = Long.parseLong(this.videoId.substring("netease_artist:".length()));
                    tracks = NeteaseRequestApi.getArtistAllSongs(artistId, 300);
                } else {
                    tracks = NeteaseApiSearch.search(this.name, 30, 0);
                }

                                      
                if (tracks.isEmpty() && ("netease_hot".equals(this.videoId) || "netease_new".equals(this.videoId))) {
                    String keyword = "netease_hot".equals(this.videoId) ? "热歌榜" : "新歌榜";
                    System.out.println("[Thumbnails] Playlist API returned empty, falling back to search: " + keyword);
                    tracks = NeteaseApiSearch.search(keyword, 30, 0);
                }

                for (NeteaseApiSearch.NeteaseTrack track : tracks) {
                                                                       
                                                            
                    String coverUrl = (track.coverUrl != null && !track.coverUrl.isEmpty())
                            ? normalizeCoverUrl(track.coverUrl)
                            : null;
                                                      
                                                             
                    YoutubeVideoData videoData = new YoutubeVideoData(
                            "netease://" + track.id,
                            track.getDisplayTitle(),
                            coverUrl,
                            track.id,
                            track.duration
                    );
                    videoData.artist = track.artist == null ? "" : track.artist;
                    videoData.trackName = track.name == null ? "" : track.name;
                    this.videoList.add(videoData);
                }
                System.out.println("Loaded " + this.videoList.size() + " tracks from Netease.");
            } catch (Exception e) {
                System.out.println("Error loading Netease music: " + e.getMessage());
                e.printStackTrace();
            }
            return;
        }

                                              
        System.out.println("Unsupported content type: " + this.contentType);
    }

    private void loadBundledTracks() {
        System.out.println("Scanning for bundled music in classpath resources...");
        try {
                                               
            InputStream manifestStream = Thumbnails.class.getClassLoader()
                    .getResourceAsStream("bundled_music/manifest.txt");
            if (manifestStream == null) {
                System.out.println("No bundled_music/manifest.txt found in classpath.");
                return;
            }

                                                                              
            java.util.Properties manifest = new java.util.Properties();
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(manifestStream, java.nio.charset.StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#"))
                    continue;
                int eq = line.indexOf('=');
                if (eq > 0) {
                    manifest.setProperty(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
            reader.close();
            manifestStream.close();

                                                         
            java.util.Set<String> baseNames = new java.util.LinkedHashSet<>();
            for (String key : manifest.stringPropertyNames()) {
                if (key.endsWith(".mp3")) {
                    baseNames.add(key.substring(0, key.lastIndexOf('.')));
                }
            }

                                                                
            File tempDir = new File(System.getProperty("java.io.tmpdir"), "sigma_bundled_music");
            if (!tempDir.exists()) {
                tempDir.mkdirs();
            }

            for (String baseName : baseNames) {
                String mp3Key = baseName + ".mp3";
                String displayName = manifest.getProperty(mp3Key, mp3Key);
                                                               
                String title = displayName;
                if (title.lastIndexOf('.') > 0) {
                    title = title.substring(0, title.lastIndexOf('.'));
                }

                                           
                File tempMp3 = new File(tempDir, baseName + ".mp3");
                if (!tempMp3.exists()) {
                    InputStream mp3Stream = Thumbnails.class.getClassLoader()
                            .getResourceAsStream("bundled_music/" + mp3Key);
                    if (mp3Stream == null) {
                        System.out.println("Bundled MP3 not found: " + mp3Key);
                        continue;
                    }
                    java.nio.file.Files.copy(mp3Stream, tempMp3.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    mp3Stream.close();
                }

                String audioUri = tempMp3.toURI().toString();

                                            
                String imageUri = null;
                String pngKey = baseName + ".png";
                InputStream pngStream = Thumbnails.class.getClassLoader()
                        .getResourceAsStream("bundled_music/" + pngKey);
                if (pngStream != null) {
                    File tempPng = new File(tempDir, pngKey);
                    if (!tempPng.exists()) {
                        java.nio.file.Files.copy(pngStream, tempPng.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                    imageUri = tempPng.toURI().toString();
                    pngStream.close();
                }

                                     
                String lrcKey = baseName + ".lrc";
                InputStream lrcStream = Thumbnails.class.getClassLoader()
                        .getResourceAsStream("bundled_music/" + lrcKey);
                if (lrcStream != null) {
                    File tempLrc = new File(tempDir, lrcKey);
                    if (!tempLrc.exists()) {
                        java.nio.file.Files.copy(lrcStream, tempLrc.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                    lrcStream.close();
                }

                System.out.println("Adding bundled track: " + title + ", Cover: " + imageUri);
                this.videoList.add(new YoutubeVideoData(audioUri, title, imageUri));
            }
        } catch (Exception e) {
            System.out.println("Error loading bundled music: " + e.getMessage());
            e.printStackTrace();
        }
    }

    @Override
    public boolean equals(Object thumbnail) {
        if (thumbnail != this) {
            if (thumbnail instanceof Thumbnails thumbnails) {
                return thumbnails.videoId.equals(this.videoId);
            } else {
                return false;
            }
        } else {
            return true;
        }
    }

       
                                           
                                      
       
    private static String normalizeCoverUrl(String coverUrl) {
        if (coverUrl == null) return null;
        String normalized = coverUrl.trim();
        if (normalized.isEmpty()) return null;
        if (normalized.startsWith("http://") || normalized.startsWith("https://")) {
            if (!normalized.contains("param=")) {
                normalized += (normalized.contains("?") ? "&" : "?") + "param=300y300";
            }
        }
        return normalized;
    }
}
