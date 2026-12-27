package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.fabric.mixin.VehicleOccupancyInvoker;
import org.mtr.core.data.PathData;
import org.mtr.core.data.Position;
import org.mtr.core.data.Vehicle;
import org.mtr.core.data.VehiclePosition;
import org.mtr.libraries.it.unimi.dsi.fastutil.doubles.DoubleDoubleImmutablePair;
import org.mtr.libraries.it.unimi.dsi.fastutil.ints.IntAVLTreeSet;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.Object2ObjectAVLTreeMap;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * Counts MTR signal blocks using the same color-intersection boundary rule as
 * Vehicle.checkAndBlockSignal. This adapter does not create or reserve blocks.
 *
 * @return 0 for occupancy in the current signal block, positive N for the Nth block
 *         ahead, Integer.MAX_VALUE for a completely inspected clear horizon, or -1
 *         when MTR path/occupancy data cannot prove the result.
 */
public final class TscSignalBlockOccupancy {
    private static final double EPSILON = 1.0E-6;
    private TscSignalBlockOccupancy() {}

    public static int nearestOccupiedBlockCount(
            Vehicle vehicle,
            ObjectArrayList<Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>>> snapshots,
            double routeProgress,
            int maximumBlocks) {
        if (vehicle == null || snapshots == null || snapshots.size() < 2
                || snapshots.get(0) == null || snapshots.get(1) == null
                || !Double.isFinite(routeProgress) || maximumBlocks < 1 || maximumBlocks > 256) return -1;
        var path = vehicle.vehicleExtraData.immutablePath;
        if (path == null || path.isEmpty()) return -1;

        IntAVLTreeSet activeColors = null;
        int blockOrdinal = -1;
        boolean startedOnPath = false;
        double coveredUntil = routeProgress;

        for (PathData pathData : path) {
            if (pathData == null) return -1;
            double pathStart = pathData.getStartDistance();
            double pathEnd = pathData.getEndDistance();
            if (!Double.isFinite(pathStart) || !Double.isFinite(pathEnd) || pathEnd <= pathStart) return -1;
            if (pathEnd <= routeProgress) continue;

            double segmentStart = Math.max(routeProgress, pathStart);
            double segmentEnd = pathEnd;
            if (segmentStart > coveredUntil + EPSILON) return -1;
            if (!startedOnPath && segmentStart > routeProgress + EPSILON) return -1;
            startedOnPath = true;
            coveredUntil = Math.max(coveredUntil, segmentEnd);

            IntAVLTreeSet colors = pathData.getSignalColors();
            boolean intersectsActive = activeColors != null && !colors.isEmpty()
                    && colors.intStream().anyMatch(activeColors::contains);
            if (colors.isEmpty()) {
                activeColors = null;
            } else if (!intersectsActive) {
                blockOrdinal = blockOrdinal < 0 ? (segmentStart <= routeProgress + EPSILON ? 0 : 1) : blockOrdinal + 1;
                activeColors = colors;
                if (blockOrdinal > maximumBlocks) return Integer.MAX_VALUE;
            }

            DoubleDoubleImmutablePair bounds = VehicleOccupancyInvoker.mtr4atc$getBlockedBounds(
                    pathData, segmentStart, segmentEnd);
            if (bounds == null || !Double.isFinite(bounds.leftDouble()) || !Double.isFinite(bounds.rightDouble())
                    || bounds.rightDouble() < bounds.leftDouble()) return -1;
            Position first = pathData.getOrderedPosition1();
            Position second = pathData.getOrderedPosition2();
            if (first == null || second == null) return -1;

            for (int snapshotIndex = 0; snapshotIndex < 2; snapshotIndex++) {
                Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>> snapshot =
                        snapshots.get(snapshotIndex);
                Object2ObjectAVLTreeMap<Position, VehiclePosition> bySecond = snapshot.get(first);
                if (bySecond == null) continue;
                VehiclePosition occupied = bySecond.get(second);
                if (occupied == null) continue;
                double overlap = occupied.getClosestOverlap(bounds.leftDouble(), bounds.rightDouble(),
                        pathData.reversePositions, vehicle.getId());
                if (overlap == -1) continue;
                if (!Double.isFinite(overlap) || overlap < 0 || overlap > segmentEnd - segmentStart + EPSILON) return -1;
                if (blockOrdinal < 0 || activeColors == null) return -1;
                return blockOrdinal;
            }
        }
        return blockOrdinal >= maximumBlocks ? Integer.MAX_VALUE : -1;
    }
}
