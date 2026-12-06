package com.mentalfrostbyte.jello.module.impl.render;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.vertex.IVertexBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.model.BakedQuad;
import net.minecraft.client.renderer.model.IBakedModel;
import net.minecraft.client.renderer.model.ItemCameraTransforms;
import net.minecraft.client.renderer.texture.AtlasTexture;
import net.minecraft.util.math.vector.Matrix3f;
import net.minecraft.util.math.vector.Matrix4f;
import net.minecraft.util.math.vector.Vector3i;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.optifine.Config;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;

import static org.lwjgl.opengl.GL33C.*;

/** A bounded replay of actual held-block surfaces, independent of hand/outline render passes. */
public final class HandBlockWetnessRenderer {
    private static final int QUADS_PER_HAND = 128;
    private static final int FLOATS_PER_VERTEX = 13;
    private static final int STRIDE = FLOATS_PER_VERTEX * Float.BYTES;
    private static final int[] quadCounts = new int[2];
    private static FloatBuffer vertices;
    private static int frameDepth, program, vao, vbo, wetnessLocation, timeLocation;
    private static float wetness;
    private static boolean active, failed;

    private HandBlockWetnessRenderer() {
    }

    /** Called around the existing first-person submission, including its native buffer finish. */
    public static void beginFrame(World world, ItemStack mainHand, ItemStack offHand) {
        if (++frameDepth != 1) return;
        active = false;
        quadCounts[0] = quadCounts[1] = 0;
        if (vertices != null) vertices.clear();
        if (!(mainHand.getItem() instanceof BlockItem) && !(offHand.getItem() instanceof BlockItem)) return;
        // Shader packs own the two hand passes, depth prepass, attributes and output attachments.
        if (world == null || failed || Config.isShaders() || !GL.getCapabilities().OpenGL30) return;
        float value = RainEffects.getHandWetness(world);
        wetness = Float.isFinite(value) ? Math.max(0f, Math.min(1f, value)) : 0f;
        if (wetness <= 0.0001f) return;
        if (vertices == null)
            vertices = BufferUtils.createFloatBuffer(QUADS_PER_HAND * 2 * 4 * FLOATS_PER_VERTEX);
        active = true;
    }

    public static void endFrame() {
        if (--frameDepth == 0) {
            active = false;
            if (vertices != null) vertices.clear();
        }
    }

    /** Explicit per-call eligibility keeps GUI, dropped items, arms and nested renders out. */
    public static int handFor(ItemStack stack, ItemCameraTransforms.TransformType transform, IBakedModel model) {
        if (!active || frameDepth != 1 || !(stack.getItem() instanceof BlockItem)
                || model.isBuiltInRenderer() || model.isLayered()) return -1;
        if (transform == ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND) return 0;
        if (transform == ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND) return 1;
        return -1;
    }

    /** Uses the very same resolved/custom/emissive-filtered base quad; never calls getQuads again. */
    public static void captureQuad(int hand, MatrixStack.Entry entry, BakedQuad quad, int light, boolean translucent) {
        if (!active || frameDepth != 1 || hand < 0 || hand > 1 || quadCounts[hand] >= QUADS_PER_HAND) return;
        // Original atlas UVs are intentional: OptiFine's standalone multi-texture UVs are not used.
        int[] data = quad.getVertexData();
        if (data.length % 4 != 0 || data.length / 4 < 8) return;
        int size = data.length / 4;
        int start = vertices.position();
        Matrix4f position = entry.getMatrix();
        Matrix3f normal = entry.getNormal();
        Vector3i face = quad.getFace().getDirectionVec();
        float illumination = 0.35f + 0.65f * Math.min(1f,
                Math.max((light & 65535) / 240f, (light >>> 16 & 65535) / 240f));
        for (int i = 0; i < 4; i++) {
            int offset = i * size;
            float x = Float.intBitsToFloat(data[offset]);
            float y = Float.intBitsToFloat(data[offset + 1]);
            float z = Float.intBitsToFloat(data[offset + 2]);
            float u = Float.intBitsToFloat(data[offset + 4]);
            float v = Float.intBitsToFloat(data[offset + 5]);
            float px = position.getTransformX(x, y, z, 1f);
            float py = position.getTransformY(x, y, z, 1f);
            float pz = position.getTransformZ(x, y, z, 1f);
            if (!Float.isFinite(px) || !Float.isFinite(py) || !Float.isFinite(pz)
                    || !Float.isFinite(u) || !Float.isFinite(v)) {
                vertices.position(start);
                return;
            }
            float nx = face.getX(), ny = face.getY(), nz = face.getZ();
            int packedNormal = data[offset + 7];
            if (IVertexBuilder.FORGE && (packedNormal & 0xFFFFFF) != 0) {
                nx = (byte) packedNormal / 127f;
                ny = (byte) (packedNormal >>> 8) / 127f;
                nz = (byte) (packedNormal >>> 16) / 127f;
            }
            // Object-space coordinates anchor the water to each actual face, including non-cubes.
            float surfaceU = face.getX() != 0 ? z : x;
            float surfaceV = face.getY() != 0 ? z : y;
            surfaceU += quad.getFace().ordinal() * 2.731f;
            float opacity = IVertexBuilder.FORGE ? (data[offset + 3] >>> 24) / 255f : 1f;
            vertices.put(px).put(py).put(pz).put(u).put(v);
            vertices.put(normal.getTransformX(nx, ny, nz));
            vertices.put(normal.getTransformY(nx, ny, nz));
            vertices.put(normal.getTransformZ(nx, ny, nz));
            vertices.put(surfaceU).put(surfaceV).put(opacity).put(translucent ? 1f : 0f).put(illumination);
        }
        quadCounts[hand]++;
    }

    /** One small surface draw after the native items/glint; no FBO, screen pass or depth write. */
    public static void draw() {
        if (!active || frameDepth != 1 || vertices.position() == 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getFramebuffer().framebufferObject != glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)) return;
        try (State ignored = new State()) {
            ensureGpu();
            glUseProgram(program);
            glUniform1f(wetnessLocation, wetness);
            glUniform1f(timeLocation, (System.nanoTime() % 4_096_000_000_000L) * 1e-9f);
            glActiveTexture(GL_TEXTURE0);
            if (hasSamplers()) glBindSampler(0, 0);
            glBindTexture(GL_TEXTURE_2D, mc.getTextureManager().getTexture(AtlasTexture.LOCATION_BLOCKS_TEXTURE).getGlTextureId());
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            glDisable(GL_CULL_FACE); // Source winding may be mirrored by a left-hand transform.
            glDisable(GL_COLOR_LOGIC_OP);
            glEnable(GL_DEPTH_TEST);
            // Exact source positions/depth keep back faces and the other hand correctly occluded.
            glDepthFunc(GL_EQUAL);
            glDepthMask(false);
            glEnable(GL_BLEND);
            glBlendEquationSeparate(GL_FUNC_ADD, GL_FUNC_ADD);
            glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
            glColorMask(true, true, true, false);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            int count = vertices.position() / FLOATS_PER_VERTEX;
            vertices.flip();
            glBufferData(GL_ARRAY_BUFFER, vertices, GL_STREAM_DRAW);
            glDrawArrays(GL_QUADS, 0, count);
        } catch (RuntimeException e) {
            failed = true;
            LogManager.getLogger(HandBlockWetnessRenderer.class)
                    .error("Held-block wetness disabled after a rendering failure", e);
        }
    }

    private static String source(String name) {
        try (var stream = HandBlockWetnessRenderer.class.getResourceAsStream("/assets/jello/shaders/hand/" + name)) {
            if (stream == null) throw new IllegalStateException("Missing held-block shader: " + name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    private static int compile(int type, String name) {
        int shader = glCreateShader(type);
        try {
            glShaderSource(shader, source(name));
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0)
                throw new IllegalStateException(name + ": " + glGetShaderInfoLog(shader));
            return shader;
        } catch (RuntimeException e) {
            glDeleteShader(shader);
            throw e;
        }
    }

    private static void ensureGpu() {
        if (program != 0) return;
        int vertex = compile(GL_VERTEX_SHADER, "wet_block.vsh");
        int fragment = 0, linked = 0, array = 0, buffer = 0;
        try {
            fragment = compile(GL_FRAGMENT_SHADER, "wet_block.fsh");
            linked = glCreateProgram();
            glAttachShader(linked, vertex);
            glAttachShader(linked, fragment);
            String[] attributes = {"aPosition", "aTexCoord", "aNormal", "aSurface", "aMaterial"};
            for (int i = 0; i < attributes.length; i++) glBindAttribLocation(linked, i, attributes[i]);
            glLinkProgram(linked);
            if (glGetProgrami(linked, GL_LINK_STATUS) == 0)
                throw new IllegalStateException(glGetProgramInfoLog(linked));
            array = glGenVertexArrays();
            buffer = glGenBuffers();
            glBindVertexArray(array);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            int[] sizes = {3, 2, 3, 2, 3}, offsets = {0, 3, 5, 8, 10};
            for (int i = 0; i < sizes.length; i++) {
                glEnableVertexAttribArray(i);
                glVertexAttribPointer(i, sizes[i], GL_FLOAT, false, STRIDE, (long) offsets[i] * Float.BYTES);
            }
            glUseProgram(linked);
            glUniform1i(glGetUniformLocation(linked, "uAtlas"), 0);
            wetnessLocation = glGetUniformLocation(linked, "uWetness");
            timeLocation = glGetUniformLocation(linked, "uTime");
            program = linked;
            vao = array;
            vbo = buffer;
        } catch (RuntimeException e) {
            if (buffer != 0) glDeleteBuffers(buffer);
            if (array != 0) glDeleteVertexArrays(array);
            if (linked != 0) glDeleteProgram(linked);
            throw e;
        } finally {
            glDeleteShader(vertex);
            if (fragment != 0) glDeleteShader(fragment);
        }
    }

    private static boolean hasSamplers() {
        return GL.getCapabilities().OpenGL33 || GL.getCapabilities().GL_ARB_sampler_objects;
    }

    /** Raw calls only: cached Minecraft GL state is never changed, and actual state is restored. */
    private static final class State implements AutoCloseable {
        private final int shader = glGetInteger(GL_CURRENT_PROGRAM);
        private final int array = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        private final int buffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        private final int activeTexture = glGetInteger(GL_ACTIVE_TEXTURE);
        private final int sampler;

        private State() {
            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
            glActiveTexture(GL_TEXTURE0);
            sampler = hasSamplers() ? glGetInteger(GL_SAMPLER_BINDING) : 0;
        }

        @Override
        public void close() {
            glUseProgram(shader);
            glBindVertexArray(array);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            if (hasSamplers()) glBindSampler(0, sampler);
            GL11.glPopAttrib();
            glActiveTexture(activeTexture);
        }
    }
}
