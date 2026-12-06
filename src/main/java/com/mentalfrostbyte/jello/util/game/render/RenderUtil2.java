package com.mentalfrostbyte.jello.util.game.render;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.util.game.MinecraftUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.shader.ShaderGroup;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ResourceLocation;

import java.awt.*;

public class RenderUtil2 implements MinecraftUtil {
    public static final ResourceLocation BLUR_SHADER = new ResourceLocation("shaders/post/blur.json");
    private static final GuiBlurOwnership<ShaderGroup> guiBlurGroup = new GuiBlurOwnership<>();
    private static int previousShaderIndex = GameRenderer.SHADER_COUNT;

    public static int applyAlpha(int color, float alpha) {
        return com.mentalfrostbyte.jello.util.client.render.ui.UiColors.withAlpha(color, alpha);
    }












    public static int shiftTowardsBlack(int color, float shift) {
        int a = color >> 24 & 0xFF;
        int r = color >> 16 & 0xFF;
        int g = color >> 8 & 0xFF;
        int b = color & 0xFF;
        int shiftedR = (int) ((float) r * (1.0F - shift));
        int shiftedG = (int) ((float) g * (1.0F - shift));
        int shiftedB = (int) ((float) b * (1.0F - shift));
        return a << 24 | (shiftedR & 0xFF) << 16 | (shiftedG & 0xFF) << 8 | shiftedB & 0xFF;
    }














    public static int shiftTowardsOther(int color, int color2, float shift) {
        int a1 = color >> 24 & 0xFF;
        int r1 = color >> 16 & 0xFF;
        int g1 = color >> 8 & 0xFF;
        int b1 = color & 0xFF;
        int a2 = color2 >> 24 & 0xFF;
        int r2 = color2 >> 16 & 0xFF;
        int g2 = color2 >> 8 & 0xFF;
        int b2 = color2 & 0xFF;
        float factor = 1.0F - shift;
        float shiftedA = (float) a1 * shift + (float) a2 * factor;
        float shiftedR = (float) r1 * shift + (float) r2 * factor;
        float shiftedG = (float) g1 * shift + (float) g2 * factor;
        float shiftedB = (float) b1 * shift + (float) b2 * factor;
        return (int) shiftedA << 24 | ((int) shiftedR & 0xFF) << 16 | ((int) shiftedG & 0xFF) << 8 | (int) shiftedB & 0xFF;
    }

    public static float getAlpha(int color) {
        return (float) (color >> 24 & 0xFF) / 255.0F;
    }

    public static float[] calculateAspectRatioFit(float sourceWidth, float sourceHeight, float targetWidth, float targetHeight) {
        float sourceAspect = sourceWidth / sourceHeight;
        float targetAspect = targetWidth / targetHeight;
        float fittedWidth;
        float fittedHeight;

        if (targetAspect > sourceAspect) {
            fittedWidth = targetWidth;
            fittedHeight = sourceHeight * targetWidth / sourceWidth;
        } else {
            fittedWidth = sourceWidth * targetHeight / sourceHeight;
            fittedHeight = targetHeight;
        }

        float offsetX = (targetWidth - fittedWidth) / 2.0F;
        float offsetY = (targetHeight - fittedHeight) / 2.0F;

        return new float[]{offsetX, offsetY, fittedWidth, fittedHeight};
    }

    /** Called only when a screen becomes active, never by its constructor or serializer. */
    public static void beginGuiBlur(Object owner) {
        RenderSystem.assertThread(RenderSystem::isOnRenderThreadOrInit);
        if (guiBlurGroup.isOwnedBy(owner)) return;
        Object previousOwner = guiBlurGroup.owner();
        if (previousOwner != null) endGuiBlur(previousOwner);
        if (!(mc.getRenderViewEntity() instanceof PlayerEntity)
                || !Client.getInstance().guiManager.getGuiBlur()) return;

        previousShaderIndex = mc.gameRenderer.shaderIndex;
        ShaderGroup previous = mc.gameRenderer.shaderGroup;
        // GameRenderer closes its old group. Claim only a newly installed group;
        // loadShader may leave the old reference in place if loading fails.
        mc.gameRenderer.loadShader(BLUR_SHADER);
        ShaderGroup installed = mc.gameRenderer.shaderGroup;
        if (installed != null && installed != previous) guiBlurGroup.claim(owner, installed);
    }

    public static void updateGuiBlur(Object owner, float radius) {
        RenderSystem.assertThread(RenderSystem::isOnRenderThreadOrInit);
        if (Client.getInstance().guiManager == null || !Client.getInstance().guiManager.getGuiBlur()) {
            endGuiBlur(owner);
            return;
        }
        if (!guiBlurGroup.isOwnedBy(owner)) beginGuiBlur(owner);
        ShaderGroup installed = guiBlurGroup.activeResource(owner, mc.gameRenderer.shaderGroup);
        if (installed == null) return;
        float value = Float.isFinite(radius) ? Math.max(0.0F, Math.min(64.0F, radius)) : 0.0F;
        for (net.minecraft.client.shader.Shader pass : installed.listShaders) {
            net.minecraft.client.shader.ShaderUniform uniform = pass.getShaderManager().func_216539_a("Radius");
            if (uniform != null) uniform.set(value);
        }
    }

    public static void endGuiBlur(Object owner) {
        // Check before touching ownership. A wrong-thread caller cannot orphan the effect.
        RenderSystem.assertThread(RenderSystem::isOnRenderThreadOrInit);
        guiBlurGroup.release(owner, mc.gameRenderer.shaderGroup, installed -> {
            if (previousShaderIndex < 0 || previousShaderIndex >= GameRenderer.SHADER_COUNT) {
                mc.gameRenderer.stopUseShader();
            } else {
                mc.gameRenderer.loadShader(GameRenderer.SHADERS_TEXTURES[previousShaderIndex]);
            }
        });
    }

    public static float[] intColorToFloatArrayColor(int color) {
        float a = (float) (color >> 24 & 0xFF) / 255.0F;
        float r = (float) (color >> 16 & 0xFF) / 255.0F;
        float g = (float) (color >> 8 & 0xFF) / 255.0F;
        float b = (float) (color & 0xFF) / 255.0F;
        return new float[]{r, g, b, a};
    }











    public static int adjustColorTowardsWhite(int original, float shift) {
        int a = original >> 24 & 0xFF;
        int r = original >> 16 & 0xFF;
        int g = original >> 8 & 0xFF;
        int b = original & 0xFF;
        int var8 = (int) ((float) r + (float) (255 - r) * shift);
        int var9 = (int) ((float) g + (float) (255 - g) * shift);
        int var10 = (int) ((float) b + (float) (255 - b) * shift);
        return a << 24 | (var8 & 0xFF) << 16 | (var9 & 0xFF) << 8 | var10 & 0xFF;
    }

    public static Color calculateAverageColor(Color... colors) {
        if (colors == null || colors.length == 0) {
            return Color.WHITE;
        }

        float weight = 1.0F / colors.length;
        float totalRed = 0.0F;
        float totalGreen = 0.0F;
        float totalBlue = 0.0F;
        float totalAlpha = 0.0F;

        for (Color color : colors) {
            if (color == null) {
                color = Color.BLACK;
            }

            totalRed += color.getRed() * weight;
            totalGreen += color.getGreen() * weight;
            totalBlue += color.getBlue() * weight;
            totalAlpha += color.getAlpha() * weight;
        }

        return new Color(totalRed / 255.0F, totalGreen / 255.0F, totalBlue / 255.0F, totalAlpha / 255.0F);
    }











    public static Color blendColor(Color first, Color second, float factor) {
        float newFactor = 1.0F - factor;
        float blendedR = (float) first.getRed() * factor + (float) second.getRed() * newFactor;
        float blendedG = (float) first.getGreen() * factor + (float) second.getGreen() * newFactor;
        float blendedB = (float) first.getBlue() * factor + (float) second.getBlue() * newFactor;
        return new Color(blendedR / 255.0F, blendedG / 255.0F, blendedB / 255.0F);
    }

}
