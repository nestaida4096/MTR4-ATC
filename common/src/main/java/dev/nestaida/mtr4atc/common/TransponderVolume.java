package dev.nestaida.mtr4atc.common;

import java.util.Objects;

/** Axis-aligned transponder trigger volume in a specific dimension. */
public record TransponderVolume(
        String dimension,
        String transponderId,
        double minX, double minY, double minZ,
        double maxX, double maxY, double maxZ,
        SignalValue output
) {
    public TransponderVolume {
        if (dimension == null || dimension.isBlank()) throw new IllegalArgumentException("dimension must not be blank");
        if (transponderId == null || transponderId.isBlank()) throw new IllegalArgumentException("transponderId must not be blank");
        Objects.requireNonNull(output, "output");
        if (!Double.isFinite(minX) || !Double.isFinite(minY) || !Double.isFinite(minZ)
                || !Double.isFinite(maxX) || !Double.isFinite(maxY) || !Double.isFinite(maxZ)
                || minX >= maxX || minY >= maxY || minZ >= maxZ) {
            throw new IllegalArgumentException("Invalid transponder bounds");
        }
    }

    public boolean contains(Vec3 point) {
        return point.x() >= minX && point.x() <= maxX
                && point.y() >= minY && point.y() <= maxY
                && point.z() >= minZ && point.z() <= maxZ;
    }

    /** Inclusive segment/AABB intersection using the slab method. */
    public boolean intersects(Vec3 from, Vec3 to) {
        double[] origin = {from.x(), from.y(), from.z()};
        double[] delta = {to.x() - from.x(), to.y() - from.y(), to.z() - from.z()};
        double[] min = {minX, minY, minZ};
        double[] max = {maxX, maxY, maxZ};
        double tMin = 0;
        double tMax = 1;
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(delta[axis]) < 1.0E-12) {
                if (origin[axis] < min[axis] || origin[axis] > max[axis]) return false;
            } else {
                double t1 = (min[axis] - origin[axis]) / delta[axis];
                double t2 = (max[axis] - origin[axis]) / delta[axis];
                if (t1 > t2) {
                    double swap = t1;
                    t1 = t2;
                    t2 = swap;
                }
                tMin = Math.max(tMin, t1);
                tMax = Math.min(tMax, t2);
                if (tMin > tMax) return false;
            }
        }
        return true;
    }
}
