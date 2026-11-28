package com.mentalfrostbyte.jello.managers;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.render.Chams;
import com.mentalfrostbyte.jello.module.impl.render.Glint;
import com.mentalfrostbyte.jello.module.impl.render.HandShader;
import team.sdhq.eventBus.EventBus;

import java.lang.reflect.Field;
import java.util.List;

/**
 * The packaged ModuleManager is older than this source tree and still refers to
 * a few module classes that are not present in the shipped JAR. Register the
 * new render modules through the public module map instead of recompiling the
 * whole manager.
 */
public final class RenderAddonInstaller {
    private RenderAddonInstaller() {
    }

    public static void install() {
        ModuleManager manager = Client.getInstance().moduleManager;
        if (manager == null) {
            return;
        }

        add(manager, new Chams());
        add(manager, new Glint());
        add(manager, new HandShader());
    }

    private static void add(ModuleManager manager, Module module) {
        if (manager.getModuleMap().containsKey(module.getClass())) {
            return;
        }

        manager.getModuleMap().put(module.getClass(), module);
        EventBus.register(module);

        try {
            Field field = ModuleManager.class.getDeclaredField("modules");
            field.setAccessible(true);
            List<Module> modules = (List<Module>) field.get(manager);
            modules.add(module);
        } catch (ReflectiveOperationException ignored) {
            // The map and event bus are enough for ClickGui and runtime use.
        }
    }
}
