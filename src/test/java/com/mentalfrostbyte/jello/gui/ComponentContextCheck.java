package com.mentalfrostbyte.jello.gui;

import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.elements.impl.Alert;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.ToGoScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.MapPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.ToGoPanel;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ui.UiRect;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Standalone component transform regression; no Minecraft instance or GL window is created. */
public final class ComponentContextCheck {
    private static final float[] PROGRESS = {0.0F, 0.05F, 0.25F, 0.5F, 0.75F, 1.0F};
    private static final Unsafe UNSAFE = unsafe();
    private static int assertions;

    private ComponentContextCheck() { }

    public static void main(String[] args) throws Exception {
        checkAlertAnimation();
        checkToGoSlide();
        checkToGoOpeningZoom();
        checkMapChildCoordinates();
        System.out.println("PASSED: " + assertions + " component context assertions");
    }

    private static void checkAlertAnimation() throws Exception {
        Alert alert = allocate(Alert.class, 0, 0, 900, 640);
        for (Animation.Direction direction : Animation.Direction.values()) {
            Animation animation = new Animation(285, 100, direction);
            setField(alert, "field21282", animation);
            for (float progress : PROGRESS) {
                animation.updateStartTime(progress);
                // HEAD scales only super.draw(), after painting the full-screen backdrop.
                double scale = direction == Animation.Direction.FORWARDS
                        ? Math.pow(2.0, -10.0F * progress)
                        * Math.sin((progress - 0.25F) * Math.PI * 2) + 1.0
                        : 0.5 + (-progress * (progress - 2.0)) * 0.5;
                UiTransform expected = centeredScale(900, 640, (float) scale);
                equal(expected, content(alert), "Alert HEAD curve " + direction + " at " + progress);
                equal(UiTransform.IDENTITY, alert.getScreenTransform(), "Alert backdrop remains unscaled");
                near(1, alert.method13273(), "Alert content query does not store component x scale");
                near(1, alert.method13275(), "Alert content query does not store component y scale");
                if (scale > 0.01) {
                    Node child = new Node(alert, 330, 230, 240, 80);
                    equal(expected.translate(330, 230), child.getScreenTransform(), "Alert child inherits zoom");
                    checkHitAndBounds(child, "Alert " + direction + " at " + progress);
                }
            }
        }
    }

    private static void checkToGoSlide() throws Exception {
        Node parent = new Node(null, 20, 30, 1000, 700);
        parent.method13279(1.25F, 0.75F);
        ToGoPanel panel = allocate(ToGoPanel.class, 650, 80, 300, 540);
        panel.parent = parent;
        panel.field20901 = 3;
        panel.field20902 = -4;
        Animation animation = new Animation(260, 260, Animation.Direction.FORWARDS);
        setField(panel, "field36382", animation);
        for (float progress : PROGRESS) {
            animation.updateStartTime(progress);
            double slide = (1.0F - progress) * 42.0F;
            UiTransform expected = parent.getChildrenScreenTransform().translate(653 + slide, 76);
            equal(expected, panel.getScreenTransform(), "ToGo slide is part of component transform");
            Node child = new Node(panel, 18, 186, 84, 32);
            equal(expected.translate(18, 186), child.getScreenTransform(), "ToGo field inherits slide once");
            checkHitAndBounds(panel, "ToGo panel at " + progress);
            checkHitAndBounds(child, "ToGo field at " + progress);
        }
    }

    private static void checkToGoOpeningZoom() throws Exception {
        OpeningScreen screen = allocate(OpeningScreen.class, 0, 0, 1200, 800);
        for (float progress : PROGRESS) {
            screen.progress = progress;
            // Independent polynomial form of HEAD's easeOutBack, with its original overshoot.
            double remaining = progress - 1.0;
            double eased = 1.0 + (1.70158F + 1.0F) * remaining * remaining * remaining
                    + 1.70158F * remaining * remaining;
            UiTransform expected = centeredScale(1200, 800, (float) (0.8F + eased * 0.2F));
            UiTransform opening = screen.contentTransform();
            equal(expected, opening, "ToGo HEAD content zoom at " + progress);
            near(600, opening.x(600, 400), "ToGo opening zoom preserves center x");
            near(400, opening.y(600, 400), "ToGo opening zoom preserves center y");
            equal(UiTransform.IDENTITY, screen.getScreenTransform(), "ToGo backdrop is not pre-scaled");
            near(1, screen.method13273(), "ToGo opening query does not store component x scale");
            near(1, screen.method13275(), "ToGo opening query does not store component y scale");
            Node child = new Node(screen, 40, 60, 700, 540);
            equal(expected.translate(40, 60), child.getScreenTransform(), "ToGo child inherits opening zoom once");
            checkHitAndBounds(child, "ToGo content at " + progress);
        }
    }

    private static void checkMapChildCoordinates() throws Exception {
        Node parent = new Node(null, 10, 20, 1200, 800);
        parent.method13279(0.8F, 0.8F);
        MapPanel panel = allocate(MapPanel.class, 80, 90, 800, 600);
        panel.parent = parent;
        Node waypoints = new Node(panel, 0, 65, 260, 535);
        Node map = new Node(panel, 260, 0, 540, 600);
        equal(panel.getScreenTransform().translate(0, 65), waypoints.getScreenTransform(), "Map waypoint list inherits panel translation");
        equal(panel.getScreenTransform().translate(260, 0), map.getScreenTransform(), "Map frame inherits panel translation");
        checkHitAndBounds(waypoints, "Map waypoint list");
        checkHitAndBounds(map, "Map frame");
    }

    private static void checkHitAndBounds(CustomGuiScreen node, String label) {
        UiTransform transform = node.getScreenTransform();
        double localX = node.widthA * 0.5, localY = node.heightA * 0.5;
        double x = transform.x(localX, localY), y = transform.y(localX, localY);
        UiTransform.Point local = node.screenToLocal(x, y);
        near(localX, local.x(), label + " inverse x");
        near(localY, local.y(), label + " inverse y");
        check(node.method13114((int) Math.round(x), (int) Math.round(y)), label + " rendered center hits");
        check(!node.method13114((int) Math.floor(transform.x(-5, localY)), (int) Math.round(y)), label + " rendered exterior misses");
        UiRect bounds = transform.bounds(new UiRect(0, 0, node.widthA, node.heightA));
        near(transform.x(0, 0), bounds.x(), label + " clip left follows transform");
        near(transform.y(0, 0), bounds.y(), label + " clip top follows transform");
        near(node.widthA * transform.m00(), bounds.width(), label + " clip width follows transform");
        near(node.heightA * transform.m11(), bounds.height(), label + " clip height follows transform");
    }

    private static UiTransform centeredScale(int width, int height, float scale) {
        return new UiTransform(scale, 0, 0, scale, width * 0.5 * (1 - scale), height * 0.5 * (1 - scale));
    }

    private static UiTransform content(CustomGuiScreen node) throws Exception {
        Method method = node.getClass().getDeclaredMethod("getContentTransform");
        method.setAccessible(true);
        return (UiTransform) method.invoke(node);
    }

    private static <T extends CustomGuiScreen> T allocate(Class<T> type, int x, int y, int width, int height) throws Exception {
        // Constructors create fonts, account managers and map textures, which are unrelated to these hooks.
        T node = type.cast(UNSAFE.allocateInstance(type));
        node.xA = x;
        node.yA = y;
        node.widthA = width;
        node.heightA = height;
        node.field20899 = 1;
        node.field20900 = 1;
        return node;
    }

    private static void setField(Object instance, String name, Object value) throws Exception {
        Field field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    private static Unsafe unsafe() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (Unsafe) field.get(null);
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    private static void equal(UiTransform expected, UiTransform actual, String message) {
        near(expected.m00(), actual.m00(), message + " m00");
        near(expected.m10(), actual.m10(), message + " m10");
        near(expected.m01(), actual.m01(), message + " m01");
        near(expected.m11(), actual.m11(), message + " m11");
        near(expected.tx(), actual.tx(), message + " tx");
        near(expected.ty(), actual.ty(), message + " ty");
    }

    private static void near(double expected, double actual, String message) {
        check(Double.isFinite(actual) && Math.abs(expected - actual) < 0.0002, message + ": " + actual + " != " + expected);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static final class Node extends CustomGuiScreen {
        Node(CustomGuiScreen parent, int x, int y, int width, int height) {
            super(parent, "fixture", x, y, width, height, ColorHelper.field27961, null, null);
        }
    }

    private static final class OpeningScreen extends ToGoScreen {
        private float progress;

        @Override
        protected float openingProgress() {
            return this.progress;
        }

        UiTransform contentTransform() {
            return super.getContentTransform();
        }
    }
}
