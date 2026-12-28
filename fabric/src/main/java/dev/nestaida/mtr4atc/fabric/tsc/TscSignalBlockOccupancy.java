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
 * Walks the selected immutable MTR route in travel order, counting only path
 * segments that actually begin a native signal block. Unsignalled path segments
 * are traversed but are not themselves signal-block starts, matching
 * Vehicle.checkAndBlockSignal.
 *
 * @return 0 for the first block at/ahead of the current route position, positive N
 *         for the Nth following block, Integer.MAX_VALUE when the configured
 *         block horizon is clear, or -1 when MTR data cannot prove the result.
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

        int cursor = -1;
        for (int i = 0; i < path.size(); i++) {
            PathData pathData = path.get(i);
            if (!validPathData(pathData)) return -1;
            if (pathData.getEndDistance() <= routeProgress) continue;
            if (pathData.getStartDistance() > routeProgress + EPSILON) return -1;
            cursor = i;
            break;
        }
        if (cursor < 0) return -1;

        int blockOrdinal = 0;
        double coveredUntil = routeProgress;
        while (blockOrdinal <= maximumBlocks) {
            // MTR path data can contain ordinary, unsignalled rails between
            // signal-bearing rails. They are not valid block starts.
            while (cursor < path.size()) {
                PathData candidate = path.get(cursor);
                if (!validPathData(candidate)
                        || !extendCoverage(candidate, routeProgress, coveredUntil)) return -1;
                coveredUntil = Math.max(coveredUntil, candidate.getEndDistance());
                IntAVLTreeSet colors = candidate.getSignalColors();
                if (colors != null && !colors.isEmpty()) break;
                cursor++;
            }
            if (cursor >= path.size()) return -1;

            PathData blockStart = path.get(cursor);
            IntAVLTreeSet blockColors = blockStart.getSignalColors();
            if (blockColors == null || blockColors.isEmpty()) return -1;

            int blockEnd = cursor + 1;
            while (blockEnd < path.size()) {
                PathData candidate = path.get(blockEnd);
                if (!validPathData(candidate)
                        || !extendCoverage(candidate, routeProgress, coveredUntil)) return -1;
                coveredUntil = Math.max(coveredUntil, candidate.getEndDistance());

                IntAVLTreeSet candidateColors = candidate.getSignalColors();
                // This is the same boundary condition used by MTR:
                // no shared signal color (including an empty color set) ends the block.
                if (candidateColors == null
                        || candidateColors.intStream().noneMatch(blockColors::contains)) {
                    break;
                }
                blockEnd++;
            }

            for (int pathIndex = cursor; pathIndex < blockEnd; pathIndex++) {
                PathData pathData = path.get(pathIndex);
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

            if (blockEnd >= path.size()) return -1;
            cursor = blockEnd;
            blockOrdinal++;
        }

        return Integer.MAX_VALUE;
    }

    private static boolean validPathData(PathData pathData) {
        return pathData != null
                && Double.isFinite(pathData.getStartDistance())
                && Double.isFinite(pathData.getEndDistance())
                && pathData.getEndDistance() > pathData.getStartDistance();
    }

    private static boolean extendCoverage(PathData pathData, double routeProgress, double coveredUntil) {
        double segmentStart = Math.max(routeProgress, pathData.getStartDistance());
        return segmentStart <= coveredUntil + EPSILON;
    }
}
