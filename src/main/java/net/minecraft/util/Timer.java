package net.minecraft.util;

import net.minecraft.util.math.MathHelper;

public class Timer
{
    public float renderPartialTicks;
    public float elapsedPartialTicks;
    private long lastSyncSysClock;
    private final float tickLength;
    public float timerSpeed = 1.0F;

    public Timer(float ticks, long lastSyncSysClock)
    {
        this.tickLength = 1000.0F / ticks;
        this.lastSyncSysClock = lastSyncSysClock == 0L ? Util.milliTime() : lastSyncSysClock;
    }

    public void reset()
    {
        this.lastSyncSysClock = Util.milliTime();
        this.elapsedPartialTicks = 0.0F;
        this.renderPartialTicks = 0.0F;
    }

    public int getPartialTicks(long gameTime)
    {
        long elapsedMillis = gameTime - this.lastSyncSysClock;
        this.lastSyncSysClock = gameTime;
        elapsedMillis = MathHelper.clamp(elapsedMillis, 0L, 1000L);
        this.elapsedPartialTicks = (float)elapsedMillis / this.tickLength * this.timerSpeed;
        this.renderPartialTicks += this.elapsedPartialTicks;
        int i = (int)this.renderPartialTicks;
        this.renderPartialTicks -= (float)i;
        return i;
    }
}
