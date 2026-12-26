package dev.nestaida.mtr4atc.common;

import java.util.List;
import java.util.Objects;

/** Immutable TSC rail edge with a sampled centreline copied from RailMath. */
public record RailGraphEdge(RailEdgeId id, RailNodeId first, RailNodeId second,
                            boolean platform, boolean siding, boolean canHaveSignal,
                            List<Vec3> geometry) {
    public RailGraphEdge {
        Objects.requireNonNull(id);
        Objects.requireNonNull(first);
        Objects.requireNonNull(second);
        if (!id.equals(RailEdgeId.of(first, second))) throw new IllegalArgumentException("Edge identity does not match endpoints");
        geometry = geometry == null ? List.of() : List.copyOf(geometry);
        if (!geometry.isEmpty() && geometry.size() < 2) throw new IllegalArgumentException("Rail geometry requires at least two samples");
    }

    public RailGraphEdge(RailEdgeId id, RailNodeId first, RailNodeId second,
                         boolean platform, boolean siding, boolean canHaveSignal) {
        this(id, first, second, platform, siding, canHaveSignal, List.of(first.center(), second.center()));
    }
}
