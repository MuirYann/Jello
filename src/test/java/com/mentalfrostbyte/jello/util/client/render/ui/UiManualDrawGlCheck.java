package com.mentalfrostbyte.jello.util.client.render.ui;

import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Standalone hidden-window regression for legacy manual drawing; does not start Minecraft. */
public final class UiManualDrawGlCheck {
    private static final int WIDTH = 1024;
    private static final int HEIGHT = 768;
    private static final float[] SCALES = {1.0F, 1.5F, 2.0F};
    // Independently calculated: parent T(30,20), S(1.5,.75), offset(4,-2);
    // content T(8,6)S(.8,1.2); child T(20,16), S(.75,1.25), offset(3,-2).
    private static final UiTransform CHILD_SCREEN = new UiTransform(.9, 0, 0, 1.125, 55.7, 41.775);
    private static final RuntimeException EXPECTED = new RuntimeException("expected draw failure");
    private static final int[][] RGB = {
            {255, 0, 0}, {0, 255, 0}, {0, 0, 255},
            {255, 255, 0}, {255, 0, 255}, {0, 255, 255}
    };
    private static int assertions;
    private static int program;
    private static int sentinel0;
    private static int sentinel1;
    private static int unpackBuffer;
    private static int packBuffer;

    private UiManualDrawGlCheck() { }

    public static void main(String[] args) {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0;
        int[] target = null;
        try {
            check(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(16, 16, "UI manual drawing regression", 0, 0);
            check(window != 0, "hidden OpenGL 3.2 compatibility window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            System.out.println("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            System.out.println("Renderer: " + GL11.glGetString(GL11.GL_RENDERER));
            target = createTarget();
            program = createProgram();
            sentinel0 = createSentinel(17, 39, 83);
            sentinel1 = createSentinel(131, 53, 7);
            unpackBuffer = createBuffer(GL21.GL_PIXEL_UNPACK_BUFFER);
            packBuffer = createBuffer(GL21.GL_PIXEL_PACK_BUFFER);
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            for (float scale : SCALES) {
                checkHierarchy(target[0], scale, false);
                checkHierarchy(target[0], scale, true);
                checkExceptionRecovery(target[0], scale);
                checkRgbUpload(target[0], scale);
                check(GL11.glGetError() == GL11.GL_NO_ERROR, "no GL error at DPI " + scale);
            }
            check(UiDrawContext.current() == null, "no active context leaks after all checks");
            System.out.println("PASSED: " + assertions + " manual-draw GPU assertions");
        } finally {
            if (window != 0) {
                GLFW.glfwMakeContextCurrent(window);
                UiShapeRenderer.cleanup();
                GL20.glUseProgram(0);
                if (program != 0) GL20.glDeleteProgram(program);
                if (sentinel0 != 0) GL11.glDeleteTextures(sentinel0);
                if (sentinel1 != 0) GL11.glDeleteTextures(sentinel1);
                if (unpackBuffer != 0) GL15.glDeleteBuffers(unpackBuffer);
                if (packBuffer != 0) GL15.glDeleteBuffers(packBuffer);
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

    private static void checkHierarchy(int framebuffer, float scale, boolean startsAtZero) {
        resetTarget(framebuffer, scale);
        Parent parent = new Parent(scale);
        parent.child.method13279(startsAtZero ? 0 : .25F, startsAtZero ? 0 : .5F);
        try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, scale)) {
            parent.render(context, .5F);
            equalTransform(UiTransform.IDENTITY, context.transform(), "parent render restores logical transform");
            near(1, context.opacity(), "parent render restores context opacity");
            check(!context.isRendering(parent) && !context.isRendering(parent.child), "component owner restores");
        }
        check(UiDrawContext.current() == null, "hierarchy context closes");
        ByteBuffer pixels = readPixels();
        double centerX = CHILD_SCREEN.x(20, 15), centerY = CHILD_SCREEN.y(20, 15);
        Pixel inside = sample(pixels, centerX, centerY, scale);
        channel(inside.alpha, 64, "parent .5 and child .5 inherit opacity exactly once: " + inside);
        channel(inside.red, 64, "hierarchy framebuffer red: " + inside);
        Pixel clipped = sample(pixels, CHILD_SCREEN.x(4, 15), CHILD_SCREEN.y(4, 15), scale);
        check(clipped.alpha == 0, "child clip rejects transformed outside point at DPI " + scale);
        check(parent.child.method13114((int) Math.round(centerX), (int) Math.round(centerY)),
                "child hit test accepts its rendered center at DPI " + scale);
        check(!parent.child.method13114((int) Math.round(CHILD_SCREEN.x(-5, 15)), (int) Math.round(centerY)),
                "child hit test rejects the transformed left exterior at DPI " + scale);
        UiTransform.Point local = parent.child.screenToLocal(centerX, centerY);
        near(20, local.x(), "hit inverse x");
        near(15, local.y(), "hit inverse y");
        System.out.println("Hierarchy DPI " + scale + ", initial scale " + (startsAtZero ? "zero" : "nonzero") + " passed");
    }

    private static final class Parent extends Node {
        private final Child child;
        Parent(float scale) {
            super(null, "parent", 30, 20, 100, 80);
            method13279(1.5F, .75F);
            field20901 = 4;
            field20902 = -2;
            child = new Child(this, scale);
            addToList(child);
        }
        @Override protected UiTransform getContentTransform() {
            return UiTransform.IDENTITY.translate(8, 6).scale(.8, 1.2);
        }
        @Override public void draw(float opacity) {
            near(1, opacity, "legacy parent draw receives local opacity");
            super.draw(.5F);
            check(UiDrawContext.current().isRendering(this), "child scope restores parent owner");
        }
    }

    private static final class Child extends Node {
        private final float scale;
        Child(CustomGuiScreen parent, float scale) {
            super(parent, "child", 20, 16, 40, 30);
            this.scale = scale;
        }
        @Override public void draw(float opacity) {
            near(1, opacity, "legacy child draw receives local opacity");
            method13279(.75F, 1.25F);
            field20901 = 3;
            field20902 = -2;
            method13224();
            double[] once = modelMatrix();
            method13224();
            method13225();
            equalMatrix(once, modelMatrix(), "repeated scale/offset compatibility calls do not compound");
            equalTransform(CHILD_SCREEN, getScreenTransform(), "child screen transform includes parent/content");
            UiTransform expectedDraw = CHILD_SCREEN.translate(-xA, -yA);
            equalTransform(expectedDraw, UiDrawContext.current().transform(), "logical draw and hit transforms agree");
            double[] matrix = modelMatrix();
            near(expectedDraw.m00() * scale, matrix[0], "GL child x scale");
            near(expectedDraw.m11() * scale, matrix[5], "GL child y scale");
            near(expectedDraw.tx() * scale, matrix[12], "GL child x translation");
            near(expectedDraw.ty() * scale, matrix[13], "GL child y translation");
            UiDrawContext context = UiDrawContext.current();
            context.pushClip(new UiRect(xA + 10, yA + 5, 20, 20));
            assertClip(CHILD_SCREEN.bounds(new UiRect(10, 5, 20, 20)), scale);
            UiPrimitives.rect(xA, yA, widthA, heightA, 0xFFFFFFFF);
            // Deliberately leave the clip pushed: the component scope owns its cleanup.
        }
    }

    private static class Node extends CustomGuiScreen {
        Node(CustomGuiScreen parent, String id, int x, int y, int width, int height) {
            // Avoid the ResourceRegistry/font-loading overloads in a headless check.
            super(parent, id, x, y, width, height, ColorHelper.field27961, null, null);
        }
    }

    private static void checkExceptionRecovery(int framebuffer, float scale) {
        resetTarget(framebuffer, scale);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(7, 11, WIDTH - 21, HEIGHT - 31);
        int[] entryClip = scissor();
        double[] entryMatrix = modelMatrix();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, scale)) {
            Object owner = new Object();
            try (UiDrawContext.Scope scope = context.component(owner, .8F)) {
                context.translate(10, 14);
                context.scale(.9, 1.1);
                context.pushClip(new UiRect(0, 0, 200, 180));
                UiTransform before = context.transform();
                float opacity = context.opacity();
                int[] clip = scissor();
                double[] matrix = modelMatrix();
                Node throwing = new Node(null, "throwing", 25, 30, 40, 35) {
                    @Override public void draw(float ignored) {
                        method13279(.6F, 1.4F);
                        method13224();
                        UiDrawContext current = UiDrawContext.current();
                        current.multiplyOpacity(.2F);
                        current.translate(31, 17);
                        current.pushClip(new UiRect(0, 0, 0, 0));
                        throw EXPECTED;
                    }
                };
                try {
                    throwing.render(context, .5F);
                    throw new AssertionError("draw failure was swallowed");
                } catch (RuntimeException failure) {
                    check(failure == EXPECTED, "original draw exception propagates");
                }
                check(UiDrawContext.current() == context && context.isRendering(owner), "exception restores active component owner");
                equalTransform(before, context.transform(), "exception restores logical transform");
                near(opacity, context.opacity(), "exception restores inherited opacity");
                equalMatrix(matrix, modelMatrix(), "exception restores GL matrix");
                check(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST) && Arrays.equals(clip, scissor()), "exception restores scissor");
                context.pushClip(new UiRect(10, 10, 20, 20));
                context.popClip();
                check(Arrays.equals(clip, scissor()), "exception restores clip stack/floor for later siblings");
                try (UiDrawContext nested = UiDrawContext.begin(WIDTH, HEIGHT, scale)) {
                    check(UiDrawContext.current() == nested, "nested context becomes active");
                    nested.multiplyOpacity(.1F);
                    throw EXPECTED;
                } catch (RuntimeException failure) {
                    check(failure == EXPECTED && UiDrawContext.current() == context, "nested exception restores outer active context");
                }
            }
        }
        check(UiDrawContext.current() == null, "exception test leaves no active context");
        check(GL11.glGetInteger(GL11.GL_MATRIX_MODE) == GL11.GL_PROJECTION, "root context restores entry matrix mode");
        equalMatrix(entryMatrix, modelMatrix(), "root context restores entry modelview");
        check(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST) && Arrays.equals(entryClip, scissor()), "root context restores entry scissor");
    }

    private static void checkRgbUpload(int framebuffer, float scale) {
        resetTarget(framebuffer, scale);
        ByteBuffer rgb = BufferUtils.createByteBuffer(18);
        for (int[] color : RGB) for (int value : color) rgb.put((byte) value);
        rgb.flip();
        try (UiDrawContext context = UiDrawContext.begin(WIDTH, HEIGHT, scale);
             UiDrawContext.Scope parent = context.component(new Object(), .5F);
             UiDrawContext.Scope child = context.component(new Object(), .5F)) {
            near(.25, context.opacity(), "nested RGB context opacity");
            seedUploadState();
            State before = State.capture();
            RenderUtil.method11453(200, 110, 90, 60, rgb, 0xFFFFFFFF, 0, 0, 3, 2, false, false);
            before.assertRestored("RGB upload");
            check(rgb.position() == 0 && rgb.limit() == 18, "RGB upload preserves input buffer cursor");
            RenderUtil.method11453(200, 210, 90, 60, rgb, 0xFFFFFFFF, 0, 0, 3, 2, true, true);
            before.assertRestored("flipped RGB upload");
            RenderUtil.method11453(320, 110, 90, 60, rgb, 0x00FFFFFF, 0, 0, 3, 2, false, false);
            before.assertRestored("transparent RGB no-op");
            try (UiDrawContext.Scope ignored = context.push()) {
                context.pushClip(new UiRect(0, 0, 0, 0));
                State clipped = State.capture();
                RenderUtil.method11453(320, 110, 90, 60, rgb, 0xFFFFFFFF, 0, 0, 3, 2, false, false);
                clipped.assertRestored("fully clipped RGB no-op");
            }
            resetReadback();
            assertSentinel(sentinel0, 17, 39, 83);
            assertSentinel(sentinel1, 131, 53, 7);
            ByteBuffer pixels = readPixels();
            for (int row = 0; row < 2; row++) for (int col = 0; col < 3; col++) {
                assertRgb(sample(pixels, 215 + col * 30, 125 + row * 30, scale), RGB[row * 3 + col], "RGB row/column " + row + "/" + col);
                assertRgb(sample(pixels, 215 + col * 30, 225 + row * 30, scale), RGB[(1 - row) * 3 + 2 - col], "flipped RGB row/column " + row + "/" + col);
            }
            check(sample(pixels, 335, 125, scale).alpha == 0, "transparent/clipped RGB calls draw no pixels");
        }
        check(UiDrawContext.current() == null, "RGB context closes");
    }

    private static void seedUploadState() {
        GL20.glUseProgram(program);
        GL11.glEnable(GL11.GL_BLEND);
        GL14.glBlendFuncSeparate(GL11.GL_ONE_MINUS_DST_ALPHA, GL11.GL_DST_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_REVERSE_SUBTRACT, GL14.GL_FUNC_SUBTRACT);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_GREATER);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, .37F);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glCullFace(GL11.GL_FRONT);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glColor4f(.2F, .3F, .4F, .6F);
        for (int unit = 0; unit < 2; unit++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, unit == 0 ? sentinel0 : sentinel1);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_REPLACE);
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            GL11.glLoadIdentity();
            GL11.glTranslated(.125 * (unit + 1), .25, 0);
            GL11.glScaled(.7, 1.3, 1);
        }
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 8);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 7);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 2);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 1);
        GL11.glPixelStorei(GL11.GL_UNPACK_SWAP_BYTES, 1);
        GL11.glPixelStorei(GL11.GL_UNPACK_LSB_FIRST, 1);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 8);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 9);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 1);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 2);
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, packBuffer);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
    }

    private record State(Map<String, String> values) {
        static State capture() {
            Map<String, String> state = new LinkedHashMap<>();
            int[] names = {GL20.GL_CURRENT_PROGRAM, GL13.GL_ACTIVE_TEXTURE, GL11.GL_MATRIX_MODE,
                    GL11.GL_MODELVIEW_STACK_DEPTH, GL11.GL_PROJECTION_STACK_DEPTH,
                    GL14.GL_BLEND_SRC_RGB, GL14.GL_BLEND_DST_RGB, GL14.GL_BLEND_SRC_ALPHA, GL14.GL_BLEND_DST_ALPHA,
                    GL20.GL_BLEND_EQUATION_RGB, GL20.GL_BLEND_EQUATION_ALPHA, GL11.GL_DEPTH_FUNC,
                    GL11.GL_ALPHA_TEST_FUNC, GL11.GL_CULL_FACE_MODE, GL11.GL_UNPACK_ALIGNMENT,
                    GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS,
                    GL11.GL_UNPACK_SWAP_BYTES, GL11.GL_UNPACK_LSB_FIRST, GL11.GL_PACK_ALIGNMENT,
                    GL11.GL_PACK_ROW_LENGTH, GL11.GL_PACK_SKIP_ROWS, GL11.GL_PACK_SKIP_PIXELS,
                    GL21.GL_PIXEL_UNPACK_BUFFER_BINDING, GL21.GL_PIXEL_PACK_BUFFER_BINDING};
            for (int name : names) state.put("integer " + name, String.valueOf(GL11.glGetInteger(name)));
            int[] enabled = {GL11.GL_BLEND, GL11.GL_DEPTH_TEST, GL11.GL_ALPHA_TEST, GL11.GL_CULL_FACE,
                    GL11.GL_LIGHTING, GL11.GL_SCISSOR_TEST};
            for (int name : enabled) state.put("enabled " + name, String.valueOf(GL11.glIsEnabled(name)));
            state.put("depth write", String.valueOf(GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)));
            state.put("alpha reference", String.valueOf(GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF)));
            state.put("scissor box", Arrays.toString(scissor()));
            float[] color = new float[4];
            GL11.glGetFloatv(GL11.GL_CURRENT_COLOR, color);
            state.put("current color", Arrays.toString(color));
            state.put("model matrix", Arrays.toString(modelMatrix()));
            state.put("projection matrix", Arrays.toString(matrix(GL11.GL_PROJECTION_MATRIX)));
            int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            for (int unit = 0; unit < 2; unit++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
                state.put("texture " + unit, String.valueOf(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)));
                state.put("texture enabled " + unit, String.valueOf(GL11.glIsEnabled(GL11.GL_TEXTURE_2D)));
                state.put("texture env " + unit, String.valueOf(GL11.glGetTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE)));
                state.put("texture matrix " + unit, Arrays.toString(matrix(GL11.GL_TEXTURE_MATRIX)));
                state.put("texture stack depth " + unit, String.valueOf(GL11.glGetInteger(GL11.GL_TEXTURE_STACK_DEPTH)));
            }
            GL13.glActiveTexture(active);
            return new State(state);
        }
        void assertRestored(String label) {
            Map<String, String> after = capture().values;
            for (Map.Entry<String, String> entry : values.entrySet()) {
                check(entry.getValue().equals(after.get(entry.getKey())), label + " restores " + entry.getKey()
                        + ": expected " + entry.getValue() + ", actual " + after.get(entry.getKey()));
            }
        }
    }

    private static void resetTarget(int framebuffer, float scale) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glViewport(0, 0, WIDTH, HEIGHT);
        resetReadback();
        GL20.glUseProgram(0);
        for (int unit = 1; unit >= 0; unit--) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            GL11.glLoadIdentity();
        }
        int[] disabled = {GL11.GL_SCISSOR_TEST, GL11.GL_BLEND, GL11.GL_ALPHA_TEST, GL11.GL_DEPTH_TEST,
                GL11.GL_CULL_FACE, GL11.GL_LIGHTING, GL11.GL_STENCIL_TEST};
        for (int capability : disabled) GL11.glDisable(capability);
        GL11.glColorMask(true, true, true, true);
        GL11.glDepthMask(true);
        GL11.glStencilMask(0xFF);
        GL11.glClearColor(0, 0, 0, 0);
        GL11.glClearDepth(1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(0, WIDTH, HEIGHT, 0, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glScalef(scale, scale, 1);
    }

    private static void resetReadback() {
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
        int[] zero = {GL11.GL_PACK_ROW_LENGTH, GL11.GL_PACK_SKIP_ROWS, GL11.GL_PACK_SKIP_PIXELS,
                GL11.GL_PACK_SWAP_BYTES, GL11.GL_PACK_LSB_FIRST, GL11.GL_UNPACK_ROW_LENGTH,
                GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS, GL11.GL_UNPACK_SWAP_BYTES, GL11.GL_UNPACK_LSB_FIRST};
        for (int parameter : zero) GL11.glPixelStorei(parameter, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
    }

    private static int[] createTarget() {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, WIDTH, HEIGHT, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        int framebuffer = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
        int depth = GL30.glGenRenderbuffers();
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depth);
        GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, WIDTH, HEIGHT);
        GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL30.GL_RENDERBUFFER, depth);
        GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
        check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE, "complete RGBA/depth/stencil FBO");
        return new int[]{framebuffer, texture, depth};
    }

    private static int createSentinel(int red, int green, int blue) {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        ByteBuffer pixels = BufferUtils.createByteBuffer(16);
        for (int i = 0; i < 4; i++) pixels.put((byte) red).put((byte) green).put((byte) blue).put((byte) 255);
        pixels.flip();
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 2, 2, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        return texture;
    }

    private static void assertSentinel(int texture, int red, int green, int blue) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        check(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH) == 2
                && GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT) == 2, "RGB upload does not resize caller texture " + texture);
        ByteBuffer pixels = BufferUtils.createByteBuffer(16);
        GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        for (int i = 0; i < 4; i++) check((pixels.get(i * 4) & 255) == red && (pixels.get(i * 4 + 1) & 255) == green
                && (pixels.get(i * 4 + 2) & 255) == blue && (pixels.get(i * 4 + 3) & 255) == 255,
                "RGB upload preserves caller texture " + texture + " pixel " + i);
    }

    private static int createBuffer(int target) {
        int buffer = GL15.glGenBuffers();
        GL15.glBindBuffer(target, buffer);
        GL15.glBufferData(target, 4096L, GL15.GL_STREAM_DRAW);
        return buffer;
    }

    private static int createProgram() {
        int vertex = compile(GL20.GL_VERTEX_SHADER, "#version 120\nvoid main(){ gl_Position=ftransform(); gl_FrontColor=gl_Color; }\n");
        int fragment = compile(GL20.GL_FRAGMENT_SHADER, "#version 120\nvoid main(){ gl_FragColor=vec4(1,0,1,1); }\n");
        int result = GL20.glCreateProgram();
        GL20.glAttachShader(result, vertex);
        GL20.glAttachShader(result, fragment);
        GL20.glLinkProgram(result);
        check(GL20.glGetProgrami(result, GL20.GL_LINK_STATUS) != 0, "sentinel shader program links: " + GL20.glGetProgramInfoLog(result));
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);
        return result;
    }

    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        check(GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != 0, "sentinel shader compiles: " + GL20.glGetShaderInfoLog(shader));
        return shader;
    }

    private static ByteBuffer readPixels() {
        resetReadback();
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        return pixels;
    }

    private static Pixel sample(ByteBuffer pixels, double x, double y, float scale) {
        int pixelX = (int) Math.floor(x * scale), pixelY = (int) Math.floor(y * scale);
        check(pixelX >= 0 && pixelX < WIDTH && pixelY >= 0 && pixelY < HEIGHT, "sample lies inside FBO");
        int index = ((HEIGHT - 1 - pixelY) * WIDTH + pixelX) * 4;
        return new Pixel(pixels.get(index) & 255, pixels.get(index + 1) & 255, pixels.get(index + 2) & 255, pixels.get(index + 3) & 255);
    }

    private record Pixel(int red, int green, int blue, int alpha) { }

    private static void assertRgb(Pixel actual, int[] source, String label) {
        channel(actual.red, source[0] == 0 ? 0 : 64, label + " red: " + actual);
        channel(actual.green, source[1] == 0 ? 0 : 64, label + " green: " + actual);
        channel(actual.blue, source[2] == 0 ? 0 : 64, label + " blue: " + actual);
        channel(actual.alpha, 64, label + " alpha (.5*.5): " + actual);
    }

    private static void assertClip(UiRect logical, float scale) {
        int left = (int) Math.floor(logical.x() * scale), top = (int) Math.floor(logical.y() * scale);
        int right = (int) Math.ceil(logical.right() * scale), bottom = (int) Math.ceil(logical.bottom() * scale);
        check(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST), "child clip enables scissor");
        check(Arrays.equals(new int[]{left, HEIGHT - bottom, right - left, bottom - top}, scissor()), "child clip uses the same transformed bounds as pixels/hit testing");
    }

    private static int[] scissor() {
        int[] box = new int[4];
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, box);
        return box;
    }

    private static double[] modelMatrix() { return matrix(GL11.GL_MODELVIEW_MATRIX); }

    private static double[] matrix(int name) {
        double[] value = new double[16];
        GL11.glGetDoublev(name, value);
        return value;
    }

    private static void equalMatrix(double[] expected, double[] actual, String label) {
        for (int i = 0; i < expected.length; i++) near(expected[i], actual[i], label + " [" + i + "]");
    }

    private static void equalTransform(UiTransform expected, UiTransform actual, String label) {
        near(expected.m00(), actual.m00(), label + " m00");
        near(expected.m10(), actual.m10(), label + " m10");
        near(expected.m01(), actual.m01(), label + " m01");
        near(expected.m11(), actual.m11(), label + " m11");
        near(expected.tx(), actual.tx(), label + " tx");
        near(expected.ty(), actual.ty(), label + " ty");
    }

    private static void near(double expected, double actual, String label) {
        check(Double.isFinite(actual) && Math.abs(expected - actual) < .0001, label + ": expected " + expected + ", actual " + actual);
    }

    private static void channel(int actual, int expected, String label) {
        check(Math.abs(actual - expected) <= 2, label + ": expected " + expected + ", actual " + actual);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
