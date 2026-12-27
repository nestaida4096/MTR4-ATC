package dev.nestaida.mtr4atc.common;

/**
 * Validates contiguous coverage of a dynamic occupancy look-ahead window and aggregates
 * per-segment nearest occupied distances. Positive infinity means a segment was inspected
 * and clear; NaN means the observation cannot be trusted.
 */
public final class OccupancyDistanceAccumulator {
    private static final double EPSILON = 1.0E-6;
    private final double searchStart;
    private final double searchEnd;
    private double coveredUntil;
    private double nearest = Double.POSITIVE_INFINITY;
    private boolean invalid;

    public OccupancyDistanceAccumulator(double searchStart, double searchHorizonMeters) {
        if (!Double.isFinite(searchStart) || !Double.isFinite(searchHorizonMeters) || searchHorizonMeters <= 0
                || !Double.isFinite(searchStart + searchHorizonMeters)) {
            throw new IllegalArgumentException("Invalid occupancy search window");
        }
        this.searchStart = searchStart;
        this.searchEnd = searchStart + searchHorizonMeters;
        this.coveredUntil = searchStart;
    }

    /**
     * Adds one path segment. The distance is measured from this segment's start; positive
     * infinity means no occupied interval was found in this segment.
     */
    public void observeSegment(double segmentStart, double segmentEnd, double nearestDistanceInSegment) {
        if (invalid) return;
        if (!Double.isFinite(segmentStart) || !Double.isFinite(segmentEnd)
                || segmentEnd <= segmentStart || !validDistance(nearestDistanceInSegment)) {
            invalid = true;
            return;
        }
        if (segmentStart < searchStart - EPSILON || segmentEnd > searchEnd + EPSILON
                || segmentStart > coveredUntil + EPSILON) {
            invalid = true;
            return;
        }
        if (Double.isFinite(nearestDistanceInSegment)
                && nearestDistanceInSegment > segmentEnd - segmentStart + EPSILON) {
            invalid = true;
            return;
        }
        coveredUntil = Math.max(coveredUntil, Math.min(searchEnd, segmentEnd));
        if (Double.isFinite(nearestDistanceInSegment)) {
            nearest = Math.min(nearest, segmentStart - searchStart + nearestDistanceInSegment);
        }
    }

    public double result() {
        if (invalid || coveredUntil + EPSILON < searchEnd) return Double.NaN;
        return nearest;
    }

    private static boolean validDistance(double value) {
        return value == Double.POSITIVE_INFINITY || Double.isFinite(value) && value >= 0;
    }
}
