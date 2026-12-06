package com.mentalfrostbyte.jello.module.impl.render.jello.esp.util;

import com.mentalfrostbyte.jello.module.impl.render.Glint;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.RenderTypeBuffers;
import net.minecraft.client.renderer.WorldVertexBufferUploader;
import net.optifine.Config;
import net.optifine.SmartAnimations;
import net.optifine.render.RenderUtils;
import net.optifine.shaders.Shaders;
import net.optifine.shaders.ShadersRender;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Owns every builder and reapplies the ESP pass after each native material setup. */
public final class EspRenderBuffers extends IRenderTypeBuffer.Impl {
    private final Runnable applyPassState;

    public EspRenderBuffers(RenderTypeBuffers vanilla, Runnable applyPassState) {
        super(new BufferBuilder(256), ownFixedBuffers(vanilla));
        this.applyPassState = applyPassState;
    }

    private static Map<RenderType, BufferBuilder> ownFixedBuffers(RenderTypeBuffers vanilla) {
        Map<RenderType, BufferBuilder> own = new LinkedHashMap<>();
        // Impl's constructor assigns each builder's renderTypeBuffer owner. Sharing the
        // vanilla map steals that owner and makes custom-texture redirects cross buffers.
        for (RenderType type : vanilla.fixedBuffers.keySet()) {
            own.put(type, new BufferBuilder(type.getBufferSize()));
        }
        return own;
    }

    @Override
    public void finish(RenderType type) {
        BufferBuilder builder = fixedBuffers.getOrDefault(type, buffer);
        boolean last = Objects.equals(lastRenderType, type);
        if (!(last || builder != buffer) || !startedBuffers.remove(builder)) return;
        try {
            draw(type, builder);
        } finally {
            if (last) lastRenderType = null;
        }
    }

    private void draw(RenderType type, BufferBuilder builder) {
        if (!builder.isDrawing()) return;
        if (type.isNeedsSorting()) builder.sortVertexData(0, 0, 0);
        if (builder.animatedSprites != null) SmartAnimations.spritesRendered(builder.animatedSprites);
        builder.finishDrawing();
        boolean shaders = Config.isShaders();
        boolean shaderProgram = false;
        boolean glint = false;
        try {
            // The native finish() applies its material *at flush time*, including when
            // getBuffer() changes skin mid-entity. An outer/per-entity GL setup is too early.
            type.setupRenderState();
            if (shaders) {
                RenderUtils.setFlushRenderBuffers(false);
                Shaders.pushProgram();
                shaderProgram = true;
                ShadersRender.preRender(type, builder);
            }
            glint = type.isGlint();
            if (glint) Glint.applyRenderColor();
            applyPassState.run();
            WorldVertexBufferUploader.draw(builder);
        } finally {
            try {
                if (glint) Glint.resetRenderColor();
                if (shaderProgram) {
                    try {
                        ShadersRender.postRender(type, builder);
                    } finally {
                        Shaders.popProgram();
                        RenderUtils.setFlushRenderBuffers(true);
                    }
                }
            } finally {
                try {
                    type.clearRenderState();
                } finally {
                    applyPassState.run();
                }
            }
        }
    }

    /** Drop partial geometry after renderer/upload failure; it must never leak into a later pass. */
    public void discard() {
        discard(buffer);
        for (BufferBuilder builder : fixedBuffers.values()) discard(builder);
        startedBuffers.clear();
        lastRenderType = null;
    }

    private static void discard(BufferBuilder builder) {
        if (builder.isDrawing()) builder.finishDrawing();
        builder.discard();
    }
}
