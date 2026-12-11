package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client;

import com.mentalfrostbyte.jello.gui.base.animations.FrameClock;
import java.util.concurrent.atomic.AtomicLong;

/** Deterministic duration, direction and rapid-reversal checks for Client paint transitions. */
public final class ClientUiMotionCheck {
    private static int assertions;
    public static void main(String[] args) {
        try {
            for (int fps : new int[]{30, 60, 144, 240}) checkRate(fps);
            AtomicLong clock = new AtomicLong();FrameClock.setTimeSource(clock::get);FrameClock.beginFrame();
            ClientUiMotion motion = new ClientUiMotion();
            near(0,motion.value("switch",false),"unchecked starts at left endpoint");
            near(1,motion.value("saved-on",true),"saved checked state starts at right endpoint");
            motion.value("switch",true);advance(clock,75);
            float midpoint=motion.value("switch",true);near(.5F,midpoint,"half-duration switch is between endpoints");
            near(midpoint,motion.value("switch",false),"rapid reversal preserves the visible position");
            near(midpoint,motion.value("switch",false),"repeated draw in the same frame does not advance");
            advance(clock,75);near(0,motion.value("switch",false),"reversed switch reaches unchecked endpoint");
            require(ClientUiMotion.color(0x00112233,0xFFEEDDCC,0)==0x00112233,"color keeps the exact off endpoint");
            require(ClientUiMotion.color(0x00112233,0xFFEEDDCC,1)==0xFFEEDDCC,"color keeps the exact on endpoint");
            require(ClientUiMotion.color(0x00000000,0xFFFFFFFF,.5F)==0x80808080,"alpha and RGB interpolate together");
            System.out.println("PASSED: "+assertions+" Client motion assertions");
        } finally {FrameClock.resetTimeSource();}
    }
    private static void checkRate(int fps) {
        AtomicLong clock=new AtomicLong();FrameClock.setTimeSource(clock::get);FrameClock.beginFrame();
        ClientUiMotion motion=new ClientUiMotion();motion.value("hover",false);motion.value("hover",true);
        for(int i=1;i<=fps;i++){clock.set(Math.round(i*1_000_000_000.0/fps));FrameClock.beginFrame();}
        near(1,motion.value("hover",true),"hover completes at "+fps+" FPS");
        motion.value("hover",false);advance(clock,150);
        near(0,motion.value("hover",false),"hover leaves at "+fps+" FPS");
    }
    private static void advance(AtomicLong clock,int millis){for(int left=millis;left>0;){int step=Math.min(25,left);clock.addAndGet(step*1_000_000L);FrameClock.beginFrame();left-=step;}}
    private static void near(float expected,float actual,String message){require(Math.abs(expected-actual)<.0001F,message+" expected="+expected+" actual="+actual);}
    private static void require(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
}
