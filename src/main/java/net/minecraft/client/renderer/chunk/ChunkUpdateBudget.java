package net.minecraft.client.renderer.chunk;

/** Deadline comparisons for the monotonic render clock, including nanoTime wraparound. */
public final class ChunkUpdateBudget
{
    private ChunkUpdateBudget()
    {
    }

    public static boolean hasTime(long deadline, long now)
    {
        return deadline - now > 0L;
    }

    /** Always allow one unit of progress, even when terrain setup already used the frame budget. */
    public static boolean canStart(long deadline, long now, boolean madeProgress)
    {
        return !madeProgress || hasTime(deadline, now);
    }
}
