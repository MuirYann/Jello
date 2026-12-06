package com.mentalfrostbyte.jello.util.game.render;

import java.util.Objects;
import java.util.function.Consumer;

/** Render-thread ownership of a GUI effect; a stale screen may never release a newer one. */
public final class GuiBlurOwnership<T> {
    private Object owner;
    private T resource;

    public void claim(Object owner, T resource) {
        if (this.resource != null) throw new IllegalStateException("Release the previous GUI blur first");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.resource = Objects.requireNonNull(resource, "resource");
    }

    public boolean isOwnedBy(Object owner) {
        return this.resource != null && this.owner == owner;
    }

    public T activeResource(Object owner, T active) {
        return this.isOwnedBy(owner) && this.resource == active ? this.resource : null;
    }

    public Object owner() {
        return this.owner;
    }

    /** Keep the reference on failure so a later render-thread removal can retry. */
    public boolean release(Object owner, T active, Consumer<T> release) {
        if (!this.isOwnedBy(owner)) return false;
        if (this.resource == active) release.accept(this.resource);
        // If another effect replaced ours, its owner already disposed the old GL group.
        this.resource = null;
        this.owner = null;
        return true;
    }
}
