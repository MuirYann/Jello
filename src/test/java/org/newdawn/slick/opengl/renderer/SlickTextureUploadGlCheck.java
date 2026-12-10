package org.newdawn.slick.opengl.renderer;

import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.newdawn.slick.opengl.Texture;
import org.newdawn.slick.util.BufferedImageUtil;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;

/** Real GPU uploads under inherited Minecraft pixel-store state, without starting the game. */
public final class SlickTextureUploadGlCheck {
    private static final int[] UNPACK_NAMES = {
            GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH,
            GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS,
            GL11.GL_UNPACK_SWAP_BYTES, GL11.GL_UNPACK_LSB_FIRST,
            GL12.GL_UNPACK_IMAGE_HEIGHT, GL12.GL_UNPACK_SKIP_IMAGES
    };
    private static final int[] DIRTY_UNPACK = {8, 17, 3, 5, 1, 1, 19, 2};
    private static int assertions;

    public static void main(String[] args) throws Exception {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0;
        int unpackBuffer = 0;
        try {
            check(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(16, 16, "Slick texture upload regression", 0, 0);
            check(window != 0, "hidden compatibility context");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            System.out.println("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            System.out.println("Renderer: " + GL11.glGetString(GL11.GL_RENDERER));

            // This first case also fails safely with the old uploader: a shorter stride
            // reads within the allocation but duplicates pixels from the previous row.
            resetUnpack();
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 2);
            checkImage(true, 4, 2, "inherited shorter row length");

            resetUnpack();
            checkImage(false, 2, 3, "tightly packed six-byte RGB rows");

            unpackBuffer = GL15.glGenBuffers();
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
            GL15.glBufferData(GL21.GL_PIXEL_UNPACK_BUFFER, 256L, GL15.GL_STATIC_DRAW);
            seedUnpack(unpackBuffer);
            checkImage(true, 5, 3, "RGBA with inherited skips, stride and unpack PBO");
            seedUnpack(unpackBuffer);
            checkImage(false, 1, 3, "RGB with inherited skips, stride and unpack PBO");
            seedUnpack(unpackBuffer);
            checkSubImage();
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "no final OpenGL errors");
            System.out.println("SlickTextureUploadGlCheck: " + assertions + " assertions passed");
        } finally {
            if (window != 0) {
                GLFW.glfwMakeContextCurrent(window);
                if (unpackBuffer != 0) GL15.glDeleteBuffers(unpackBuffer);
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void checkImage(boolean alpha, int width, int height, String description) throws Exception {
        BufferedImage image = new BufferedImage(width, height,
                alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) image.setRGB(x, y, color(x, y));
        }
        UnpackState before = UnpackState.capture();
        Texture texture = BufferedImageUtil.getTexture(description, image);
        try {
            before.assertRestored(description);
            check(GL11.glGetError() == GL11.GL_NO_ERROR, description + ": upload succeeds");
            check(texture.getImageWidth() == width && texture.getImageHeight() == height,
                    description + ": logical dimensions retained");
            check(texture.hasAlpha() == alpha, description + ": alpha format retained");
            ByteBuffer pixels = readTexture(texture.getTextureWidth(), texture.getTextureHeight());
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    checkPixel(pixels, texture.getTextureWidth(), x, y, color(x, y), description);
                }
            }
        } finally {
            texture.release();
        }
    }

    private static void checkSubImage() {
        ImmediateModeOGLRenderer renderer = new ImmediateModeOGLRenderer();
        UnpackState before = UnpackState.capture();
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        try {
            renderer.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8,
                    4, 4, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, BufferUtils.createByteBuffer(4 * 4 * 4));
            before.assertRestored("direct texture allocation");
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "direct texture allocation succeeds");
            ByteBuffer patch = BufferUtils.createByteBuffer(32);
            patch.putInt(0x12345678);
            for (int y = 0; y < 3; y++) {
                for (int x = 0; x < 2; x++) {
                    int color = color(x, y);
                    patch.put((byte) (color >>> 16)).put((byte) (color >>> 8))
                            .put((byte) color).put((byte) (37 + 41 * y));
                }
            }
            patch.putInt(0x76543210).flip();
            patch.position(4).limit(28);
            renderer.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 1, 1, 2, 3,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, patch);
            before.assertRestored("subimage upload");
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "subimage upload succeeds");
            check(patch.position() == 4 && patch.limit() == 28, "upload preserves nonzero buffer bounds");
            ByteBuffer pixels = readTexture(4, 4);
            for (int y = 0; y < 4; y++) {
                for (int x = 0; x < 4; x++) {
                    int expected = x >= 1 && x < 3 && y >= 1
                            ? color(x - 1, y - 1) & 0x00FFFFFF | (37 + 41 * (y - 1)) << 24 : 0;
                    checkPixel(pixels, 4, x, y, expected, "subimage patch and unchanged border");
                }
            }

            // A rejected GL command must still restore the caller's unpack state.
            renderer.glTexImage2D(0, 0, GL11.GL_RGBA8, 2, 2, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, BufferUtils.createByteBuffer(16));
            before.assertRestored("rejected upload");
            check(GL11.glGetError() == GL11.GL_INVALID_ENUM, "invalid target is rejected by OpenGL");

            renderer.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 2, 2, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null);
            before.assertRestored("allocation-only upload");
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "null buffer allocates without reading unpack PBO");
            check(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH) == 2,
                    "allocation-only upload sets texture dimensions");

            try {
                renderer.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 1, 1,
                        GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null);
                throw new AssertionError("null subimage must be rejected by LWJGL");
            } catch (NullPointerException expected) {
                before.assertRestored("exceptional upload");
            }
        } finally {
            GL11.glDeleteTextures(texture);
        }
    }

    private static int color(int x, int y) {
        return 0xFF000000 | (19 + 37 * x) << 16 | (29 + 61 * y) << 8 | (43 + 13 * x + 17 * y);
    }

    private static ByteBuffer readTexture(int width, int height) {
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
        ByteBuffer pixels = BufferUtils.createByteBuffer(width * height * 4);
        GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        check(GL11.glGetError() == GL11.GL_NO_ERROR, "texture readback succeeds");
        return pixels;
    }

    private static void checkPixel(ByteBuffer pixels, int width, int x, int y, int expected, String description) {
        int offset = (y * width + x) * 4;
        int actual = (pixels.get(offset + 3) & 255) << 24 | (pixels.get(offset) & 255) << 16
                | (pixels.get(offset + 1) & 255) << 8 | pixels.get(offset + 2) & 255;
        check(actual == expected, description + " pixel (" + x + "," + y + "): expected "
                + Integer.toHexString(expected) + ", got " + Integer.toHexString(actual));
    }

    private static void resetUnpack() {
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
        for (int name : UNPACK_NAMES) GL11.glPixelStorei(name, name == GL11.GL_UNPACK_ALIGNMENT ? 4 : 0);
    }

    private static void seedUnpack(int unpackBuffer) {
        for (int i = 0; i < UNPACK_NAMES.length; i++) GL11.glPixelStorei(UNPACK_NAMES[i], DIRTY_UNPACK[i]);
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
    }

    private record UnpackState(int[] values, int buffer) {
        static UnpackState capture() {
            int[] values = new int[UNPACK_NAMES.length];
            for (int i = 0; i < values.length; i++) values[i] = GL11.glGetInteger(UNPACK_NAMES[i]);
            return new UnpackState(values, GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING));
        }

        void assertRestored(String description) {
            for (int i = 0; i < values.length; i++) {
                check(GL11.glGetInteger(UNPACK_NAMES[i]) == values[i],
                        description + ": restores unpack setting " + UNPACK_NAMES[i]);
            }
            check(GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING) == buffer,
                    description + ": restores unpack PBO");
        }
    }

    private static void check(boolean passed, String description) {
        assertions++;
        if (!passed) throw new AssertionError(description);
    }
}
