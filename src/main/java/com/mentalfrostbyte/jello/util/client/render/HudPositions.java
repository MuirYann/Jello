package com.mentalfrostbyte.jello.util.client.render;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.LinkedHashMap;
import java.util.Map;

   
                                                                                                
                                                                                             
                             
   
public final class HudPositions {
    private static final Map<String, float[]> POSITIONS = new LinkedHashMap<>();
    private static boolean loaded;

    private HudPositions() {
    }

    public static float[] get(String name, float defaultX, float defaultY) {
        load();
        float[] value = POSITIONS.get(name);
        return value == null ? new float[]{defaultX, defaultY} : new float[]{value[0], value[1]};
    }

    public static void set(String name, float x, float y) {
        load();
        POSITIONS.put(name, new float[]{x, y});
    }

    public static boolean isCustom(String name) {
        load();
        return POSITIONS.containsKey(name);
    }

    private static void load() {
        if (loaded) {
            return;
        }

        loaded = true;
        File file = file();
        if (!file.exists()) {
            return;
        }

        try (FileReader reader = new FileReader(file)) {
            JsonObject root = new JsonParser().parse(reader).getAsJsonObject();
            for (String key : root.keySet()) {
                JsonObject entry = root.getAsJsonObject(key);
                POSITIONS.put(key, new float[]{entry.get("x").getAsFloat(), entry.get("y").getAsFloat()});
            }
        } catch (Exception ignored) {
        }
    }

    public static void save() {
        load();
        try (FileWriter writer = new FileWriter(file())) {
            JsonObject root = new JsonObject();
            for (Map.Entry<String, float[]> entry : POSITIONS.entrySet()) {
                JsonObject value = new JsonObject();
                value.addProperty("x", entry.getValue()[0]);
                value.addProperty("y", entry.getValue()[1]);
                root.add(entry.getKey(), value);
            }
            new Gson().toJson(root, writer);
        } catch (Exception ignored) {
        }
    }

    private static File file() {
        return new File(Minecraft.getInstance().gameDir, "sigma-hud.json");
    }
}
