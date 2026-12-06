package com.mentalfrostbyte.jello.util.client.render.ui;

import com.mentalfrostbyte.jello.gui.base.animations.FrameClock;
import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.newdawn.slick.opengl.TextureImpl;

/**
 * Render-thread UI state. Legacy components keep drawing in parent coordinates;
 * their component scope supplies the same affine transform used by hit testing.
 * Scopes always restore matrices, inherited opacity and clipping, including on exceptions.
 */
public final class UiDrawContext implements AutoCloseable {
    private static UiDrawContext active;
    private final UiDrawContext previous;
    private final UiClipStack clips;
    private final int framebufferHeight;
    private final double pixelsPerUnit;
    private final int initialMatrixMode;
    private final int initialProgram;
    private final int rootClipDepth;
    private UiTransform transform = UiTransform.IDENTITY;
    private float opacity = 1.0F;
    private int clipFloor;
    private Object component;
    private UiTransform componentTransform = UiTransform.IDENTITY;
    private UiTransform componentBaseTransform = UiTransform.IDENTITY;
    private double[] singularComponentBaseMatrix;
    private boolean closed;

    private UiDrawContext(int pixelWidth, int pixelHeight, double pixelsPerUnit) {
        this.previous = active;
        this.clips = new UiClipStack(pixelWidth, pixelHeight);
        this.framebufferHeight = pixelHeight;
        this.pixelsPerUnit = Double.isFinite(pixelsPerUnit) && pixelsPerUnit > 0 ? pixelsPerUnit : 1.0;
        this.initialMatrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        this.initialProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        // This context draws legacy immediate-mode components. Never inherit a world/UI shader;
        // individual shader-backed primitives explicitly bind their own program and restore zero.
        GL20.glUseProgram(0);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        if (GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)) {
            int[] box = new int[4];
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, box);
            clips.push(new UiRect(box[0], pixelHeight - box[1] - box[3], box[2], box[3]));
        }
        this.rootClipDepth = clips.depth();
        this.clipFloor = rootClipDepth;
        active = this;
    }
    public static UiDrawContext begin(int pixelWidth, int pixelHeight, double pixelsPerUnit) {
        return new UiDrawContext(pixelWidth, pixelHeight, pixelsPerUnit);
    }
    public static UiDrawContext current() { return active; }
    /** Apply inherited opacity at a drawing boundary, never in reusable color converters. */
    public static int applyOpacity(int color) {
        return active == null ? color : UiColors.multiplyAlpha(color, active.opacity);
    }
    public static float applyOpacity(float alpha) {
        return active == null ? alpha : UiColors.opacity(alpha) * active.opacity;
    }
    public UiTransform transform() { return transform; }
    public float opacity() { return opacity; }
    public double pixelsPerUnit() { return pixelsPerUnit; }
    public long frameTimeNanos() { return FrameClock.frameTimeNanos(); }
    public float deltaSeconds() { return (float) FrameClock.deltaSeconds(); }
    public boolean isRendering(Object node) { return component == node; }
    public boolean isClippedOut() { return clips.depth() > 0 && clips.current().isEmpty(); }

    public Scope push() { return new Scope(); }
    public Scope component(Object node, float opacity) {
        Scope scope = push();
        this.component = node;
        this.componentTransform = UiTransform.IDENTITY;
        this.componentBaseTransform = transform;
        this.singularComponentBaseMatrix = null;
        this.opacity *= UiColors.opacity(opacity);
        return scope;
    }
    /** Replace, rather than compound, a legacy component's in-draw animation transform. */
    public void setComponentTransform(UiTransform value) {
        if (componentTransform.equals(value)) return;
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        if (singularComponentBaseMatrix != null) {
            GL11.glLoadMatrixd(singularComponentBaseMatrix);
        } else {
            apply(inverse(componentTransform));
        }
        transform = componentBaseTransform;
        // A zero-sized animation cannot be inverted later. Save only that uncommon
        // case, so ordinary components do not need a GL matrix readback.
        singularComponentBaseMatrix = null;
        if (inverse(value) == null) {
            singularComponentBaseMatrix = new double[16];
            GL11.glGetDoublev(GL11.GL_MODELVIEW_MATRIX, singularComponentBaseMatrix);
        }
        apply(value);
        componentTransform = value;
    }
    private static UiTransform inverse(UiTransform value) {
        double determinant = value.m00() * value.m11() - value.m01() * value.m10();
        if (!Double.isFinite(determinant) || Math.abs(determinant) < 1.0e-12) return null;
        return new UiTransform(value.m11() / determinant, -value.m10() / determinant,
                -value.m01() / determinant, value.m00() / determinant,
                (value.m01() * value.ty() - value.m11() * value.tx()) / determinant,
                (value.m10() * value.tx() - value.m00() * value.ty()) / determinant);
    }
    public void translate(double x, double y) {
        transform = transform.translate(x, y);
        GL11.glTranslated(x, y, 0.0);
    }
    public void scale(double x, double y) {
        transform = transform.scale(x, y);
        GL11.glScaled(x, y, 1.0);
    }
    public void rotate(double radians) {
        transform = transform.rotate(radians);
        GL11.glRotated(Math.toDegrees(radians), 0, 0, 1);
    }
    public void apply(UiTransform value) {
        if (value == UiTransform.IDENTITY) return;
        transform = transform.multiply(value);
        GL11.glMultMatrixd(new double[]{value.m00(), value.m10(), 0, 0,
                value.m01(), value.m11(), 0, 0, 0, 0, 1, 0, value.tx(), value.ty(), 0, 1});
    }
    public void multiplyOpacity(float value) { opacity *= UiColors.opacity(value); }
    public void pushClip(UiRect logicalBounds) {
        UiRect screenBounds = transform.bounds(logicalBounds);
        pushPixelClip(new UiRect(screenBounds.x() * pixelsPerUnit, screenBounds.y() * pixelsPerUnit,
                screenBounds.width() * pixelsPerUnit, screenBounds.height() * pixelsPerUnit));
    }
    public void pushPixelClip(UiRect pixelBounds) {
        clips.push(pixelBounds);
        applyClip();
    }
    public void popClip() {
        if (clips.depth() > clipFloor) clips.pop();
        applyClip();
    }
    public void clearClips() {
        clips.restore(clipFloor);
        applyClip();
    }
    private void applyClip() {
        if (clips.depth() == 0) {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
        } else {
            UiClipStack.PixelRect clip = clips.current();
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(clip.x(), framebufferHeight - clip.y() - clip.height(), clip.width(), clip.height());
        }
    }
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            GL20.glUseProgram(initialProgram);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
            GL11.glMatrixMode(initialMatrixMode);
            // Raw GL, Slick and Minecraft all participate in the old screens.
            // Restore the driver state, then reconcile both software caches once per pass.
            GlStateManager.resyncUiState();
            TextureImpl.unbind();
        } finally {
            active = previous;
        }
    }
    public final class Scope implements AutoCloseable {
        private final UiTransform savedTransform = transform;
        private final float savedOpacity = opacity;
        private final int savedClipDepth = clips.depth();
        private final int savedClipFloor = clipFloor;
        private final Object savedComponent = component;
        private final UiTransform savedComponentTransform = componentTransform;
        private final UiTransform savedComponentBaseTransform = componentBaseTransform;
        private final double[] savedSingularComponentBaseMatrix = singularComponentBaseMatrix;
        private boolean scopeClosed;
        private Scope() {
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPushMatrix();
            clipFloor = savedClipDepth;
        }
        @Override
        public void close() {
            if (scopeClosed) return;
            scopeClosed = true;
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            transform = savedTransform;
            opacity = savedOpacity;
            component = savedComponent;
            componentTransform = savedComponentTransform;
            componentBaseTransform = savedComponentBaseTransform;
            singularComponentBaseMatrix = savedSingularComponentBaseMatrix;
            clips.restore(savedClipDepth);
            clipFloor = savedClipFloor;
            applyClip();
        }
    }
}
