package com.mentalfrostbyte.jello.util.client.recording;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Pure editor model. Bounds, cuts, and playhead use SOURCE time; playback/export use output time.
 * Ranges are half open [start, end). Export takes a copy so subsequent edits cannot change a job.
 */
public final class ClipTimeline {
    public static final double MIN_SPEED = 0.1;
    public static final double MAX_SPEED = 8.0;
    private final long durationMillis;
    private long inMillis;
    private long outMillis;
    private long playheadMillis;
    private double speed = 1.0;
    private final List<Range> removed = new ArrayList<>();

    public ClipTimeline(long durationMillis) {
        if (durationMillis < 0) throw new IllegalArgumentException("Negative recording duration");
        this.durationMillis = durationMillis;
        this.outMillis = durationMillis;
    }

    public synchronized long durationMillis() { return durationMillis; }
    public synchronized long inMillis() { return inMillis; }
    public synchronized long outMillis() { return outMillis; }
    public synchronized long playheadMillis() { return playheadMillis; }
    public synchronized double speed() { return speed; }
    public synchronized List<Range> removedRanges() { return List.copyOf(removed); }

    public synchronized void setBounds(long in, long out) {
        if (in < 0 || out > durationMillis || in > out || (in == out && durationMillis != 0)) {
            throw new IllegalArgumentException("Clip bounds must describe a nonempty part of the recording");
        }
        inMillis = in;
        outMillis = out;
        playheadMillis = clamp(playheadMillis, in, out);
    }
    public synchronized void setInMillis(long value) {
        inMillis = clamp(value, 0, Math.max(0, outMillis - 1));
        playheadMillis = clamp(playheadMillis, inMillis, outMillis);
    }
    public synchronized void setOutMillis(long value) {
        outMillis = clamp(value, Math.min(durationMillis, inMillis + 1), durationMillis);
        playheadMillis = clamp(playheadMillis, inMillis, outMillis);
    }
    public synchronized void setPlayheadMillis(long value) {
        playheadMillis = clamp(value, inMillis, outMillis);
    }
    public synchronized void setSpeed(double value) {
        if (!Double.isFinite(value) || value < MIN_SPEED || value > MAX_SPEED) {
            throw new IllegalArgumentException("Speed must be between 0.1x and 8x");
        }
        speed = value;
    }
    public synchronized void addRemovedRange(long start, long end) {
        if (start < 0 || end > durationMillis || start >= end) {
            throw new IllegalArgumentException("A cut must be a nonempty source range");
        }
        removed.add(new Range(start, end));
        removed.sort(Comparator.comparingLong(Range::startMillis));
        List<Range> merged = new ArrayList<>();
        for (Range range : removed) {
            if (!merged.isEmpty() && range.startMillis <= merged.get(merged.size() - 1).endMillis) {
                Range previous = merged.remove(merged.size() - 1);
                merged.add(new Range(previous.startMillis, Math.max(previous.endMillis, range.endMillis)));
            } else {
                merged.add(range);
            }
        }
        removed.clear();
        removed.addAll(merged);
    }
    public synchronized void removeRemovedRange(int index) { removed.remove(index); }
    public synchronized void clearRemovedRanges() { removed.clear(); }
    public synchronized void reset() {
        inMillis = 0;
        outMillis = durationMillis;
        playheadMillis = 0;
        speed = 1.0;
        removed.clear();
    }
    public synchronized ClipTimeline copy() {
        ClipTimeline copy = new ClipTimeline(durationMillis);
        copy.inMillis = inMillis;
        copy.outMillis = outMillis;
        copy.playheadMillis = playheadMillis;
        copy.speed = speed;
        copy.removed.addAll(removed);
        return copy;
    }
    public synchronized boolean isRemoved(long sourceTime) {
        for (Range range : removed) {
            if (sourceTime >= range.startMillis && sourceTime < range.endMillis) return true;
        }
        return false;
    }
    public synchronized List<Range> retainedRanges() {
        List<Range> result = new ArrayList<>();
        long cursor = inMillis;
        for (Range cut : removed) {
            if (cut.endMillis <= cursor) continue;
            if (cut.startMillis >= outMillis) break;
            if (cut.startMillis > cursor) result.add(new Range(cursor, Math.min(cut.startMillis, outMillis)));
            cursor = Math.max(cursor, Math.min(cut.endMillis, outMillis));
        }
        if (cursor < outMillis) result.add(new Range(cursor, outMillis));
        return Collections.unmodifiableList(result);
    }
    public synchronized long retainedDurationMillis() {
        long result = 0;
        for (Range range : retainedRanges()) result += range.endMillis - range.startMillis;
        return result;
    }
    public synchronized double exactOutputDurationMillis() { return retainedDurationMillis() / speed; }
    public synchronized long outputDurationMillis() { return (long) Math.ceil(exactOutputDurationMillis()); }

    /** Maps elapsed edited playback time into source time, jumping over cuts. */
    public synchronized long sourceTimeAt(long outputTimeMillis) { return sourceTimeAt((double) outputTimeMillis); }
    public synchronized long sourceTimeAt(double outputTimeMillis) {
        if (!Double.isFinite(outputTimeMillis)) throw new IllegalArgumentException("Invalid output time");
        List<Range> ranges = retainedRanges();
        if (ranges.isEmpty()) return inMillis;
        double remaining = Math.max(0.0, outputTimeMillis) * speed;
        for (Range range : ranges) {
            long length = range.endMillis - range.startMillis;
            if (remaining < length) return range.startMillis + (long) remaining;
            remaining -= length;
        }
        return ranges.get(ranges.size() - 1).endMillis;
    }

    /** Source positions inside a cut map to the adjoining output boundary. */
    public synchronized long outputTimeAt(long sourceTimeMillis) {
        long source = clamp(sourceTimeMillis, inMillis, outMillis);
        long retained = 0;
        for (Range range : retainedRanges()) {
            if (source <= range.startMillis) break;
            retained += Math.min(source, range.endMillis) - range.startMillis;
            if (source < range.endMillis) break;
        }
        return (long) Math.floor(retained / speed);
    }
    public long getDurationMillis() { return durationMillis(); }
    public long getInMillis() { return inMillis(); }
    public long getOutMillis() { return outMillis(); }
    public long getPlayheadMillis() { return playheadMillis(); }
    public double getSpeed() { return speed(); }
    public List<Range> getRemovedRanges() { return removedRanges(); }
    public long getOutputDurationMillis() { return outputDurationMillis(); }

    private static long clamp(long value, long low, long high) { return Math.max(low, Math.min(value, high)); }

    public static final class Range {
        public final long startMillis;
        public final long endMillis;
        public Range(long startMillis, long endMillis) {
            if (startMillis < 0 || endMillis <= startMillis) throw new IllegalArgumentException("Invalid range");
            this.startMillis = startMillis;
            this.endMillis = endMillis;
        }
        public long startMillis() { return startMillis; }
        public long endMillis() { return endMillis; }
        public long getStartMillis() { return startMillis; }
        public long getEndMillis() { return endMillis; }
        @Override public boolean equals(Object other) {
            return other instanceof Range && startMillis == ((Range) other).startMillis
                    && endMillis == ((Range) other).endMillis;
        }
        @Override public int hashCode() { return Long.hashCode(startMillis) * 31 + Long.hashCode(endMillis); }
    }
}
