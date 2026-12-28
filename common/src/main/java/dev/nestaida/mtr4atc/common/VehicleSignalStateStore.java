package dev.nestaida.mtr4atc.common;

import java.util.concurrent.ConcurrentHashMap;

/** Bounded latest signal values. A published value remains valid until replaced or explicitly removed. */
public final class VehicleSignalStateStore {
    private final int capacity;
    private final ConcurrentHashMap<Key, Entry> values = new ConcurrentHashMap<>();

    public VehicleSignalStateStore(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        this.capacity = capacity;
    }

    /** Compatibility constructor; signal-state freshness is intentionally not time-limited. */
    @Deprecated
    public VehicleSignalStateStore(int capacity, long ignoredTtlNanos) {
        this(capacity);
        if (ignoredTtlNanos < 1) throw new IllegalArgumentException("ttl must be positive");
    }

    public synchronized boolean publish(String dimension, long trainId, long sequence, int value, long nowNanos) {
        Key key = key(dimension, trainId);
        Entry current = values.get(key);
        if (current != null && sequence <= current.sequence) return false;
        if (current == null && values.size() >= capacity) return false;
        values.put(key, new Entry(sequence, value, nowNanos));
        return true;
    }

    /** Returns the latest published value regardless of its age. */
    public Lookup lookup(String dimension, long trainId, long nowNanos) {
        Entry entry = values.get(key(dimension, trainId));
        if (entry == null) return Lookup.unavailable();
        long age = Math.max(0, nowNanos - entry.updatedAtNanos);
        return Lookup.available(entry.value, age);
    }

    public void remove(String dimension, long trainId) { values.remove(key(dimension, trainId)); }

    /** Remove a speculative publication only if no newer signal has replaced it. */
    public boolean removeIfSequence(String dimension, long trainId, long sequence) {
        Entry current = values.get(key(dimension, trainId));
        return current != null && current.sequence == sequence && values.remove(key(dimension, trainId), current);
    }
    public void clear() { values.clear(); }
    public int size() { return values.size(); }

    private static Key key(String dimension, long trainId) {
        if (dimension == null || dimension.isBlank()) throw new IllegalArgumentException("dimension must not be blank");
        return new Key(dimension, trainId);
    }

    private record Key(String dimension, long trainId) {}
    private record Entry(long sequence, int value, long updatedAtNanos) {}

    /** STALE is retained as a wire/API compatibility value; this store no longer emits it. */
    public enum Status { AVAILABLE, UNAVAILABLE, STALE, UNKNOWN }

    public record Lookup(Status status, int value, long ageNanos) {
        public static Lookup available(int value, long age) { return new Lookup(Status.AVAILABLE, value, age); }
        public static Lookup unavailable() { return new Lookup(Status.UNAVAILABLE, 0, -1); }
        public static Lookup stale(long age) { return new Lookup(Status.STALE, 0, age); }
        public static Lookup unknown() { return new Lookup(Status.UNKNOWN, 0, -1); }
    }
}
