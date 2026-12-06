package com.mentalfrostbyte.jello.util.game.world;

import com.viaversion.viaversion.api.connection.StorableObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.minecraft.util.math.ChunkPos;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Per-Via-connection queue for extended chunk and light data intercepted before Via. */
public final class ExtendedChunkDataStore implements StorableObject {
    private static final int MAX_STORED = 2048;
    private static final ExtendedChunkDataStore DETACHED = new ExtendedChunkDataStore();

    private final ConcurrentHashMap<Long, ExtendedChunkData> chunks = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Long> order = new ConcurrentLinkedQueue<>();

    private ExtendedChunkDataStore() { }

    public static ExtendedChunkDataStore forConnection(UserConnection user) {
        if (user == null) return DETACHED;
        synchronized (user) {
            ExtendedChunkDataStore store = user.get(ExtendedChunkDataStore.class);
            if (store == null) {
                store = new ExtendedChunkDataStore();
                user.put(store);
            }
            return store;
        }
    }

    public static void put(UserConnection user, ExtendedChunkData data) { forConnection(user).putInternal(data); }
    public static ExtendedChunkData take(UserConnection user, int x, int z) { return forConnection(user).takeInternal(x, z); }
    public static ExtendedChunkData peek(UserConnection user, int x, int z) { return forConnection(user).peekInternal(x, z); }
    public static void unload(UserConnection user, int x, int z) { forConnection(user).unloadInternal(x, z); }
    public static void clear(UserConnection user) { forConnection(user).clearInternal(); }

    /** Compatibility helpers for synchronous client hooks which predate per-connection stores. */
    public static void put(ExtendedChunkData data) { DETACHED.putInternal(data); }
    public static ExtendedChunkData take(int x, int z) { return DETACHED.takeInternal(x, z); }
    public static ExtendedChunkData peek(int x, int z) { return DETACHED.peekInternal(x, z); }
    public static void clearAll() { DETACHED.clearInternal(); }

    private void putInternal(ExtendedChunkData data) {
        long key = ChunkPos.asLong(data.getChunkX(), data.getChunkZ());
        chunks.merge(key, data, (previous, incoming) -> {
            previous.mergeFrom(incoming);
            return previous;
        });
        order.add(key);
        trim();
    }

    private ExtendedChunkData takeInternal(int x, int z) {
        return chunks.remove(ChunkPos.asLong(x, z));
    }

    private ExtendedChunkData peekInternal(int x, int z) {
        return chunks.get(ChunkPos.asLong(x, z));
    }

    private void unloadInternal(int x, int z) {
        chunks.remove(ChunkPos.asLong(x, z));
    }

    private void clearInternal() {
        chunks.clear();
        order.clear();
    }

    private void trim() {
        while (chunks.size() > MAX_STORED) {
            Long key = order.poll();
            if (key == null) return;
            chunks.remove(key);
        }
    }
}
