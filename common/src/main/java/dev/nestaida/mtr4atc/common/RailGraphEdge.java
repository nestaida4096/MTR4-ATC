package dev.nestaida.mtr4atc.common;

import java.util.Objects;

/** Immutable display and topology data copied from TSC's persisted Rail object. */
public record RailGraphEdge(RailEdgeId id, RailNodeId first, RailNodeId second,
                             boolean platform, boolean siding, boolean canHaveSignal) {
    public RailGraphEdge {
        Objects.requireNonNull(id);
        Objects.requireNonNull(first);
        Objects.requireNonNull(second);
        if (!id.equals(RailEdgeId.of(first, second))) throw new IllegalArgumentException("Edge identity does not match endpoints");
    }
}
