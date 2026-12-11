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
import java.nio.ByteBuffer;
import java.util.function.IntSupplier;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.client.renderer.vertex.VertexFormatElement;

/** Owns every builder and reapplies the ESP pass after each native material setup. */
public final class EspRenderBuffers extends IRenderTypeBuffer.Impl {
    private final Runnable applyPassState;
    private final IntSupplier flatColor;

    public EspRenderBuffers(RenderTypeBuffers vanilla, Runnable applyPassState) {
        this(vanilla, applyPassState, null);
    }

    public EspRenderBuffers(RenderTypeBuffers vanilla, Runnable applyPassState, IntSupplier flatColor) {
        super(new BufferBuilder(256), ownFixedBuffers(vanilla));
        this.applyPassState = applyPassState;
        this.flatColor = flatColor;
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
        if (flatColor != null) colorVertices(builder, flatColor.getAsInt());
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

    private static void colorVertices(BufferBuilder builder, int color) {
        VertexFormat format = builder.getVertexFormat();
        if (!format.hasColor()) return;
        // Native entity/block formats store RGBA as four unsigned bytes. Leave
        // custom formats alone rather than writing beyond a different element.
        boolean rgba = false;
        for (VertexFormatElement element : format.getElements()) {
            if (element.getUsage() == VertexFormatElement.Usage.COLOR) {
                rgba = element.getType() == VertexFormatElement.Type.UBYTE && element.getSize() == 4;
                break;
            }
        }
        if (!rgba) return;
        ByteBuffer vertices = builder.getByteBuffer();
        int start = builder.getStartPosition() + format.getColorOffset();
        int stride = format.getSize();
        for (int vertex = 0; vertex < builder.getVertexCount(); vertex++) {
            int offset = start + vertex * stride;
            vertices.put(offset, (byte) (color >> 16));
            vertices.put(offset + 1, (byte) (color >> 8));
            vertices.put(offset + 2, (byte) color);
            vertices.put(offset + 3, (byte) (color >>> 24));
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
