package dev.nestaida.mtr4atc.common;

/** Unit conversion and deterministic clamping for ATC speed limits. */
public final class AtcSpeedLimit {
    private AtcSpeedLimit() {}

    /** MTR's Vehicle speed is expressed in metres per millisecond. */
    public static double kmhToMetersPerMillisecond(double kmh) {
        if (!Double.isFinite(kmh) || kmh < 0) {
            throw new IllegalArgumentException("speed limit must be finite and non-negative km/h");
        }
        return kmh / 3_600.0;
    }

    /** A missing speedTarget explicitly means that ATC imposes no speed cap. */
    public static Double kmhToMetersPerMillisecondOrNull(Double kmh) {
        return kmh == null ? null : kmhToMetersPerMillisecond(kmh);
    }

    /**
     * Clamp MTR's per-vehicle target while preserving its negative emergency-braking sentinel.
     * The rail's PathData speed limit is shared route data and must not be modified for one train.
     */
    public static double clampSpeedTarget(double mtrTarget, double limitMetersPerMillisecond) {
        if (!Double.isFinite(limitMetersPerMillisecond) || limitMetersPerMillisecond < 0) {
            throw new IllegalArgumentException("invalid internal speed limit");
        }
        return mtrTarget < 0 ? mtrTarget : Math.min(mtrTarget, limitMetersPerMillisecond);
    }

    /**
     * Clamp the post-simulation speed and compensate route progress for the
     * distance that would otherwise have been travelled above the ATC limit.
     * A null limit means ATC does not constrain the vehicle.
     */
    public static Result clamp(double speedMetersPerMillisecond, double railProgress,
                               long elapsedMillis, Double limitMetersPerMillisecond) {
        if (limitMetersPerMillisecond == null) return new Result(speedMetersPerMillisecond, railProgress);
        if (!Double.isFinite(limitMetersPerMillisecond) || limitMetersPerMillisecond < 0) {
            throw new IllegalArgumentException("invalid internal speed limit");
        }
        if (speedMetersPerMillisecond <= limitMetersPerMillisecond) {
            return new Result(speedMetersPerMillisecond, railProgress);
        }
        double excess = speedMetersPerMillisecond - limitMetersPerMillisecond;
        double correctedProgress = railProgress - excess * Math.max(0L, elapsedMillis);
        return new Result(limitMetersPerMillisecond, correctedProgress);
    }

    public record Result(double speedMetersPerMillisecond, double railProgress) {}
}
