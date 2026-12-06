package com.mentalfrostbyte.jello.gui.impl.jello;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.buttons.keybind.Bound;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.buttons.keybind.KeybindTypes;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClickGuiHolder;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.client.ClientModeConfig;
import com.mentalfrostbyte.jello.util.system.FileUtil;
import net.minecraft.client.gui.screen.Screen;
import team.sdhq.eventBus.EventBus;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;









public class KeyManager {
    private final LinkedHashSet<Bound> boundables = new LinkedHashSet<>();
    private final ClientMode mode;

    public KeyManager(ClientMode mode) {
        this.mode = mode;
        EventBus.register(this);
        if (FileUtil.freshConfig) {
            this.boundables.add(new Bound(344, ClickGuiHolder.class));
        }
    }

    public void method13725(int key, Module target) {
        this.setKeybind(key, target, key == 0 || target == null ? null : new Bound(key, target));
    }

    public void method13726(int key, Class<? extends Screen> target) {
        this.setKeybind(key, target, key == 0 || target == null ? null : new Bound(key, target));
    }

    private void setKeybind(int key, Object target, Bound replacement) {
        if (target == null) {
            return;
        }

        Bound current = this.findBound(target);
        if (key != 0 && current != null && current.getKeybind() == key) {
            return;
        }
        if (key == 0 && current == null) {
            return;
        }

        this.removeTarget(target);
        if (replacement != null) {
            this.boundables.add(replacement);
        }
        this.persistKeybinds();
    }

    public void method13727(Object target) {
        if (target != null && this.removeTarget(target)) {
            this.persistKeybinds();
        }
    }

    private Bound findBound(Object target) {
        for (Bound bound : this.boundables) {
            if (bound != null && Objects.equals(bound.getTarget(), target)) {
                return bound;
            }
        }
        return null;
    }

    private boolean removeTarget(Object target) {
        return this.boundables.removeIf(bound -> bound != null && Objects.equals(bound.getTarget(), target));
    }

    private void persistKeybinds() {
        com.mentalfrostbyte.Client client = com.mentalfrostbyte.Client.getInstance();
        if (client.config == null) {
            return;
        }

        try {
            this.getKeybindsJSONObject(client.config);
            client.saveClientData();
        } catch (JsonParseException exception) {
            com.mentalfrostbyte.Client.logger.warn("Unable to persist keybinds", exception);
        }
    }

    public int getKeybindFor(Class<? extends Screen> screen) {
        if (screen == null) {
            return -1;
        }
        for (Bound bound : this.boundables) {
            if (bound.getKeybindTypes() == KeybindTypes.SCREEN && bound.getScreenTarget() == screen) {
                return bound.getKeybind();
            }
        }
        return -1;
    }

    public int method13729(Module module) {
        if (module == null) {
            return -1;
        }
        for (Bound bound : this.boundables) {
            if (bound.getKeybindTypes() == KeybindTypes.MODULE && bound.getModuleTarget() == module) {
                return bound.getKeybind();
            }
        }
        return -1;
    }

    public void getKeybindsJSONObject(JsonObject object) throws JsonParseException {
        JsonArray keybinds = new JsonArray();
        for (Bound bound : this.boundables) {
            if (bound == null || !bound.hasTarget() || bound.getKeybind() == 0) {
                continue;
            }
            keybinds.add(bound.getKeybindData());
        }
        ClientModeConfig.saveKeybinds(object, this.mode, keybinds);
    }

    public void method13732(JsonObject object) throws JsonParseException {
        JsonArray keybinds = ClientModeConfig.keybinds(object, this.mode);
        if (keybinds == null) {
            return;
        }

        this.boundables.clear();
        for (JsonElement element : keybinds) {
            if (!element.isJsonObject()) {
                continue;
            }
            Bound bound = new Bound(element.getAsJsonObject());
            if (!bound.hasTarget() || bound.getKeybind() == 0) {
                continue;
            }


            this.removeTarget(bound.getTarget());
            this.boundables.add(bound);
        }
    }





    public List<Bound> getBindedObjects(int key) {
        List<Bound> result = new ArrayList<>();
        if (key == 0) {
            return result;
        }
        for (Bound bound : this.boundables) {
            if (bound != null && bound.getKeybind() == key) {
                result.add(bound);
            }
        }
        return result;
    }
}
