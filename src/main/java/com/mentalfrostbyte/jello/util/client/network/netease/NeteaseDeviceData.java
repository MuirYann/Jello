package com.mentalfrostbyte.jello.util.client.network.netease;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;

   
               
      
                                                 
                         
       
                                               
                                                                
                                           
                                            
        
   
public class NeteaseDeviceData {

    private static final String HEX_CHARS = "0123456789abcdef";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String DEVICE_FILE = "netease_device.json";

    private String deviceId;
    private String macId;
    private String scrw;
    private String scrw1;

         
    private static NeteaseDeviceData instance;

    private NeteaseDeviceData() {}

       
                               
       
    public static synchronized NeteaseDeviceData getInstance() {
        if (instance == null) {
            instance = loadOrCreate();
        }
        return instance;
    }

       
                              
       
    public static synchronized void regenerate() {
        try {
            Path file = getDeviceFilePath();
            if (file != null) {
                Files.deleteIfExists(file);
            }
        } catch (Exception ignored) {}
        instance = null;
        getInstance();          
    }

                                                        

    public String getDeviceId() { return deviceId; }
    public String getMacId() { return macId; }
    public String getScrw() { return scrw; }
    public String getScrw1() { return scrw1; }

       
                        
                                               
       
    public String getClientSign() {
        return macId + "@@@SCRW" + scrw + "@@@@@@7" + scrw1;
    }

                                                    

    private static NeteaseDeviceData loadOrCreate() {
        NeteaseDeviceData data = tryLoad();
        if (data != null) {
            return data;
        }
        data = generate();
        data.save();
        ;
        return data;
    }

    private static NeteaseDeviceData tryLoad() {
        try {
            Path file = getDeviceFilePath();
            if (file == null || !Files.exists(file)) return null;

            String content = Files.readString(file, StandardCharsets.UTF_8);
            JsonObject json = JsonParser.parseString(content).getAsJsonObject();

            NeteaseDeviceData data = new NeteaseDeviceData();
            data.deviceId = json.get("deviceId").getAsString();
            data.macId = json.get("macId").getAsString();
            data.scrw = json.get("scrw").getAsString();
            data.scrw1 = json.get("scrw1").getAsString();

                   
            if (data.deviceId.length() != 52
                    || data.macId.length() != 17
                    || data.scrw.length() != 15
                    || data.scrw1.length() != 62) {
                ;
                return null;
            }

            return data;
        } catch (Exception e) {
            System.err.println("[NeteaseDevice] Failed to load device data: " + e.getMessage());
            return null;
        }
    }

    private void save() {
        try {
            Path file = getDeviceFilePath();
            if (file == null) return;
            JsonObject json = new JsonObject();
            json.addProperty("deviceId", deviceId);
            json.addProperty("macId", macId);
            json.addProperty("scrw", scrw);
            json.addProperty("scrw1", scrw1);
            Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
            ;
        } catch (Exception e) {
            System.err.println("[NeteaseDevice] Failed to save device data: " + e.getMessage());
        }
    }

                                                   

    private static NeteaseDeviceData generate() {
        NeteaseDeviceData data = new NeteaseDeviceData();
        data.deviceId = generateDeviceId();
        data.macId = generateMacId();
        data.scrw = generateScrw();
        data.scrw1 = generateScrw1();
        return data;
    }

       
                                        
       
    private static String generateDeviceId() {
        return "00" + randomHexUpper(50);
    }

       
                                                      
       
    private static String generateMacId() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            if (i > 0) sb.append(':');
            sb.append(randomHexUpper(2));
        }
        return sb.toString();
    }

       
                                    
       
    private static String generateScrw() {
        return "00" + randomHexUpper(13);
    }

       
                                     
       
    private static String generateScrw1() {
        return "00" + randomHexUpper(60);
    }

       
                          
       
    private static String randomHexUpper(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(HEX_CHARS.charAt(RANDOM.nextInt(HEX_CHARS.length())));
        }
        return sb.toString().toUpperCase();
    }

    private static Path getDeviceFilePath() {
        try {
            File sigma5Dir = new File("sigma5");
            if (!sigma5Dir.exists()) {
                sigma5Dir.mkdirs();
            }
            return sigma5Dir.toPath().resolve(DEVICE_FILE);
        } catch (Exception e) {
            return null;
        }
    }
}
