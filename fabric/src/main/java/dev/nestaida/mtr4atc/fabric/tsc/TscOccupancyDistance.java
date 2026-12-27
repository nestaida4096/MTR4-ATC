package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.fabric.mixin.VehicleOccupancyInvoker;
import org.mtr.core.data.PathData;
import org.mtr.core.data.Position;
import org.mtr.core.data.Vehicle;
import org.mtr.core.data.VehiclePosition;
import org.mtr.libraries.it.unimi.dsi.fastutil.doubles.DoubleDoubleImmutablePair;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.Object2ObjectAVLTreeMap;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * Read-only adapter over TSC's two native occupancy snapshots.
 *
 * <p>This is a nearest physical occupied-interval observation, not a leading-train lookup or
 * signal-reservation query. TSC's exposed interval API does not identify the occupying consist
 * or its direction, so opposing occupancy is conservatively treated as an obstruction.</p>
 *
 * <p>A clear result is emitted only when both snapshots are present and the current path covers
 * the complete configured search horizon. Missing snapshots, path gaps, invalid bounds, or
 * incomplete route coverage are unknown and must fail closed.</p>
 */
public final class TscOccupancyDistance {
    private static final double COVERAGE_EPSILON = 1.0E-6;

    private TscOccupancyDistance() {}

    public static double nearestOccupiedDistanceMeters(
            Vehicle vehicle,
            ObjectArrayList<Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>>> snapshots,
            double routeProgress,
            double searchHorizonMeters) {
        if (vehicle == null || snapshots == null || snapshots.size() < 2
                || snapshots.get(0) == null || snapshots.get(1) == null
                || !Double.isFinite(routeProgress)
                || !Double.isFinite(searchHorizonMeters) || searchHorizonMeters <= 0) {
            return Double.NaN;
        }

        var path = vehicle.vehicleExtraData.immutablePath;
        if (path == null || path.isEmpty()) return Double.NaN;
        double searchEnd = routeProgress + searchHorizonMeters;
        if (!Double.isFinite(searchEnd)) return Double.NaN;

        double nearest = Double.POSITIVE_INFINITY;
        double coveredUntil = routeProgress;
        boolean inspectedPath = false;
        for (PathData pathData : path) {
            if (pathData == null) return Double.NaN;
            double pathStart = pathData.getStartDistance();
            double pathEnd = pathData.getEndDistance();
            if (!Double.isFinite(pathStart) || !Double.isFinite(pathEnd) || pathEnd <= pathStart) {
                return Double.NaN;
            }

            double segmentStart = Math.max(routeProgress, pathStart);
            double segmentEnd = Math.min(searchEnd, pathEnd);
            if (segmentEnd <= segmentStart) continue;

            // immutablePath is expected to be ordered and contiguous. A gap means the adapter
            // cannot prove that the entire look-ahead interval was inspected.
            if (segmentStart > coveredUntil + COVERAGE_EPSILON) return Double.NaN;
            inspectedPath = true;
            coveredUntil = Math.max(coveredUntil, segmentEnd);

            DoubleDoubleImmutablePair bounds = VehicleOccupancyInvoker.mtr4atc$getBlockedBounds(
                    pathData, segmentStart, segmentEnd);
            if (bounds == null || !Double.isFinite(bounds.leftDouble())
                    || !Double.isFinite(bounds.rightDouble())
                    || bounds.rightDouble() < bounds.leftDouble()) {
                return Double.NaN;
            }

            Position first = pathData.getOrderedPosition1();
            Position second = pathData.getOrderedPosition2();
            if (first == null || second == null) return Double.NaN;
            double distanceToSegment = segmentStart - routeProgress;

            for (int snapshotIndex = 0; snapshotIndex < 2; snapshotIndex++) {
                Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>> snapshot =
                        snapshots.get(snapshotIndex);
                Object2ObjectAVLTreeMap<Position, VehiclePosition> bySecondPosition = snapshot.get(first);
                if (bySecondPosition == null) continue;
                VehiclePosition occupied = bySecondPosition.get(second);
                if (occupied == null) continue;

                double overlapDistance = occupied.getClosestOverlap(
                        bounds.leftDouble(), bounds.rightDouble(), pathData.reversePositions, vehicle.getId());
                if (overlapDistance == -1) continue;
                if (!Double.isFinite(overlapDistance) || overlapDistance < 0
                        || overlapDistance > segmentEnd - segmentStart + COVERAGE_EPSILON) {
                    return Double.NaN;
                }
                nearest = Math.min(nearest, distanceToSegment + overlapDistance);
            }
        }

        if (!inspectedPath || coveredUntil + COVERAGE_EPSILON < searchEnd) return Double.NaN;
        return nearest;
    }
}
