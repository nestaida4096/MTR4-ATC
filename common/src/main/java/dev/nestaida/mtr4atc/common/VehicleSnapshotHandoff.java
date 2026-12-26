package dev.nestaida.mtr4atc.common;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Bounded non-blocking handoff for immutable vehicle snapshots.
 *
 * Producers may run on TSC simulation threads; drain and read operations are intended
 * for the logical server thread. Timestamp comparison prevents a delayed older event
 * from overwriting a newer snapshot or removing it with an obsolete route-exit event.
 */
public final class VehicleSnapshotHandoff {
    private final ArrayBlockingQueue<VehicleSnapshot> pending;
    private final ConcurrentHashMap<String, VehicleSnapshot> latest = new ConcurrentHashMap<>();
    private final LongAdder dropped = new LongAdder();
    private final long staleAfterNanos;

    public VehicleSnapshotHandoff(int capacity, long staleAfterNanos) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        if (staleAfterNanos < 1) throw new IllegalArgumentException("staleAfterNanos must be positive");
        this.pending = new ArrayBlockingQueue<>(capacity);
        this.staleAfterNanos = staleAfterNanos;
    }

    /** Never blocks a producer. Returns false and increments the drop counter on overflow. */
    public boolean offer(VehicleSnapshot snapshot) {
        if (snapshot == null) throw new NullPointerException("snapshot");
        boolean accepted = pending.offer(snapshot);
        if (!accepted) dropped.increment();
        return accepted;
    }

    /** Drain queued events, apply only events newer than the cached state, then expire stale entries. */
    public int drain(long nowNanos) {
        int drained = 0;
        VehicleSnapshot snapshot;
        while ((snapshot = pending.poll()) != null) {
            final VehicleSnapshot event = snapshot;
            latest.compute(event.key(), (key, current) -> {
                if (current != null && current.capturedAtNanos() > event.capturedAtNanos()) {
                    return current;
                }
                return event.onRoute() ? event : null;
            });
            drained++;
        }
        latest.entrySet().removeIf(entry ->
                nowNanos - entry.getValue().capturedAtNanos() > staleAfterNanos);
        return drained;
    }

    public VehicleSnapshot latest(String dimension, long consistId) {
        return latest.get(dimension + "#" + consistId);
    }

    public long droppedCount() {
        return dropped.sum();
    }

    public int pendingCount() {
        return pending.size();
    }

    public int trackedCount() {
        return latest.size();
    }

    /** Clears queued and published state. The lifetime drop counter is intentionally retained. */
    public void clear() {
        pending.clear();
        latest.clear();
    }
}
