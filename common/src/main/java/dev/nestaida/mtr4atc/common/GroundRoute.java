package dev.nestaida.mtr4atc.common;

import java.util.Objects;
import java.util.Set;

/** Immutable ground route definition. Conflict declarations are route IDs. */
public record GroundRoute(String id, Set<BlockSectionId> sections, Set<String> conflictingRouteIds) {
    public GroundRoute {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(sections, "sections");
        Objects.requireNonNull(conflictingRouteIds, "conflictingRouteIds");
        if (id.isBlank()) throw new IllegalArgumentException("Route ID must not be blank");
        if (sections.isEmpty()) throw new IllegalArgumentException("Route must contain at least one block section");
        sections = Set.copyOf(sections);
        conflictingRouteIds = Set.copyOf(conflictingRouteIds);
    }
}
