package com.mentalfrostbyte.jello.util.client.render.ui;

import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Hidden-window GPU checks for the production compatibility-profile UI shape renderer. */
public final class UiShapeGlCheck {
    private static final int WIDTH = 1024;
    private static final int HEIGHT = 768;
    private static final float[] SCALES = {1.0F, 1.5F, 1.75F, 2.0F};
    private static int assertions;

    private UiShapeGlCheck() {
    }

    public static void main(String[] args) throws Exception {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        if (!GLFW.glfwInit()) {
            throw new IllegalStateException("GLFW initialization failed");
        }

        long window = 0L;
        int framebuffer = 0;
        int colorTexture = 0;
        int stencilBuffer = 0;
        int sentinelProgram = 0;
        try {
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(16, 16, "UI shape GPU regression", 0L, 0L);
            check(window != 0L, "hidden compatibility OpenGL window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            check(GL.getCapabilities().OpenGL30, "OpenGL 3.0 framebuffer support");
            check(GL.getCapabilities().OpenGL21, "GLSL 1.20 compatibility support");
            System.out.println("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            System.out.println("Renderer: " + GL11.glGetString(GL11.GL_RENDERER));

            int maxTextureSize = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
            check(maxTextureSize >= WIDTH && maxTextureSize >= HEIGHT, "driver supports the regression FBO size");
            int[] target = createTarget();
            framebuffer = target[0];
            colorTexture = target[1];
            stencilBuffer = target[2];
            sentinelProgram = createSentinelProgram();

            for (float scale : SCALES) {
                ByteBuffer pixels = renderAtScale(framebuffer, scale);
                savePreview(pixels);
                verifyPixels(pixels, scale);
                check(GL11.glGetError() == GL11.GL_NO_ERROR, "no GL error at scale " + scale);
            }
            System.out.println("PASSED: " + assertions + " UI shape GPU assertions");
        } finally {
            if (window != 0L) {
                GLFW.glfwMakeContextCurrent(window);
                UiShapeRenderer.cleanup();
                if (sentinelProgram != 0) {
                    GL20.glUseProgram(0);
                    GL20.glDeleteProgram(sentinelProgram);
                }
                if (framebuffer != 0) GL30.glDeleteFramebuffers(framebuffer);
                if (colorTexture != 0) GL11.glDeleteTextures(colorTexture);
                if (stencilBuffer != 0) GL30.glDeleteRenderbuffers(stencilBuffer);
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static ByteBuffer renderAtScale(int framebuffer, float scale) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glViewport(0, 0, WIDTH, HEIGHT);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL20.glUseProgram(0);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glColorMask(true, true, true, true);
        GL11.glDepthMask(true);
        GL11.glClearColor(0.0F, 0.0F, 0.0F, 0.0F);
        GL11.glClearStencil(0);
        GL11.glStencilMask(0xFF);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(0.0, WIDTH, HEIGHT, 0.0, -1.0, 1.0);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glScalef(scale, scale, 1.0F);

        // A real opaque backdrop makes the translucent panel check exercise GL blending, not a
        // CPU-side reconstruction of the fragment shader's output.
        drawSolidRect(320, 20, 70, 54, 0.0F, 0.0F, 1.0F, 1.0F);

        checkedRectangle(20, 20, 70, 54, 16, 0xFFEF3340, 0, 0);
        checkedRectangle(115, 20, 70, 54, 12, 0x00000000, 1.0F, 0xFF30E060);
        checkedShadow(210, 20, 70, 54, 12, 8, 0, 0xC0FFFFFF);
        checkedRectangle(320, 20, 70, 54, 12, 0x80FF0000, 0, 0);
        checkedNestedClip(scale);
        checkedRoundedStencilMask(scale);

        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        return pixels;
    }

    private static void checkedRectangle(float x, float y, float width, float height, float radius,
                                         int fill, float strokeWidth, int stroke) {
        seedDriverState();
        DriverState before = DriverState.capture();
        ScissorState clipBefore = ScissorState.capture();
        UiShapeRenderer.rectangle(x, y, width, height, radius, fill, strokeWidth, stroke);
        before.assertRestored("rectangle");
        clipBefore.assertRestored("rectangle scissor");
    }

    private static void checkedShadow(float x, float y, float width, float height, float radius,
                                      float sigma, float spread, int color) {
        seedDriverState();
        DriverState before = DriverState.capture();
        ScissorState clipBefore = ScissorState.capture();
        UiShapeRenderer.shadow(x, y, width, height, radius, sigma, spread, color);
        before.assertRestored("shadow");
        clipBefore.assertRestored("shadow scissor");
    }

    private static void checkedNestedClip(float scale) {
        UiClipStack clips = new UiClipStack(WIDTH, HEIGHT);
        clips.push(new UiRect(420.0 * scale, 130.0 * scale, 60.0 * scale, 50.0 * scale));
        clips.push(new UiRect(440.0 * scale, 150.0 * scale, 20.0 * scale, 20.0 * scale));
        UiClipStack.PixelRect clip = clips.current();
        check(clip.x() == (int) Math.floor(440.0 * scale)
                        && clip.y() == (int) Math.floor(150.0 * scale)
                        && clip.width() == (int) Math.ceil(460.0 * scale) - clip.x()
                        && clip.height() == (int) Math.ceil(170.0 * scale) - clip.y(),
                "nested clip resolves to the parent/child intersection at scale " + scale);

        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(clip.x(), HEIGHT - clip.y() - clip.height(), clip.width(), clip.height());
        seedDriverState();
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(clip.x(), HEIGHT - clip.y() - clip.height(), clip.width(), clip.height());
        DriverState before = DriverState.capture();
        ScissorState clipBefore = ScissorState.capture();
        UiShapeRenderer.rectangle(410, 120, 80, 70, 8, 0xFFFFD000, 0, 0);
        before.assertRestored("nested scissor rectangle");
        clipBefore.assertRestored("nested scissor box");
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    private static void checkedRoundedStencilMask(float scale) {
        seedDriverState();
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
        GL11.glStencilMask(0xFF);
        GL11.glStencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        UiShapeRenderer.mask(420, 250, 100, 80, 25);
        check(GL11.glIsEnabled(GL11.GL_STENCIL_TEST), "mask preserves caller stencil enable state at scale " + scale);

        GL11.glStencilMask(0x00);
        GL11.glStencilFunc(GL11.GL_EQUAL, 1, 0xFF);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_BLEND);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        drawSolidRect(400, 230, 140, 120, 0.0F, 1.0F, 0.0F, 1.0F);
        GL11.glDisable(GL11.GL_STENCIL_TEST);

        // The rounded interior receives green; points inside the mask's enclosing quad but
        // outside its rounded contour remain untouched, exposing the transparent-quad bug.
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        Pixel inside = sample(pixels, 460, 290, scale);
        Pixel corner = sample(pixels, 420, 250, scale);
        Pixel transparentQuadOnly = sample(pixels, 405, 255, scale);
        int stencilX = (int) Math.floor(460 * scale);
        int stencilY = HEIGHT - 1 - (int) Math.floor(290 * scale);
        int cornerX = (int) Math.floor(420 * scale);
        int cornerY = HEIGHT - 1 - (int) Math.floor(250 * scale);
        int quadOnlyX = (int) Math.floor(405 * scale);
        int quadOnlyY = HEIGHT - 1 - (int) Math.floor(255 * scale);
        ByteBuffer stencilPixel = BufferUtils.createByteBuffer(1);
        GL11.glReadPixels(stencilX, stencilY, 1, 1, GL11.GL_STENCIL_INDEX, GL11.GL_UNSIGNED_BYTE, stencilPixel);
        ByteBuffer cornerStencil = BufferUtils.createByteBuffer(1);
        GL11.glReadPixels(cornerX, cornerY, 1, 1, GL11.GL_STENCIL_INDEX, GL11.GL_UNSIGNED_BYTE, cornerStencil);
        ByteBuffer quadOnlyStencil = BufferUtils.createByteBuffer(1);
        GL11.glReadPixels(quadOnlyX, quadOnlyY, 1, 1, GL11.GL_STENCIL_INDEX, GL11.GL_UNSIGNED_BYTE, quadOnlyStencil);
        check((stencilPixel.get(0) & 255) == 1, "stencil receives mask interior at scale " + scale);
        check((cornerStencil.get(0) & 255) == 0, "stencil rejects rounded corner at scale " + scale);
        check((quadOnlyStencil.get(0) & 255) == 0, "stencil rejects transparent quad-only area at scale " + scale);
        check(inside.green() > 245 && inside.alpha() > 245, "stencil mask keeps pixels inside rounded contour at scale " + scale + ": " + inside);
        check(corner.alpha() < 8, "stencil mask rejects the rounded corner at scale " + scale + ": " + corner);
        check(transparentQuadOnly.alpha() < 8, "mask quad corners do not become a full rectangle at scale " + scale + ": " + transparentQuadOnly);

        seedDriverState();
        GL11.glDisable(GL11.GL_STENCIL_TEST);
    }

    private static void verifyPixels(ByteBuffer pixels, float scale) {
        Pixel roundedCenter = sample(pixels, 55, 47, scale);
        check(roundedCenter.red() > 220 && roundedCenter.green() < 90 && roundedCenter.alpha() > 245,
                "rounded rectangle center is filled at scale " + scale + ": " + roundedCenter);
        Pixel roundedCorner = sample(pixels, 22, 22, scale);
        check(roundedCorner.alpha() < 8, "rounded rectangle corner remains transparent at scale " + scale + ": " + roundedCorner);

        Pixel strokeCenter = sample(pixels, 150, 47, scale);
        int strokeEdgeAlpha = maxAlpha(pixels, 115.0, 42.0, 117.0, 52.0, scale);
        check(strokeCenter.alpha() < 8, "stroke-only rectangle center stays transparent at scale " + scale + ": " + strokeCenter);
        check(strokeEdgeAlpha > 120, "one-logical-pixel stroke is visible at scale " + scale + " (max alpha " + strokeEdgeAlpha + ")");

        Pixel shadowCenter = sample(pixels, 245, 47, scale);
        int shadowNear = maxAlpha(pixels, 204.0, 42.0, 208.0, 52.0, scale);
        int shadowFar = maxAlpha(pixels, 188.0, 42.0, 192.0, 52.0, scale);
        check(shadowCenter.alpha() < 8, "shadow leaves the shape center empty at scale " + scale + ": " + shadowCenter);
        check(shadowNear > 30 && shadowNear > shadowFar + 35,
                "shadow fades toward its outer edge at scale " + scale + " (near=" + shadowNear + ", far=" + shadowFar + ")");

        Pixel blended = sample(pixels, 355, 47, scale);
        check(blended.red() >= 115 && blended.red() <= 145
                        && blended.green() < 8 && blended.blue() >= 110 && blended.blue() <= 145
                        && blended.alpha() > 245,
                "50% red over opaque blue is blended by the GPU at scale " + scale + ": " + blended);

        Pixel clippedInside = sample(pixels, 450, 160, scale);
        Pixel clippedByChild = sample(pixels, 430, 140, scale);
        Pixel clippedByParent = sample(pixels, 480, 140, scale);
        check(clippedInside.red() > 230 && clippedInside.green() > 160,
                "nested scissor retains the intersection at scale " + scale + ": " + clippedInside);
        check(clippedByChild.alpha() < 8,
                "nested child scissor clips outside its bounds at scale " + scale + ": " + clippedByChild);
        check(clippedByParent.alpha() < 8,
                "nested parent scissor clips outside its bounds at scale " + scale + ": " + clippedByParent);
    }

    private static void seedDriverState() {
        GL20.glUseProgram(sentinelProgramForState());
        GL11.glEnable(GL11.GL_BLEND);
        GL14.glBlendFuncSeparate(GL11.GL_ONE_MINUS_DST_ALPHA, GL11.GL_DST_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_GREATER);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.37F);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glCullFace(GL11.GL_FRONT);
    }

    private static int sentinelProgram;

    private static int sentinelProgramForState() {
        return sentinelProgram;
    }

    private static void drawSolidRect(float x, float y, float width, float height,
                                      float red, float green, float blue, float alpha) {
        GL20.glUseProgram(0);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(red, green, blue, alpha);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(x, y);
        GL11.glVertex2f(x, y + height);
        GL11.glVertex2f(x + width, y + height);
        GL11.glVertex2f(x + width, y);
        GL11.glEnd();
    }

    private static int[] createTarget() {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, WIDTH, HEIGHT, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);

        int framebuffer = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, texture, 0);
        int stencil = GL30.glGenRenderbuffers();
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, stencil);
        GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, WIDTH, HEIGHT);
        GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT,
                GL30.GL_RENDERBUFFER, stencil);
        GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
        check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE,
                "complete RGBA framebuffer with stencil attachment");
        check(GL11.glGetInteger(GL11.GL_STENCIL_BITS) >= 8, "FBO exposes an eight-bit stencil attachment");
        return new int[]{framebuffer, texture, stencil};
    }

    private static int createSentinelProgram() {
        int vertex = compile(GL20.GL_VERTEX_SHADER,
                "#version 120\nvoid main(){ gl_Position = ftransform(); }\n");
        int fragment = compile(GL20.GL_FRAGMENT_SHADER,
                "#version 120\nvoid main(){ gl_FragColor = gl_Color; }\n");
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vertex);
        GL20.glAttachShader(program, fragment);
        GL20.glLinkProgram(program);
        check(GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) != 0,
                "sentinel program links: " + GL20.glGetProgramInfoLog(program));
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);
        sentinelProgram = program;
        return program;
    }

    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        check(GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != 0,
                "sentinel shader compiles: " + GL20.glGetShaderInfoLog(shader));
        return shader;
    }

    private static Pixel sample(ByteBuffer pixels, double logicalX, double logicalY, float scale) {
        int x = (int) Math.floor(logicalX * scale);
        int yFromTop = (int) Math.floor(logicalY * scale);
        return pixel(pixels, x, yFromTop);
    }

    private static int maxAlpha(ByteBuffer pixels, double left, double top, double right, double bottom, float scale) {
        int minX = Math.max(0, (int) Math.floor(left * scale));
        int maxX = Math.min(WIDTH, (int) Math.ceil(right * scale));
        int minY = Math.max(0, (int) Math.floor(top * scale));
        int maxY = Math.min(HEIGHT, (int) Math.ceil(bottom * scale));
        int result = 0;
        for (int y = minY; y < maxY; y++) {
            for (int x = minX; x < maxX; x++) {
                result = Math.max(result, pixel(pixels, x, y).alpha());
            }
        }
        return result;
    }

    private static Pixel pixel(ByteBuffer pixels, int x, int yFromTop) {
        if (x < 0 || x >= WIDTH || yFromTop < 0 || yFromTop >= HEIGHT) {
            throw new AssertionError("Sample outside test FBO: " + x + "," + yFromTop);
        }
        int index = ((HEIGHT - 1 - yFromTop) * WIDTH + x) * 4;
        return new Pixel(pixels.get(index) & 255, pixels.get(index + 1) & 255,
                pixels.get(index + 2) & 255, pixels.get(index + 3) & 255);
    }

    private static void savePreview(ByteBuffer pixels) throws IOException {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                Pixel pixel = pixel(pixels, x, y);
                image.setRGB(x, y, pixel.alpha() << 24 | pixel.red() << 16 | pixel.green() << 8 | pixel.blue());
            }
        }
        Path output = Paths.get("target", "ui-render-preview.png");
        Files.createDirectories(output.getParent());
        ImageIO.write(image, "png", output.toFile());
        System.out.println("Preview: " + output.toAbsolutePath());
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private record Pixel(int red, int green, int blue, int alpha) {
    }

    private record DriverState(int program,
                               boolean blendEnabled, int blendSrcRgb, int blendDstRgb,
                               int blendSrcAlpha, int blendDstAlpha,
                               boolean depthEnabled, int depthFunction, boolean depthWrite,
                               boolean alphaEnabled, int alphaFunction, float alphaReference,
                               boolean cullEnabled, int cullFace) {
        static DriverState capture() {
            return new DriverState(
                    GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                    GL11.glIsEnabled(GL11.GL_BLEND), GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_RGB), GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    GL11.glIsEnabled(GL11.GL_DEPTH_TEST), GL11.glGetInteger(GL11.GL_DEPTH_FUNC),
                    GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                    GL11.glIsEnabled(GL11.GL_ALPHA_TEST), GL11.glGetInteger(GL11.GL_ALPHA_TEST_FUNC),
                    GL11.glGetFloat(GL11.GL_ALPHA_TEST_REF),
                    GL11.glIsEnabled(GL11.GL_CULL_FACE), GL11.glGetInteger(GL11.GL_CULL_FACE_MODE));
        }
        void assertRestored(String label) {
            DriverState after = capture();
            check(after.program == program, label + " restores the previously bound shader program");
            check(after.blendEnabled == blendEnabled && after.blendSrcRgb == blendSrcRgb
                            && after.blendDstRgb == blendDstRgb && after.blendSrcAlpha == blendSrcAlpha
                            && after.blendDstAlpha == blendDstAlpha,
                    label + " restores blend enable and factors");
            check(after.depthEnabled == depthEnabled && after.depthFunction == depthFunction
                            && after.depthWrite == depthWrite,
                    label + " restores depth-test function and write mask");
            check(after.alphaEnabled == alphaEnabled && after.alphaFunction == alphaFunction
                            && Math.abs(after.alphaReference - alphaReference) < 0.0001F,
                    label + " restores alpha-test state");
            check(after.cullEnabled == cullEnabled && after.cullFace == cullFace,
                    label + " restores face-cull state");
        }
    }

    private record ScissorState(boolean enabled, int x, int y, int width, int height) {
        static ScissorState capture() {
            int[] box = new int[4];
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, box);
            return new ScissorState(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST), box[0], box[1], box[2], box[3]);
        }
        void assertRestored(String label) {
            ScissorState after = capture();
            check(after.equals(this), label + " restores scissor enable and box");
        }
    }
}
