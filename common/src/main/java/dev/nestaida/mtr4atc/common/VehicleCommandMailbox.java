package dev.nestaida.mtr4atc.common;

import java.util.concurrent.ConcurrentHashMap;

/** Bounded one-shot mailbox keyed by dimension and runtime consist identity. */
public final class VehicleCommandMailbox {
    private final int capacity;
    private final ConcurrentHashMap<String, Entry> commands = new ConcurrentHashMap<>();

    public VehicleCommandMailbox(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        this.capacity = capacity;
    }

    public synchronized boolean publish(String dimension, long consistId, long sequence, int value) {
        String key = key(dimension, consistId);
        Entry current = commands.get(key);
        if (current != null && sequence <= current.sequence()) return false;
        if (current == null && commands.size() >= capacity) return false;
        commands.put(key, new Entry(sequence, value));
        return true;
    }

    public Integer consume(String dimension, long consistId) {
        Entry entry = commands.remove(key(dimension, consistId));
        return entry == null ? null : entry.value();
    }

    public void remove(String dimension, long consistId) {
        commands.remove(key(dimension, consistId));
    }

    public void clear() { commands.clear(); }
    public int pendingCount() { return commands.size(); }

    private String key(String dimension, long consistId) {
        if (dimension == null || dimension.isBlank()) throw new IllegalArgumentException("dimension must not be blank");
        return dimension + "#" + consistId;
    }

    private record Entry(long sequence, int value) {}
}
