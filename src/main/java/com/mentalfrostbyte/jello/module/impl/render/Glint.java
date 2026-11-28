package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mojang.blaze3d.systems.RenderSystem;

public class Glint extends Module {
    private static Glint instance;

    private final ColorSetting colorSetting;
    private final NumberSetting<Float> spreadSetting;

    public Glint() {
        super(ModuleCategory.RENDER, "Glint", "Changes your enchantment glint's color");
        this.registerSetting(this.colorSetting = new ColorSetting("Color", "The glint color", 0xFFFFFFFF));
        this.registerSetting(this.spreadSetting = new NumberSetting<>("Spread", "Glint texture spread", 1.0F, 1.0F, 5.0F, 1.0F));
        instance = this;
    }

    public static Glint getInstance() {
        if (instance == null && Client.getInstance() != null) {
            Module module = Client.getInstance().moduleManager.getModuleByClass(Glint.class);
            if (module instanceof Glint) {
                instance = (Glint) module;
            }
        }
        return instance;
    }

    public static int getRenderColor() {
        Glint glint = getInstance();
        return glint != null && glint.isEnabled() ? glint.colorSetting.getCurrentValue() : 0xFFFFFFFF;
    }

    public static float getTextureScale(float base) {
        Glint glint = getInstance();
        if (glint == null || !glint.isEnabled()) {
            return base;
        }
        float spread = glint.spreadSetting.getCurrentValue();
        return base * (1.0F + (spread - 1.0F) * 0.35F);
    }

    public static void applyRenderColor() {
        int color = getRenderColor();
        float alpha = (float) (color >> 24 & 0xFF) / 255.0F;
        float red = (float) (color >> 16 & 0xFF) / 255.0F;
        float green = (float) (color >> 8 & 0xFF) / 255.0F;
        float blue = (float) (color & 0xFF) / 255.0F;
        RenderSystem.color4f(red, green, blue, alpha);
    }

    public static void resetRenderColor() {
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
