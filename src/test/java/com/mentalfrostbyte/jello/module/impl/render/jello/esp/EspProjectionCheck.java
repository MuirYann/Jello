package com.mentalfrostbyte.jello.module.impl.render.jello.esp;

import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.EspProjection;

/** CPU-only near-plane, box extents, viewport and DPI regressions. */
public final class EspProjectionCheck {
    private static int checks;

    public static void main(String[] args) {
        float[] identity = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};
        int[] viewport = {0,0,200,100};
        for (float scale : new float[]{1,1.5F,1.75F,2}) {
            EspProjection frame = new EspProjection(identity, identity, viewport, 100, scale);
            bounds(frame.projectBox(-.5,-.5,-.5,.5,.5,.5), 50 / scale,25 / scale,150 / scale,75 / scale);
            check(frame.projectBox(2,0,-.5,3,.5,.5) == null, "offscreen box is rejected");
            check(frame.projectBox(-.5,-.5,2,.5,.5,3) == null, "box beyond far plane is rejected");
            check(frame.projectBox(Double.NaN,0,0,1,1,1) == null, "non-finite coordinates are rejected");
        }
        EspProjection subViewport = new EspProjection(identity, identity, new int[]{10,20,200,100}, 200, 1);
        bounds(subViewport.projectBox(-.5,-.5,-.5,.5,.5,.5), 60,105,160,155);
        float[] perspective = {1,0,0,0, 0,1,0,0, 0,0,-101F/99,-1, 0,0,-200F/99,0};
        EspProjection frame = new EspProjection(identity, perspective, viewport, 100, 1);
        bounds(frame.projectBox(-1,-1,-5,1,1,-3), 100-100.0/3,50-50.0/3,100+100.0/3,50+50.0/3);
        bounds(frame.projectBox(-.1,-.1,-2,.1,.1,0), 90,45,110,55);
        check(frame.projectBox(-1,-1,1,1,1,3) == null, "behind-camera box never mirrors into screen");
        check(frame.projectBox(-1,-1,-300,1,1,-101) == null, "perspective far clipping");
        check(frame.projectBox(-.1,-.1,-.9,.1,.1,0) == null, "box entirely before near plane is rejected");
        bounds(frame.projectBox(-10,-10,-2,10,10,2), 0,0,200,100);
        perspective[0] = 100;
        viewport[2] = 3;
        bounds(frame.projectBox(-1,-1,-5,1,1,-3), 100-100.0/3,50-50.0/3,100+100.0/3,50+50.0/3);
        System.out.println("EspProjectionCheck: " + checks + " assertions passed");
    }

    private static void bounds(EspProjection.Bounds bounds, double left, double top, double right, double bottom) {
        check(bounds != null, "box has visible projected bounds");
        check(Math.abs(bounds.left()-left) < 0.0001, "left extent");
        check(Math.abs(bounds.top()-top) < 0.0001, "top extent");
        check(Math.abs(bounds.right()-right) < 0.0001, "right extent");
        check(Math.abs(bounds.bottom()-bottom) < 0.0001, "bottom extent");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
