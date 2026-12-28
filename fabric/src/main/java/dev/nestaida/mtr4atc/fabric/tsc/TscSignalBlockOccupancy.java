package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.fabric.mixin.VehicleOccupancyInvoker;
import org.mtr.core.data.PathData;
import org.mtr.core.data.Position;
import org.mtr.core.data.Vehicle;
import org.mtr.core.data.VehiclePosition;
import org.mtr.libraries.it.unimi.dsi.fastutil.ints.IntAVLTreeSet;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.Object2ObjectAVLTreeMap;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * Walks the selected immutable MTR route in travel order, one native signal block
 * at a time. Block boundaries follow the same signal-color intersection rule used
 * by Vehicle.checkAndBlockSignal; occupancy is checked against TSC's two snapshots.
 *
 * @return 0 for the current block, positive N for the Nth block ahead,
 *         Integer.MAX_VALUE when the configured block horizon is clear, or -1
 *         when the route or occupancy data cannot prove the result.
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
                || !Double.isFinite(routeProgress) || maximumBlocks < 1 || maximumBlocks > 256) {
            return -1;
        }

        var path = vehicle.vehicleExtraData.immutablePath;
        if (path == null || path.isEmpty()) return -1;

        int firstIndex = -1;
        double coveredUntil = routeProgress;
        for (int i = 0; i < path.size(); i++) {
            PathData pathData = path.get(i);
            if (pathData == null) return -1;
            double start = pathData.getStartDistance();
            double end = pathData.getEndDistance();
            if (!Double.isFinite(start) || !Double.isFinite(end) || end <= start) return -1;
            if (end <= routeProgress) continue;
            if (firstIndex < 0) {
                if (start > routeProgress + EPSILON) return -1;
                firstIndex = i;
            }
            double segmentStart = Math.max(routeProgress, start);
            if (segmentStart > coveredUntil + EPSILON) return -1;
            coveredUntil = Math.max(coveredUntil, end);
        }
        if (firstIndex < 0) return -1;

        int blockOrdinal = 0;
        int blockStartIndex = firstIndex;
        while (blockOrdinal <= maximumBlocks && blockStartIndex < path.size()) {
            PathData blockStart = path.get(blockStartIndex);
            IntAVLTreeSet blockColors = blockStart.getSignalColors();
            // MTR only defines a signal block while the starting rail has signal colors.
            // Without them there is no authoritative boundary to count.
            if (blockColors == null || blockColors.isEmpty()) return -1;

            int blockEndIndex = blockStartIndex + 1;
            while (blockEndIndex < path.size()) {
                PathData candidate = path.get(blockEndIndex);
                if (candidate == null) return -1;
                IntAVLTreeSet candidateColors = candidate.getSignalColors();
                if (candidateColors == null || candidateColors.isEmpty()
                        || candidateColors.intStream().noneMatch(blockColors::contains)) {
                    break;
                }
                blockEndIndex++;
            }

            for (int pathIndex = blockStartIndex; pathIndex < blockEndIndex; pathIndex++) {
                PathData pathData = path.get(pathIndex);
                if (pathData == null) return -1;
                double segmentStart = Math.max(routeProgress, pathData.getStartDistance());
                double segmentEnd = pathData.getEndDistance();
                if (segmentEnd <= segmentStart) continue;

                var bounds = VehicleOccupancyInvoker.mtr4atc$getBlockedBounds(
                        pathData, segmentStart, segmentEnd);
                if (bounds == null || !Double.isFinite(bounds.leftDouble())
                        || !Double.isFinite(bounds.rightDouble())
                        || bounds.rightDouble() < bounds.leftDouble()) return -1;

                Position first = pathData.getOrderedPosition1();
                Position second = pathData.getOrderedPosition2();
                if (first == null || second == null) return -1;

                for (int snapshotIndex = 0; snapshotIndex < 2; snapshotIndex++) {
                    var snapshot = snapshots.get(snapshotIndex);
                    var bySecond = snapshot.get(first);
                    if (bySecond == null) continue;
                    VehiclePosition occupied = bySecond.get(second);
                    if (occupied == null) continue;

                    double overlap = occupied.getClosestOverlap(
                            bounds.leftDouble(), bounds.rightDouble(), pathData.reversePositions, vehicle.getId());
                    if (overlap == -1) continue;
                    if (!Double.isFinite(overlap) || overlap < 0
                            || overlap > segmentEnd - segmentStart + EPSILON) return -1;
                    return blockOrdinal;
                }
            }

            if (blockEndIndex >= path.size()) {
                // The selected route ended before another native signal block was available.
                return -1;
            }
            blockStartIndex = blockEndIndex;
            blockOrdinal++;
        }

        return blockOrdinal >= maximumBlocks ? Integer.MAX_VALUE : -1;
    }
}
