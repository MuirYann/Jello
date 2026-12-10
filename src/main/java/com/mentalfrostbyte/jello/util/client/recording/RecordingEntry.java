package com.mentalfrostbyte.jello.util.client.recording;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable description of a local, silent recording. Times are milliseconds. */
public final class RecordingEntry {
    public final String id;
    public final String name;
    public final String server;
    /** Unix epoch milliseconds, suitable for Instant.ofEpochMilli. */
    public final long createdAt;
    public final long durationMillis;
    public final int width;
    public final int height;
    public final int fps;
    public final int frameCount;
    /** Source timestamps of confirmed player deaths following a local attack. */
    public final List<Long> kills;
    public final boolean hasHud;
    private final Map<Long, String> killNames;

    public RecordingEntry(String id, String name, String server, long createdAt, long durationMillis,
                          int width, int height, int fps, int frameCount, List<Long> kills,
                          boolean hasHud) {
        this(id, name, server, createdAt, durationMillis, width, height, fps, frameCount, kills,
                Collections.emptyMap(), hasHud);
    }

    public RecordingEntry(String id, String name, String server, long createdAt, long durationMillis,
                          int width, int height, int fps, int frameCount, List<Long> kills,
                          Map<Long, String> killNames, boolean hasHud) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.server = Objects.requireNonNull(server, "server");
        this.createdAt = createdAt;
        this.durationMillis = Math.max(0, durationMillis);
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.frameCount = frameCount;
        this.kills = Collections.unmodifiableList(new ArrayList<>(kills));
        this.killNames = Collections.unmodifiableMap(new LinkedHashMap<>(killNames));
        this.hasHud = hasHud;
    }

    public String id() { return id; }
    public String name() { return name; }
    public String server() { return server; }
    public long createdAt() { return createdAt; }
    public long durationMillis() { return durationMillis; }
    public int width() { return width; }
    public int height() { return height; }
    public int fps() { return fps; }
    public int frameCount() { return frameCount; }
    public List<Long> kills() { return kills; }
    public Map<Long, String> killNames() { return killNames; }
    public boolean hasHud() { return hasHud; }
    public boolean hasAudio() { return false; }
    public String getId() { return id; }
    public String getName() { return name; }
    public String getServer() { return server; }
    public long getCreatedAt() { return createdAt; }
    public long getDurationMillis() { return durationMillis; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getFps() { return fps; }
    public int getFrameCount() { return frameCount; }
    public List<Long> getKills() { return kills; }
    public Map<Long, String> getKillNames() { return killNames; }
    public boolean isHasHud() { return hasHud; }

    RecordingEntry withName(String value) {
        return new RecordingEntry(id, value, server, createdAt, durationMillis, width, height, fps,
                frameCount, kills, killNames, hasHud);
    }

    @Override public boolean equals(Object other) {
        return other instanceof RecordingEntry && id.equals(((RecordingEntry) other).id);
    }
    @Override public int hashCode() { return id.hashCode(); }
    @Override public String toString() { return name + " (" + id + ")"; }
}
