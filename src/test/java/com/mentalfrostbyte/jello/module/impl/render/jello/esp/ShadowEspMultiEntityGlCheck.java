package com.mentalfrostbyte.jello.module.impl.render.jello.esp;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRenderEntity;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.IVertexBuilder;
import net.minecraft.client.GameSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.ArmorStandEntity;
import net.minecraft.profiler.IProfiler;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.Timer;
import net.minecraft.world.DimensionType;
import net.minecraft.world.World;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.*;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Supplier;

/** Production Shadow pass/buffers on a hidden GPU target; no game/server or Minecraft constructor. */
public final class ShadowEspMultiEntityGlCheck {
    private static final int SIZE = 256;
    private static int checks;
    private static int[] target;

    public static void main(String[] args) throws Exception {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err).set();
        long window = 0;
        try {
            check(GLFW.glfwInit(), "GLFW init");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(16, 16, "Shadow multi-entity regression", 0, 0);
            check(window != 0, "hidden OpenGL window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            System.out.println("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            target = createTarget();
            net.minecraft.util.SharedConstants.useDatafixers = false;
            check(!net.minecraft.util.registry.Registry.ITEM.keySet().isEmpty(), "native registry initializes before RenderType");
            Fixture fixture = new Fixture();
            bufferOwnership(fixture);
            multipleSkinsAndPasses(fixture);
            failuresRestoreAndRecover(fixture);
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "no OpenGL errors");
            System.out.println("ShadowEspMultiEntityGlCheck: " + checks + " assertions passed");
        } finally {
            if (window != 0) {
                if (target != null) {
                    GL30.glDeleteFramebuffers(target[0]);
                    GL11.glDeleteTextures(target[1]);
                    GL30.glDeleteRenderbuffers(target[2]);
                }
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void bufferOwnership(Fixture fixture) {
        for (BufferBuilder buffer : fixture.vanilla.fixedBuffers.values()) {
            check(buffer.getRenderTypeBuffer() == fixture.vanilla.getBufferSource(),
                    "constructing ESP never steals a native fixed builder");
        }
        for (int i = 0; i < fixture.entities.size(); i++) {
            TestEntity entity = fixture.entities.get(i);
            entity.forceFireTicks(i == 0 ? -7 : 137 + i);
            entity.burning = i % 2 == 0;
        }
    }

    private static void multipleSkinsAndPasses(Fixture fixture) {
        for (boolean sameSkin : new boolean[]{true, false}) {
            fixture.aura.sameSkin = sameSkin;
            for (int count : new int[]{1, 2, 6}) {
                fixture.world.entities = new ArrayList<>(fixture.entities.subList(0, count));
                reset();
                // Scene depth lies in front of the test silhouettes. Every ESP batch must
                // override the native material's DEPTH_LEQUAL setup to remain visible.
                GL11.glClearDepth(0.0);
                GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
                GL11.glClearDepth(1.0);
                fixture.aura.draws = 0;
                int[] timers = fixture.entities.stream().mapToInt(Entity::getFireTimer).toArray();
                boolean[] burning = new boolean[fixture.entities.size()];
                for (int i = 0; i < burning.length; i++) burning[i] = fixture.entities.get(i).burning;
                fixture.aura.onRender(new EventRender3D());
                check(fixture.aura.draws == count * 2, "every selected entity renders in both passes");
                for (int i = 0; i < count; i++) {
                    int x = 20 + i * 36;
                    // Mask union is solid but the final color is confined to line rasterization
                    // outside its silhouette; the former second entity used material state here.
                    check(stencil(x + 8, 78) == 1, "mask includes entity " + i + ", sameSkin=" + sameSkin);
                    check(alpha(x + 8, 78) == 0, "mask never leaks color for entity " + i);
                    check(maxAlpha(x - 3, 58, x + 19, 99) > 180,
                            "visible outline for entity " + i + ", sameSkin=" + sameSkin);
                }
                check(alpha(250, 200) == 0, "unrelated pixels remain untouched");
                check(!RenderUtil.stencilOpInProgress, "no unfinished stencil pass");
                for (int i = 0; i < timers.length; i++) {
                    check(fixture.entities.get(i).getFireTimer() == timers[i], "exact fire tick restoration including negative ticks");
                    check(fixture.entities.get(i).burning == burning[i], "burning flag restored");
                }
                check(fixture.minecraft.gameSettings.entityShadows, "native entity shadows restored");
            }
        }
    }

    private static void failuresRestoreAndRecover(Fixture fixture) {
        fixture.world.entities = new ArrayList<>(fixture.entities);
        for (int failureDraw : new int[]{2, 8}) {
            reset();
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glDepthFunc(GL11.GL_GEQUAL);
            GL11.glColorMask(true, false, true, false);
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            GL11.glStencilFunc(GL11.GL_EQUAL, 3, 7);
            GL11.glStencilMask(7);
            GL11.glStencilOp(GL11.GL_INCR, GL11.GL_DECR, GL11.GL_KEEP);
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_POINT);
            GL11.glLineWidth(4);
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            GlStateManager.resyncUiState();
            Map<String, String> before = state();
            fixture.aura.failDraw = failureDraw;
            fixture.aura.draws = 0;
            boolean failed = false;
            try { fixture.aura.onRender(new EventRender3D()); }
            catch (ExpectedFailure expected) { failed = true; }
            check(failed, "entity renderer failure is propagated");
            Map<String, String> after = state();
            for (String key : before.keySet()) check(before.get(key).equals(after.get(key)), "restores " + key + " after failure");
            check(!RenderUtil.stencilOpInProgress, "exception closes stencil write");
            check(fixture.minecraft.gameSettings.entityShadows, "exception restores shadow option");
            EventRenderEntity probe = new EventRenderEntity(0, 0, 0, 0, 0, null);
            fixture.aura.onRenderEntity(probe);
            check(probe.isRender(), "exception resets mode so normal layers render again");
            fixture.aura.failDraw = 0;
            fixture.aura.draws = 0;
            reset();
            fixture.aura.onRender(new EventRender3D());
            check(fixture.aura.draws == 12, "next frame recovers with all six entities");
            check(maxAlpha(198, 58, 219, 99) > 180, "last entity visible after partial-batch discard");
        }
    }

    private static Map<String, String> state() {
        Map<String, String> out = new LinkedHashMap<>();
        for (int key : new int[]{GL11.GL_DEPTH_FUNC, GL11.GL_STENCIL_FUNC, GL11.GL_STENCIL_REF,
                GL11.GL_STENCIL_VALUE_MASK, GL11.GL_STENCIL_WRITEMASK, GL11.GL_MATRIX_MODE,
                GL11.GL_MODELVIEW_STACK_DEPTH, GL11.GL_PROJECTION_STACK_DEPTH, GL13.GL_ACTIVE_TEXTURE})
            out.put("int:" + key, "" + GL11.glGetInteger(key));
        out.put("depthTest", "" + GL11.glIsEnabled(GL11.GL_DEPTH_TEST));
        out.put("depthWrite", "" + GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK));
        out.put("stencil", "" + GL11.glIsEnabled(GL11.GL_STENCIL_TEST));
        out.put("line", "" + GL11.glGetFloat(GL11.GL_LINE_WIDTH));
        int[] masks = new int[4]; GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, masks);
        out.put("mask", Arrays.toString(masks));
        int[] polygon = new int[2]; GL11.glGetIntegerv(GL11.GL_POLYGON_MODE, polygon);
        out.put("polygon", Arrays.toString(polygon));
        return out;
    }

    private static void reset() {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target[0]);
        GL11.glViewport(0, 0, SIZE, SIZE);
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glLoadIdentity(); GL11.glOrtho(0, SIZE, 0, SIZE, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_SCISSOR_TEST); GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE); GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_LIGHTING); GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDepthMask(true); GL11.glColorMask(true, true, true, true); GL11.glStencilMask(-1);
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
        GL11.glClearColor(0, 0, 0, 0); GL11.glClearDepth(1); GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT);
        GlStateManager.resyncUiState();
    }

    private static int[] createTarget() {
        int fbo = GL30.glGenFramebuffers(), texture = GL11.glGenTextures(), depth = GL30.glGenRenderbuffers();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, SIZE, SIZE, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depth);
        GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, SIZE, SIZE);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
        GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL30.GL_RENDERBUFFER, depth);
        check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE, "packed stencil target");
        return new int[]{fbo, texture, depth};
    }

    private static int alpha(int x, int y) {
        ByteBuffer pixel = BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(x, y, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
        return pixel.get(3) & 255;
    }
    private static int stencil(int x, int y) {
        ByteBuffer pixel = BufferUtils.createByteBuffer(1);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(x, y, 1, 1, GL11.GL_STENCIL_INDEX, GL11.GL_UNSIGNED_BYTE, pixel);
        return pixel.get(0) & 255;
    }
    private static int maxAlpha(int x0, int y0, int x1, int y1) {
        int result = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) result = Math.max(result, alpha(x, y));
        return result;
    }

    private static final class Fixture {
        final Unsafe unsafe = unsafe();
        final Minecraft minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
        final RenderTypeBuffers vanilla;
        final TestWorld world = (TestWorld) unsafe.allocateInstance(TestWorld.class);
        final List<TestEntity> entities = new ArrayList<>();
        final TestShadow aura;
        Fixture() throws Exception {
            set(Minecraft.class, null, "instance", minecraft);
            Module.mc = minecraft;
            Client.getInstance().clientMode = ClientMode.JELLO;
            set(Minecraft.class, minecraft, "gameSettings", unsafe.allocateInstance(GameSettings.class));
            set(net.optifine.Config.class, null, "gameSettings", minecraft.gameSettings);
            vanilla = new RenderTypeBuffers();
            set(Minecraft.class, minecraft, "renderTypeBuffers", vanilla);
            minecraft.gameSettings.entityShadows = true;
            minecraft.world = world;
            minecraft.player = (ClientPlayerEntity) unsafe.allocateInstance(ClientPlayerEntity.class);
            GameRenderer renderer = (GameRenderer) unsafe.allocateInstance(GameRenderer.class);
            set(GameRenderer.class, renderer, "activeRender", new ActiveRenderInfo());
            set(GameRenderer.class, renderer, "lightmapTexture", (LightTexture) unsafe.allocateInstance(LightTexture.class));
            set(Minecraft.class, minecraft, "gameRenderer", renderer);
            set(Minecraft.class, minecraft, "timer", new Timer(20, 0));
            for (int i = 0; i < 6; i++) { TestEntity entity = (TestEntity) unsafe.allocateInstance(TestEntity.class); entity.index = i; entities.add(entity); }
            world.entities = new ArrayList<>(entities);
            aura = new TestShadow();
            aura.enabled = true;
        }
    }

    private static final class TestShadow extends ShadowESP {
        final RenderType first = type("esp_test_first");
        final RenderType second = type("esp_test_second");
        boolean sameSkin;
        int draws, failDraw;
        @Override public boolean isValid(Entity entity) { return true; }
        @Override public void renderShadowSprites() { }
        @Override public void renderEntity(Entity entity, double x, double y, double z, float partial, MatrixStack stack, IRenderTypeBuffer buffers) {
            TestEntity test = (TestEntity) entity;
            check(test.getFireTimer() == 0 && !test.burning, "fire suppressed only while drawing");
            check(!mc.gameSettings.entityShadows, "native shadows suppressed only while drawing");
            int left = 20 + test.index * 36;
            RenderType type = sameSkin || test.index % 2 == 0 ? first : second;
            quad(buffers.getBuffer(type), left, 60, left + 16, 96);
            // Force a second material inside the same entity, like armor/custom model layers.
            quad(buffers.getBuffer(type == first ? second : first), left + 4, 70, left + 12, 86);
            if (++draws == failDraw) throw new ExpectedFailure();
        }
        private static RenderType type(String name) {
            return new RenderType(name, DefaultVertexFormats.POSITION_COLOR, GL11.GL_QUADS, 256, false, false,
                    () -> { RenderSystem.enableDepthTest(); RenderSystem.depthFunc(GL11.GL_LEQUAL);
                        RenderSystem.depthMask(true); RenderSystem.colorMask(true, true, true, true);
                        RenderSystem.disableTexture(); RenderSystem.disableAlphaTest();
                        RenderSystem.disableBlend(); GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL); },
                    () -> { RenderSystem.disableDepthTest(); RenderSystem.depthMask(true);
                        RenderSystem.colorMask(true, true, true, true); GL11.glLineWidth(1); }) { };
        }
        private static void quad(IVertexBuilder out, int x0, int y0, int x1, int y1) {
            out.pos(x0, y0, 0).color(255, 255, 255, 255).endVertex();
            out.pos(x1, y0, 0).color(255, 255, 255, 255).endVertex();
            out.pos(x1, y1, 0).color(255, 255, 255, 255).endVertex();
            out.pos(x0, y1, 0).color(255, 255, 255, 255).endVertex();
        }
    }
    private static final class TestEntity extends ArmorStandEntity {
        int index; boolean burning;
        private TestEntity() { super((World) null, 0, 0, 0); }
        @Override public boolean getFlag(int bit) { return burning; }
        @Override public void setFlag(int bit, boolean value) { burning = value; }
    }
    private static final class TestWorld extends ClientWorld {
        List<Entity> entities;
        private TestWorld() { super(null, null, null, null, 0, null, null, false, 0); }
        @Override public Iterable<Entity> getAllEntities() { return entities; }
    }
    private static final class ExpectedFailure extends RuntimeException { }
    private static void set(Class<?> owner, Object object, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true); return (Unsafe) field.get(null);
    }
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
}
