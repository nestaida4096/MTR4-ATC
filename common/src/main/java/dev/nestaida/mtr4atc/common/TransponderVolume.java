package dev.nestaida.mtr4atc.common;

import java.util.Objects;

/** Axis-aligned trigger volume with an optional required crossing direction. */
public record TransponderVolume(
        String dimension, String transponderId,
        double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
        SignalValue output, double directionX, double directionY, double directionZ,
        boolean directional, TransponderMode mode, DynamicSignalProfile dynamicProfile,
        DynamicBlockSignalProfile dynamicBlockProfile, boolean continuousSignal
) {
    public TransponderVolume(String dimension, String transponderId,
            double minX, double minY, double minZ, double maxX, double maxY, double maxZ, SignalValue output) {
        this(dimension, transponderId, minX, minY, minZ, maxX, maxY, maxZ,
                output, 0, 0, 0, false, TransponderMode.STATIC, null, null, false);
    }

    public TransponderVolume(String dimension, String transponderId,
            double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
            SignalValue output, double directionX, double directionY, double directionZ, boolean directional) {
        this(dimension, transponderId, minX, minY, minZ, maxX, maxY, maxZ,
                output, directionX, directionY, directionZ, directional, TransponderMode.STATIC, null, null, false);
    }

    public TransponderVolume(String dimension, String transponderId,
            double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
            SignalValue output, double directionX, double directionY, double directionZ,
            boolean directional, TransponderMode mode, DynamicSignalProfile dynamicProfile) {
        this(dimension, transponderId, minX, minY, minZ, maxX, maxY, maxZ,
                output, directionX, directionY, directionZ, directional, mode, dynamicProfile, null, false);
    }

    public TransponderVolume(String dimension, String transponderId,
            double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
            SignalValue output, double directionX, double directionY, double directionZ,
            boolean directional, TransponderMode mode, DynamicSignalProfile dynamicProfile,
            DynamicBlockSignalProfile dynamicBlockProfile) {
        this(dimension, transponderId, minX, minY, minZ, maxX, maxY, maxZ,
                output, directionX, directionY, directionZ, directional, mode, dynamicProfile,
                dynamicBlockProfile, false);
    }

    public TransponderVolume {
        if (dimension == null || dimension.isBlank()) throw new IllegalArgumentException("dimension must not be blank");
        if (transponderId == null || transponderId.isBlank()) throw new IllegalArgumentException("transponderId must not be blank");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(mode, "mode");
        if (mode == TransponderMode.DYNAMIC) Objects.requireNonNull(dynamicProfile, "dynamicProfile");
        if (mode == TransponderMode.DYNAMIC_BLOCKS) Objects.requireNonNull(dynamicBlockProfile, "dynamicBlockProfile");
        if (!Double.isFinite(minX) || !Double.isFinite(minY) || !Double.isFinite(minZ)
                || !Double.isFinite(maxX) || !Double.isFinite(maxY) || !Double.isFinite(maxZ)
                || minX >= maxX || minY >= maxY || minZ >= maxZ
                || !Double.isFinite(directionX) || !Double.isFinite(directionY) || !Double.isFinite(directionZ))
            throw new IllegalArgumentException("Invalid transponder bounds or direction");
        if (directional && directionX * directionX + directionY * directionY + directionZ * directionZ < 1.0E-12)
            throw new IllegalArgumentException("Directional transponder requires a non-zero direction");
    }

    public SignalValue outputWhenObservationUnavailable() {
        return switch (mode) {
            case STATIC -> output;
            case DYNAMIC -> new SignalValue(dynamicProfile.unknownValue());
            case DYNAMIC_BLOCKS -> new SignalValue(dynamicBlockProfile.unknownValue());
        };
    }

    public boolean acceptsDirection(double dx, double dy, double dz) {
        return !directional || dx * directionX + dy * directionY + dz * directionZ > 1.0E-6;
    }

    public boolean contains(Vec3 point) {
        return point.x() >= minX && point.x() <= maxX && point.y() >= minY && point.y() <= maxY
                && point.z() >= minZ && point.z() <= maxZ;
    }

    public boolean intersects(Vec3 from, Vec3 to) {
        double[] origin = {from.x(), from.y(), from.z()};
        double[] delta = {to.x() - from.x(), to.y() - from.y(), to.z() - from.z()};
        double[] min = {minX, minY, minZ};
        double[] max = {maxX, maxY, maxZ};
        double tMin = 0, tMax = 1;
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(delta[axis]) < 1.0E-12) {
                if (origin[axis] < min[axis] || origin[axis] > max[axis]) return false;
            } else {
                double t1 = (min[axis] - origin[axis]) / delta[axis];
                double t2 = (max[axis] - origin[axis]) / delta[axis];
                if (t1 > t2) { double swap = t1; t1 = t2; t2 = swap; }
                tMin = Math.max(tMin, t1); tMax = Math.min(tMax, t2);
                if (tMin > tMax) return false;
            }
        }
        return true;
    }
}
