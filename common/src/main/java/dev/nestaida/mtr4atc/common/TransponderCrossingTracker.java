package dev.nestaida.mtr4atc.common;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Edge-triggered swept-volume detector. Call on the logical server thread with snapshots
 * in simulation order and the loaded transponder volumes for that dimension.
 */
public final class TransponderCrossingTracker {
    private final Map<String, Vec3> previousPositions = new HashMap<>();
    private final Map<String, Set<String>> insideByVehicle = new HashMap<>();
    private final Map<String, Set<String>> knownVolumesByVehicle = new HashMap<>();
    private final Map<String, Long> lastSeenByVehicle = new HashMap<>();

    public List<TransponderCrossing> update(VehicleSnapshot snapshot, Collection<TransponderVolume> volumes) {
        if (!snapshot.onRoute()) {
            forgetVehicle(snapshot.dimension(), snapshot.consistId());
            return List.of();
        }

        String vehicleKey = vehicleKey(snapshot.dimension(), snapshot.consistId());
        Vec3 current = new Vec3(snapshot.headX(), snapshot.headY(), snapshot.headZ());
        lastSeenByVehicle.put(vehicleKey, snapshot.capturedAtNanos());
        Vec3 previous = previousPositions.put(vehicleKey, current);
        Set<String> inside = insideByVehicle.computeIfAbsent(vehicleKey, ignored -> new HashSet<>());
        Set<String> known = knownVolumesByVehicle.computeIfAbsent(vehicleKey, ignored -> new HashSet<>());
        Set<String> present = new HashSet<>();

        if (previous == null) {
            for (TransponderVolume volume : volumes) {
                if (!snapshot.dimension().equals(volume.dimension())) continue;
                present.add(volume.transponderId());
                known.add(volume.transponderId());
                if (volume.contains(current)) inside.add(volume.transponderId());
            }
            return List.of();
        }

        List<TransponderCrossing> events = new ArrayList<>();
        for (TransponderVolume volume : volumes) {
            if (!snapshot.dimension().equals(volume.dimension())) continue;
            String transponderId = volume.transponderId();
            present.add(transponderId);
            boolean newlyObserved = known.add(transponderId);
            boolean isInside = volume.contains(current);

            // A transponder that was unloaded and later reappears is re-armed from
            // the current position; do not infer a crossing across an unloaded gap.
            if (newlyObserved) {
                if (isInside) inside.add(transponderId);
                else inside.remove(transponderId);
                continue;
            }

            boolean wasInside = inside.contains(transponderId);
            boolean intersects = volume.intersects(previous, current);
            double directionX = current.x() - previous.x();
            double directionY = current.y() - previous.y();
            double directionZ = current.z() - previous.z();
            if (!wasInside && intersects && volume.acceptsDirection(directionX, directionY, directionZ)) {
                SignalValue output = volume.mode() == TransponderMode.STATIC
                        ? volume.output()
                        : new SignalValue(volume.dynamicProfile().select(snapshot.nearestObstacleDistanceMeters()));
                events.add(new TransponderCrossing(
                        snapshot.dimension(), snapshot.consistId(), transponderId, output,
                        directionX, directionY, directionZ));
            }

            if (isInside) inside.add(transponderId);
            else inside.remove(transponderId);
        }
        known.retainAll(present);
        inside.retainAll(present);
        return List.copyOf(events);
    }

    public void forgetVehicle(String dimension, long consistId) {
        String key = vehicleKey(dimension, consistId);
        previousPositions.remove(key);
        insideByVehicle.remove(key);
        knownVolumesByVehicle.remove(key);
        lastSeenByVehicle.remove(key);
    }

    public void clear() {
        previousPositions.clear();
        insideByVehicle.clear();
        knownVolumesByVehicle.clear();
        lastSeenByVehicle.clear();
    }

    /** Remove consists that stopped producing snapshots, e.g. after despawn or dimension change. */
    public int expireStale(long nowNanos, long staleAfterNanos) {
        if (staleAfterNanos < 1) throw new IllegalArgumentException("staleAfterNanos must be positive");
        List<String> expired = lastSeenByVehicle.entrySet().stream()
                .filter(entry -> nowNanos - entry.getValue() > staleAfterNanos)
                .map(Map.Entry::getKey)
                .toList();
        expired.forEach(key -> {
            previousPositions.remove(key);
            insideByVehicle.remove(key);
            knownVolumesByVehicle.remove(key);
            lastSeenByVehicle.remove(key);
        });
        return expired.size();
    }

    public int trackedVehicleCount() {
        return previousPositions.size();
    }

    private String vehicleKey(String dimension, long consistId) {
        return dimension + "#" + consistId;
    }
}
