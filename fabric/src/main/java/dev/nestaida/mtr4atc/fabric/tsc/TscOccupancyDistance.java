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
 * It follows TSC's own bounds conversion and interval query; it does not create a parallel
 * rail graph or occupancy tracker. Opposing occupancy on the same physical path is treated
 * conservatively as an obstruction as well.
 */
public final class TscOccupancyDistance {
    private TscOccupancyDistance() {}

    public static double nearestOccupiedDistanceMeters(
            Vehicle vehicle,
            ObjectArrayList<Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>>> snapshots,
            double routeProgress,
            double searchHorizonMeters) {
        if (vehicle == null || snapshots == null || snapshots.size() < 2
                || !Double.isFinite(routeProgress) || routeProgress < 0
                || !Double.isFinite(searchHorizonMeters) || searchHorizonMeters <= 0) {
            return Double.NaN;
        }

        var path = vehicle.vehicleExtraData.immutablePath;
        if (path == null || path.isEmpty() || snapshots.get(0) == null || snapshots.get(1) == null)
            return Double.NaN;
        double searchEnd = routeProgress + searchHorizonMeters;
        if (!Double.isFinite(searchEnd)) return Double.NaN;

        double nearest = Double.POSITIVE_INFINITY;
        boolean inspectedPath = false;
        for (PathData pathData : path) {
            if (pathData == null) return Double.NaN;
            double segmentStart = Math.max(routeProgress, pathData.getStartDistance());
            double segmentEnd = Math.min(searchEnd, pathData.getEndDistance());
            if (segmentEnd <= segmentStart) continue;
            inspectedPath = true;

            DoubleDoubleImmutablePair bounds = VehicleOccupancyInvoker.mtr4atc$getBlockedBounds(
                    pathData, segmentStart, segmentEnd);
            if (bounds == null) return Double.NaN;

            double distanceToSegment = Math.max(0, pathData.getStartDistance() - routeProgress);
            Position first = pathData.getOrderedPosition1();
            Position second = pathData.getOrderedPosition2();
            if (first == null || second == null) return Double.NaN;

            for (int snapshotIndex = 0; snapshotIndex < 2; snapshotIndex++) {
                Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>> snapshot =
                        snapshots.get(snapshotIndex);
                Object2ObjectAVLTreeMap<Position, VehiclePosition> bySecondPosition = snapshot.get(first);
                if (bySecondPosition == null) continue;
                VehiclePosition occupied = bySecondPosition.get(second);
                if (occupied == null) continue;

                double overlapDistance = occupied.getClosestOverlap(
                        bounds.leftDouble(), bounds.rightDouble(), pathData.reversePositions, vehicle.getId());
                if (overlapDistance >= 0 && Double.isFinite(overlapDistance)) {
                    nearest = Math.min(nearest, distanceToSegment + overlapDistance);
                }
            }
        }
        return inspectedPath ? nearest : Double.POSITIVE_INFINITY;
    }
}
