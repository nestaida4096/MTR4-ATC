package dev.nestaida.mtr4atc.common;

import java.util.HashMap;
import java.util.Map;

/** Server-thread gate that rejects out-of-order and stale vehicle events. */
public final class VehicleSnapshotEventGate {
    private final long staleAfterNanos;
    private final Map<String, Long> lastCapturedAt = new HashMap<>();

    public VehicleSnapshotEventGate(long staleAfterNanos) {
        if (staleAfterNanos < 1) throw new IllegalArgumentException("staleAfterNanos must be positive");
        this.staleAfterNanos = staleAfterNanos;
    }

    /**
     * Accepts only strictly newer, fresh events. A rejected event never updates occupancy
     * and therefore cannot release a reservation based on old vehicle position data.
     */
    public boolean accept(VehicleSnapshot snapshot, long nowNanos) {
        if (snapshot == null) throw new NullPointerException("snapshot");
        Long previous = lastCapturedAt.get(snapshot.key());
        if (previous != null && snapshot.capturedAtNanos() <= previous) return false;
        lastCapturedAt.put(snapshot.key(), snapshot.capturedAtNanos());
        return nowNanos - snapshot.capturedAtNanos() <= staleAfterNanos;
    }

    public void clear() { lastCapturedAt.clear(); }
    public int trackedCount() { return lastCapturedAt.size(); }
}
