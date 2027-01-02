package dev.nestaida.mtr4atc.common;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Edge-triggered swept-volume detector. Call on the logical server thread. */
public final class TransponderCrossingTracker {
    private final Map<String, Vec3> previousPositions = new HashMap<>();
    private final Map<String, Set<String>> insideByVehicle = new HashMap<>();
    private final Map<String, Set<String>> knownVolumesByVehicle = new HashMap<>();
    private final Map<String, Long> lastSeenByVehicle = new HashMap<>();

    public List<TransponderCrossing> update(VehicleSnapshot snapshot, Collection<TransponderVolume> volumes) {
        if (!snapshot.onRoute()) { forgetVehicle(snapshot.dimension(), snapshot.consistId()); return List.of(); }
        String vehicleKey = vehicleKey(snapshot.dimension(), snapshot.consistId());
        Vec3 current = new Vec3(snapshot.headX(), snapshot.headY(), snapshot.headZ());
        lastSeenByVehicle.put(vehicleKey, snapshot.capturedAtNanos());
        Vec3 previous = previousPositions.put(vehicleKey, current);
        Set<String> inside = insideByVehicle.computeIfAbsent(vehicleKey, ignored -> new HashSet<>());
        Set<String> known = knownVolumesByVehicle.computeIfAbsent(vehicleKey, ignored -> new HashSet<>());
        Set<String> present = new HashSet<>();
        List<TransponderCrossing> events = new ArrayList<>();
        if (previous == null) {
            for (TransponderVolume volume : volumes) {
                if (!snapshot.dimension().equals(volume.dimension())) continue;
                present.add(volume.transponderId()); known.add(volume.transponderId());
                boolean occupied = occupies(snapshot, volume, current);
                if (occupied) {
                    inside.add(volume.transponderId());
                    if (volume.continuousSignal()) events.add(event(snapshot, volume, 0, 0, 0));
                }
            }
            return List.copyOf(events);
        }
        for (TransponderVolume volume : volumes) {
            if (!snapshot.dimension().equals(volume.dimension())) continue;
            String id = volume.transponderId();
            present.add(id);
            boolean newlyObserved = known.add(id);
            boolean isInside = occupies(snapshot, volume, current);
            if (newlyObserved) {
                if (isInside) {
                    inside.add(id);
                    if (volume.continuousSignal()) events.add(event(snapshot, volume,
                            current.x() - previous.x(), current.y() - previous.y(), current.z() - previous.z()));
                } else {
                    inside.remove(id);
                }
                continue;
            }
            boolean wasInside = inside.contains(id);
            boolean crossed = !wasInside && volume.intersects(previous, current)
                    && volume.acceptsDirection(current.x() - previous.x(), current.y() - previous.y(), current.z() - previous.z());
            if (crossed || (volume.continuousSignal() && isInside)) {
                events.add(event(snapshot, volume, current.x() - previous.x(),
                        current.y() - previous.y(), current.z() - previous.z()));
            }
            if (isInside) inside.add(id); else inside.remove(id);
        }
        known.retainAll(present); inside.retainAll(present);
        return List.copyOf(events);
    }

    private static boolean occupies(VehicleSnapshot snapshot, TransponderVolume volume, Vec3 head) {
        if (volume.contains(head)) return true;
        return volume.continuousSignal() && snapshot.footprintPoints().stream().anyMatch(volume::contains);
    }

    private static TransponderCrossing event(VehicleSnapshot snapshot, TransponderVolume volume,
            double dx, double dy, double dz) {
        int value = switch (volume.mode()) {
            case STATIC -> volume.output().value();
            case DYNAMIC -> volume.dynamicProfile().select(snapshot.nearestObstacleDistanceMeters());
            case DYNAMIC_BLOCKS -> volume.dynamicBlockProfile().select(snapshot.nearestOccupiedBlockCount());
        };
        return new TransponderCrossing(snapshot.dimension(), snapshot.consistId(), volume.transponderId(),
                new SignalValue(value), dx, dy, dz);
    }

    public void forgetVehicle(String dimension, long consistId) {
        String key = vehicleKey(dimension, consistId);
        previousPositions.remove(key); insideByVehicle.remove(key);
        knownVolumesByVehicle.remove(key); lastSeenByVehicle.remove(key);
    }
    public void clear() { previousPositions.clear(); insideByVehicle.clear(); knownVolumesByVehicle.clear(); lastSeenByVehicle.clear(); }
    public int expireStale(long nowNanos, long staleAfterNanos) {
        if (staleAfterNanos < 1) throw new IllegalArgumentException("staleAfterNanos must be positive");
        List<String> expired = lastSeenByVehicle.entrySet().stream()
                .filter(entry -> nowNanos - entry.getValue() > staleAfterNanos).map(Map.Entry::getKey).toList();
        expired.forEach(key -> { previousPositions.remove(key); insideByVehicle.remove(key); knownVolumesByVehicle.remove(key); lastSeenByVehicle.remove(key); });
        return expired.size();
    }
    public int trackedVehicleCount() { return previousPositions.size(); }
    private String vehicleKey(String dimension, long consistId) { return dimension + "#" + consistId; }
}
