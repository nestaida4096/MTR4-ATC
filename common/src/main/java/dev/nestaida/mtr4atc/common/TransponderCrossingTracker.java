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

    public List<TransponderCrossing> update(VehicleSnapshot snapshot, Collection<TransponderVolume> volumes) {
        if (!snapshot.onRoute()) {
            forgetVehicle(snapshot.dimension(), snapshot.consistId());
            return List.of();
        }

        String vehicleKey = vehicleKey(snapshot.dimension(), snapshot.consistId());
        Vec3 current = new Vec3(snapshot.headX(), snapshot.headY(), snapshot.headZ());
        Vec3 previous = previousPositions.put(vehicleKey, current);
        Set<String> inside = insideByVehicle.computeIfAbsent(vehicleKey, ignored -> new HashSet<>());

        if (previous == null) {
            for (TransponderVolume volume : volumes) {
                if (snapshot.dimension().equals(volume.dimension()) && volume.contains(current)) {
                    inside.add(volume.transponderId());
                }
            }
            return List.of();
        }

        List<TransponderCrossing> events = new ArrayList<>();
        for (TransponderVolume volume : volumes) {
            if (!snapshot.dimension().equals(volume.dimension())) continue;
            boolean wasInside = inside.contains(volume.transponderId());
            boolean intersects = volume.intersects(previous, current);
            boolean isInside = volume.contains(current);

            if (!wasInside && intersects) {
                events.add(new TransponderCrossing(
                        snapshot.dimension(), snapshot.consistId(), volume.transponderId(), volume.output(),
                        current.x() - previous.x(), current.y() - previous.y(), current.z() - previous.z()
                ));
            }

            if (isInside) inside.add(volume.transponderId());
            else inside.remove(volume.transponderId());
        }
        return List.copyOf(events);
    }

    public void forgetVehicle(String dimension, long consistId) {
        String key = vehicleKey(dimension, consistId);
        previousPositions.remove(key);
        insideByVehicle.remove(key);
    }

    public void clear() {
        previousPositions.clear();
        insideByVehicle.clear();
    }

    public int trackedVehicleCount() {
        return previousPositions.size();
    }

    private String vehicleKey(String dimension, long consistId) {
        return dimension + "#" + consistId;
    }
}
