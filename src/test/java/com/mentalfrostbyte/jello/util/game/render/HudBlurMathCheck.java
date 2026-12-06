package com.mentalfrostbyte.jello.util.game.render;

import net.minecraft.util.math.vector.Matrix4f;

import java.nio.FloatBuffer;

/** Standalone geometry/coverage regressions; does not initialize Minecraft or OpenGL. */
public final class HudBlurMathCheck {
    private static int assertions;

    public static void main(String[] args) {
        testCoverageLifetimeAndClipping();
        testSeparablePassDependencies();
        testAnimatedProjection();
        testRotatedQuadProjection();
        testTiltedQuadProjection();
        testInvalidProjection();
        System.out.println("PASSED: " + assertions + " HUD blur math assertions");
    }

    private static void testCoverageLifetimeAndClipping() {
        BlurRegion region = new BlurRegion();
        check(!region.covers(0, 0, 1, 1), "unrendered texture is not covered");
        check(region.set(100, 20, 400, 180, 1920, 1080), "player list region");
        check(region.covers(100, 20, 400, 180), "same-scene reuse");
        check(!region.covers(99, 20, 400, 180), "no one-pixel stale border allowance");
        region.invalidate();
        check(!region.covers(100, 20, 400, 180), "new scene requires a new blur");
        region.set(100, 20, 400, 180, 1920, 1080);
        region.set(800, 600, 100, 100, 1920, 1080);
        check(!region.covers(100, 20, 400, 180), "another output region cannot validate PlayerList");
        check(region.set(-10, -5, 30, 20, 1920, 1080), "partly offscreen clip");
        check(region.left == 0 && region.top == 0 && region.right == 20 && region.bottom == 15,
                "negative origin shrinks the clipped size");
        check(!region.set(1921, 0, 10, 10, 1920, 1080), "fully offscreen rectangle");
        check(!region.covers(0, 0, 1, 1), "failed clip invalidates coverage");
        check(region.set(1900, 1000, Integer.MAX_VALUE, Integer.MAX_VALUE, 1920, 1080),
                "oversized request avoids integer overflow");
        check(region.right == 1920 && region.bottom == 1080, "oversized request clamps");
        check(!region.set(0, 0, 0, 10, 1920, 1080), "empty request");
    }

    private static void testSeparablePassDependencies() {
        int height = 160;
        int radius = 35;
        BlurRegion region = new BlurRegion();
        for (int top : new int[]{-10, 0, 2, 40, 100, 150}) {
            region.set(5, top, 30, 50, 100, height);
            int firstTop = region.firstPassTop(radius + 1);
            int firstBottom = region.firstPassBottom(radius + 1, height);
            check(firstTop >= 0 && firstBottom <= height, "first pass fits framebuffer");
            for (int y = region.top; y < region.bottom; ++y) {
                for (int offset = -radius; offset <= radius; ++offset) {
                    int sampledY = Math.max(0, Math.min(height - 1, y + offset));
                    check(sampledY >= firstTop && sampledY < firstBottom,
                            "vertical pass never reads an unrendered horizontal row");
                }
            }
        }
    }

    private static void testAnimatedProjection() {
        for (float guiScale : new float[]{1.0F, 1.5F, 1.75F, 2.0F, 3.0F}) {
            for (int framebufferWidth : new int[]{1280, 1920, 2560}) {
                int framebufferHeight = framebufferWidth * 9 / 16;
                float guiWidth = framebufferWidth / guiScale;
                float guiHeight = framebufferHeight / guiScale;
                FloatBuffer projection = identity();
                projection.put(0, 2.0F / guiWidth).put(5, -2.0F / guiHeight);
                projection.put(12, -1.0F).put(13, 1.0F);
                FloatBuffer modelview = identity();
                modelview.put(14, -2000.0F);
                for (float animationScale : new float[]{0.94F, 0.97F, 1.0F}) {
                    float centerX = guiWidth / 2.0F;
                    float centerY = 110.0F;
                    Matrix4f local = Matrix4f.makeTranslate(centerX, centerY, 0.0F);
                    local.mul(Matrix4f.makeScale(animationScale, animationScale, 1.0F));
                    local.mul(Matrix4f.makeTranslate(-centerX, -centerY, 0.0F));
                    for (float[] corner : new float[][]{{20, 9}, {20, 220}, {400, 9}, {400, 220}}) {
                        float[] projected = BlurSampling.project(local, projection, modelview,
                                corner[0], corner[1], framebufferWidth, framebufferHeight);
                        close(projected[0], (centerX + (corner[0] - centerX) * animationScale) * guiScale,
                                "animated quad/source X agree");
                        close(projected[1], (centerY + (corner[1] - centerY) * animationScale) * guiScale,
                                "animated quad/source Y agree");
                    }
                }
                float[] untransformed = BlurSampling.project(null, projection, modelview,
                        10, 20, framebufferWidth, framebufferHeight);
                close(untransformed[0], 10 * guiScale, "legacy GL-only X");
                close(untransformed[1], 20 * guiScale, "legacy GL-only Y");
            }
        }
    }

    private static void testRotatedQuadProjection() {
        int width = 200;
        int height = 160;
        FloatBuffer projection = identity();
        projection.put(0, 2.0F / width).put(5, -2.0F / height).put(12, -1.0F).put(13, 1.0F);
        float angle = (float) Math.toRadians(30.0);
        float cosine = (float) Math.cos(angle);
        float sine = (float) Math.sin(angle);
        FloatBuffer modelview = identity();
        modelview.put(0, cosine).put(1, sine).put(4, -sine).put(5, cosine);
        modelview.put(12, 70.0F).put(13, 20.0F);
        float[][] corners = BlurSampling.projectQuad(null, projection, modelview,
                20.0F, 30.0F, 80.0F, 40.0F, width, height);
        check(corners != null && corners.length == 4, "rotated quad has all four corners");
        float[][] local = {{20, 30}, {100, 30}, {100, 70}, {20, 70}};
        for (int i = 0; i < local.length; ++i) {
            close(corners[i][0], 70.0F + cosine * local[i][0] - sine * local[i][1], "rotated corner X");
            close(corners[i][1], 20.0F + sine * local[i][0] + cosine * local[i][1], "rotated corner Y");
        }
        check(corners[3][0] < Math.min(corners[0][0], corners[2][0]),
                "bottom-left extends outside the old diagonal coverage");
        check(corners[1][0] > Math.max(corners[0][0], corners[2][0]),
                "top-right extends outside the old diagonal coverage");
        check(Math.abs(corners[0][0] - corners[3][0]) > 1.0F
                        && Math.abs(corners[0][1] - corners[1][1]) > 1.0F,
                "rotated UVs must use each vertex's projected X and Y");
    }

    private static void testTiltedQuadProjection() {
        int width = 1280;
        int height = 720;
        float focal = (float) (1.0 / Math.tan(Math.toRadians(75.0) / 2.0));
        FloatBuffer projection = identity();
        projection.put(0, focal / ((float) width / height)).put(5, focal).put(11, -1.0F).put(15, 0.0F);
        float yaw = (float) Math.toRadians(25.0);
        float roll = (float) Math.toRadians(15.0);
        float cy = (float) Math.cos(yaw);
        float sy = (float) Math.sin(yaw);
        float cr = (float) Math.cos(roll);
        float sr = (float) Math.sin(roll);
        FloatBuffer modelview = identity();
        modelview.put(0, cr * cy).put(1, sr * cy).put(2, -sy);
        modelview.put(4, -sr).put(5, cr).put(8, cr * sy).put(9, sr * sy).put(10, cy);
        modelview.put(12, 0.7F).put(13, 0.1F).put(14, -4.0F);
        Matrix4f local = Matrix4f.makeTranslate(0.2F, -0.1F, 0.0F);
        local.mul(Matrix4f.makeScale(-0.7F, -0.7F, 0.7F));
        float[][] corners = BlurSampling.projectQuad(local, projection, modelview,
                -0.8F, -0.4F, 1.6F, 0.8F, width, height);
        check(corners != null, "tilted mirrored billboard remains in front of the camera");
        float[][] points = {{-0.8F, -0.4F}, {0.8F, -0.4F}, {0.8F, 0.4F}, {-0.8F, 0.4F}};
        for (int i = 0; i < points.length; ++i) {
            float x = 0.2F - 0.7F * points[i][0];
            float y = -0.1F - 0.7F * points[i][1];
            float viewX = cr * cy * x - sr * y + 0.7F;
            float viewY = sr * cy * x + cr * y + 0.1F;
            float distance = 4.0F + sy * x;
            close(corners[i][0], width / 2.0F + focal * height / 2.0F * viewX / distance,
                    "perspective corner X");
            close(corners[i][1], height / 2.0F - focal * height / 2.0F * viewY / distance,
                    "perspective corner Y");
        }
    }

    private static void testInvalidProjection() {
        FloatBuffer projection = identity();
        FloatBuffer modelview = identity();
        check(BlurSampling.project(null, projection, modelview, Float.NaN, 0, 200, 100) == null,
                "NaN coordinate is rejected");
        check(BlurSampling.project(null, projection, modelview, 0, Float.POSITIVE_INFINITY, 200, 100) == null,
                "infinite coordinate is rejected");
        check(BlurSampling.project(null, projection, modelview, 0, 0, 0, 100) == null,
                "empty framebuffer is rejected");
        projection.put(15, 0.0F);
        check(BlurSampling.project(null, projection, modelview, 0, 0, 200, 100) == null,
                "camera plane is rejected instead of replacing W with one");
        projection.put(15, -1.0F);
        check(BlurSampling.project(null, projection, modelview, 0, 0, 200, 100) == null,
                "point behind the camera is rejected");
        projection.put(15, 1.0E-7F);
        check(BlurSampling.project(null, projection, modelview, 0, 0, 200, 100) == null,
                "unstable near-zero W is rejected");
        projection.put(15, Float.POSITIVE_INFINITY);
        check(BlurSampling.project(null, projection, modelview, 0, 0, 200, 100) == null,
                "nonfinite W is rejected");
        projection.put(15, 1.0F).put(0, Float.NaN);
        check(BlurSampling.project(null, projection, modelview, 0, 0, 200, 100) == null,
                "nonfinite projection matrix is rejected");
        projection.put(0, 1.0F);
        modelview.put(12, Float.NEGATIVE_INFINITY);
        check(BlurSampling.project(null, projection, modelview, 0, 0, 200, 100) == null,
                "nonfinite modelview matrix is rejected");
        modelview.put(12, 0.0F);
        projection.put(15, 2.0E-5F);
        check(BlurSampling.project(null, projection, modelview, Float.MAX_VALUE, 0, 200, 100) == null,
                "nonfinite result after perspective division is rejected");
        projection = identity();
        projection.put(3, 1.0F).put(15, 0.5F);
        check(BlurSampling.projectQuad(null, projection, modelview, -1, -1, 2, 2, 200, 100) == null,
                "quad crossing the camera plane is rejected");
        check(BlurSampling.projectQuad(null, identity(), modelview, 0, 0, Float.NaN, 2, 200, 100) == null,
                "nonfinite quad size is rejected");
        check(BlurSampling.projectQuad(null, identity(), modelview, 0, 0, 2, 0, 200, 100) == null,
                "empty quad is rejected");
    }

    private static FloatBuffer identity() {
        FloatBuffer buffer = FloatBuffer.allocate(16);
        buffer.put(0, 1).put(5, 1).put(10, 1).put(15, 1);
        return buffer;
    }

    private static void close(float actual, float expected, String message) {
        check(Math.abs(actual - expected) < 0.003F, message + ": " + actual + " != " + expected);
    }

    private static void check(boolean condition, String message) {
        ++assertions;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
