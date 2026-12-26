package dev.nestaida.mtr4atc.common;

/** Ground-side crossing event; consistId is runtime identity, not resource vehicle ID. */
public record TransponderCrossing(
        String dimension,
        long consistId,
        String transponderId,
        SignalValue output,
        double deltaX,
        double deltaY,
        double deltaZ
) { }
