package dev.nestaida.mtr4atc.common;

import java.util.*;

/** Projects every bogie point onto sampled TSC rail centrelines and updates graph-section occupancy. */
public final class RailGraphSectionOccupancyTracker {
    private static final double MAX_DISTANCE_SQUARED = 2.75 * 2.75;
    private final Map<String, Set<BlockSectionId>> byVehicle = new HashMap<>();

    public synchronized void update(VehicleSnapshot snapshot, Collection<SectionGeometry> sections,
                                     GroundInterlocking interlocking) {
        String vehicleKey = snapshot.key();
        Set<BlockSectionId> previous = byVehicle.getOrDefault(vehicleKey, Set.of());
        Set<BlockSectionId> trackable = new HashSet<>();
        for (SectionGeometry section : sections) {
            interlocking.register(section.sectionId());
            interlocking.setAvailable(section.sectionId(), section.available());
            if (section.trackable()) trackable.add(section.sectionId());
        }

        Set<BlockSectionId> next = new HashSet<>(previous);
        if (!snapshot.onRoute()) {
            // Only authoritative geometry can prove that the consist has left a section.
            // Preserve prior occupancy for sections whose graph is currently missing/stale.
            next.removeAll(trackable);
            if (next.isEmpty()) byVehicle.remove(vehicleKey);
            else byVehicle.put(vehicleKey, next);
        } else {
            List<Vec3> points = snapshot.footprintPoints().isEmpty()
                    ? List.of(new Vec3(snapshot.headX(), snapshot.headY(), snapshot.headZ()))
                    : snapshot.footprintPoints();
            Set<BlockSectionId> occupiedHere = new HashSet<>();
            for (SectionGeometry section : sections) {
                if (!section.trackable()) continue;
                if (points.stream().anyMatch(point -> section.edges().stream()
                        .anyMatch(edge -> distanceToPolylineSquared(point, edge.geometry()) <= MAX_DISTANCE_SQUARED))) {
                    occupiedHere.add(section.sectionId());
                }
            }
            next.removeAll(trackable);
            next.addAll(occupiedHere);
            if (next.isEmpty()) byVehicle.remove(vehicleKey);
            else byVehicle.put(vehicleKey, next);
        }

        Set<BlockSectionId> changed = new HashSet<>(previous);
        changed.addAll(next);
        changed.addAll(trackable);
        for (BlockSectionId id : changed) {
            boolean occupied = byVehicle.values().stream().anyMatch(ids -> ids.contains(id));
            interlocking.setOccupied(id, occupied);
        }
    }

    public synchronized Set<BlockSectionId> occupiedSectionsFor(VehicleSnapshot snapshot) {
        return Set.copyOf(byVehicle.getOrDefault(snapshot.key(), Set.of()));
    }

    public synchronized void clear() { byVehicle.clear(); }

    private static double distanceToPolylineSquared(Vec3 point, List<Vec3> line) {
        if (line == null || line.size() < 2) return Double.POSITIVE_INFINITY;
        double best = Double.POSITIVE_INFINITY;
        for (int i = 1; i < line.size(); i++) {
            Vec3 a = line.get(i - 1), b = line.get(i);
            double dx = b.x() - a.x(), dy = b.y() - a.y(), dz = b.z() - a.z();
            double length = dx * dx + dy * dy + dz * dz;
            double t = length < 1.0E-12 ? 0 : Math.max(0, Math.min(1,
                    ((point.x() - a.x()) * dx + (point.y() - a.y()) * dy + (point.z() - a.z()) * dz) / length));
            double x = a.x() + t * dx, y = a.y() + t * dy, z = a.z() + t * dz;
            double px = point.x() - x, py = point.y() - y, pz = point.z() - z;
            best = Math.min(best, px * px + py * py + pz * pz);
        }
        return best;
    }

    public record SectionGeometry(BlockSectionId sectionId, List<RailGraphEdge> edges,
                                  boolean available, boolean trackable) {
        public SectionGeometry(BlockSectionId sectionId, List<RailGraphEdge> edges, boolean available) {
            this(sectionId, edges, available, available);
        }
        public SectionGeometry {
            Objects.requireNonNull(sectionId);
            edges = List.copyOf(edges);
            if ((available || trackable) && (edges.isEmpty()
                    || edges.stream().anyMatch(edge -> edge.geometry().size() < 2)))
                throw new IllegalArgumentException("Trackable graph section must have complete rail geometry");
            if (available && !trackable) throw new IllegalArgumentException("Available section must be trackable");
        }
    }
}
