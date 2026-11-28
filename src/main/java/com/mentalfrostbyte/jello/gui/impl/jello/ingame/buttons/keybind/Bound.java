package com.mentalfrostbyte.jello.gui.impl.jello.ingame.buttons.keybind;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import net.minecraft.client.gui.screen.Screen;

import java.util.Objects;

   
                                                                                              
                                                                                               
                                                                                             
                                                                              
   
public class Bound {
    private int key = -1;
    private Object target;

    public Bound(JsonObject json) {
        this.loadFromJSON(json);
    }

    public Bound(int key, Module target) {
        this.key = key;
        this.target = target;
    }

    public Bound(int key, Class<? extends Screen> target) {
        this.key = key;
        this.target = target;
    }

    public void loadFromJSON(JsonObject from) {
        if (from == null || !from.has("target")) {
            return;
        }

        try {
            if (from.has("key")) {
                this.key = from.get("key").getAsInt();
            }
            if (!from.has("type")) {
                return;
            }

            String type = from.get("type").getAsString();
            String targetName = from.get("target").getAsString();
            if ("mod".equals(type)) {
                for (Module module : Client.getInstance().moduleManager.getModuleMap().values()) {
                    if (module != null && targetName.equals(module.getName())) {
                        this.target = module;
                        return;
                    }
                }
            } else if ("screen".equals(type)) {
                Class<? extends Screen> screen = Client.getInstance().guiManager.method33477(targetName);
                if (screen != null) {
                    this.target = screen;
                }
            }
        } catch (JsonParseException exception) {
            throw new RuntimeException(exception);
        }
    }

    public JsonObject getKeybindData() {
        JsonObject object = new JsonObject();
        if (this.target instanceof Module) {
            object.addProperty("type", "mod");
            object.addProperty("target", ((Module) this.target).getName());
        } else {
            object.addProperty("type", "screen");
            object.addProperty("target", Client.getInstance().guiManager.getNameForTarget((Class) this.target));
        }
        object.addProperty("key", this.key);
        return object;
    }

    public boolean hasTarget() {
        return this.target != null;
    }

    public int getKeybind() {
        return this.key;
    }

    public void setKey(int key) {
        this.key = key;
    }

    public KeybindTypes getKeybindTypes() {
        return this.target instanceof Module ? KeybindTypes.MODULE : KeybindTypes.SCREEN;
    }

    public Object getTarget() {
        return this.target;
    }

    public Class<? extends Screen> getScreenTarget() {
        return (Class<? extends Screen>) this.target;
    }

    public Module getModuleTarget() {
        return (Module) this.target;
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof Bound && Objects.equals(this.target, ((Bound) other).target);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(this.target);
    }
}
