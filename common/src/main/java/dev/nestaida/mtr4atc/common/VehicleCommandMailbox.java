package dev.nestaida.mtr4atc.common;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded, one-shot mailbox for opaque ATC integers, keyed by dimension and runtime consist ID.
 * The mailbox contains no Minecraft or MTR objects and may be consumed by a future vehicle-script
 * adapter. Publishing a newer sequence replaces an older pending command for the same consist.
 */
public final class VehicleCommandMailbox {
    private final int capacity;
    private final ConcurrentHashMap<Key, Entry> pending = new ConcurrentHashMap<>();

    public VehicleCommandMailbox(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        this.capacity = capacity;
    }

    public synchronized boolean publish(String dimension, long consistId, long sequence, int value) {
        Key key = key(dimension, consistId);
        Entry current = pending.get(key);
        if (current != null && current.sequence() >= sequence) return false;
        if (current == null && pending.size() >= capacity) return false;
        pending.put(key, new Entry(sequence, value));
        return true;
    }

    /** Returns and removes the latest pending integer, or null when no command is waiting. */
    public Integer consume(String dimension, long consistId) {
        Entry entry = pending.remove(key(dimension, consistId));
        return entry == null ? null : entry.value();
    }

    public int pendingCount() {
        return pending.size();
    }

    public synchronized void clear() {
        pending.clear();
    }

    private static Key key(String dimension, long consistId) {
        if (dimension == null || dimension.isBlank()) {
            throw new IllegalArgumentException("dimension must not be blank");
        }
        return new Key(dimension, consistId);
    }

    private record Key(String dimension, long consistId) {}
    private record Entry(long sequence, int value) {}
}
