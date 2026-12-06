package com.mentalfrostbyte.jello.util.client.render.ui;

import java.util.ArrayList;
import java.util.List;

/** CPU-owned clip stack; no driver queries or native buffer allocation per clip. */
public final class UiClipStack {
    public record PixelRect(int x, int y, int width, int height) {
        public boolean isEmpty() { return width <= 0 || height <= 0; }
    }
    private final int width;
    private final int height;
    private final List<UiRect> clips = new ArrayList<>();

    public UiClipStack(int width, int height) {
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
    }
    public int depth() { return clips.size(); }
    public void push(UiRect pixelBounds) {
        UiRect clipped = pixelBounds.isEmpty() ? new UiRect(0, 0, 0, 0) : pixelBounds;
        clipped = clipped.intersect(new UiRect(0, 0, width, height));
        if (!clips.isEmpty()) clipped = clipped.intersect(clips.get(clips.size() - 1));
        clips.add(clipped);
    }
    public void pop() {
        if (!clips.isEmpty()) clips.remove(clips.size() - 1);
    }
    public void restore(int depth) {
        while (clips.size() > Math.max(0, depth)) pop();
    }
    public PixelRect current() {
        UiRect bounds = clips.isEmpty() ? new UiRect(0, 0, width, height) : clips.get(clips.size() - 1);
        if (bounds.isEmpty()) return new PixelRect(0, 0, 0, 0);
        int left = (int) Math.max(0, Math.floor(bounds.x()));
        int top = (int) Math.max(0, Math.floor(bounds.y()));
        int right = (int) Math.min(width, Math.ceil(bounds.right()));
        int bottom = (int) Math.min(height, Math.ceil(bounds.bottom()));
        return new PixelRect(left, top, Math.max(0, right - left), Math.max(0, bottom - top));
    }
}
