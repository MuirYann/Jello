package com.mentalfrostbyte.jello.module.impl.misc;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import team.sdhq.eventBus.annotations.EventTarget;

public class GameIdler extends Module {
    public GameIdler() {
        super(ModuleCategory.MISC, "GameIdler", "Lowers your fps when the game is idle to increase performance");
    }

    @EventTarget
    public void onRender(EventRender2DOffset event) {
        if (!this.isEnabled() || mc.getMainWindow() == null || mc.gameSettings == null) {
            return;
        }

        boolean focused = GLFW.glfwGetWindowAttrib(mc.getMainWindow().getHandle(), GLFW.GLFW_FOCUSED) == 1;
        mc.getMainWindow().setFramerateLimit(focused ? mc.gameSettings.framerateLimit : 5);
    }

    @Override
    public void onDisable() {
        if (mc.getMainWindow() != null && mc.gameSettings != null) {
            mc.getMainWindow().setFramerateLimit(mc.gameSettings.framerateLimit);
        }
    }
}
